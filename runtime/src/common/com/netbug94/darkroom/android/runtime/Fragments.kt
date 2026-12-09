package com.netbug94.darkroom.android.runtime

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.w3c.dom.Element
import java.io.File
import java.lang.reflect.Modifier
import javax.xml.parsers.DocumentBuilderFactory

/** One Fragment to screenshot, in day or night mode. [destination]: where it is in a navigation graph, if anywhere. */
class FragmentCase(
    val className: String,
    val destination: NavDestinationInfo?,
    val night: Boolean,
) : Shot {
    private val simpleName = className.substringAfterLast('.')
    override val path: String = "fragment/${className.substringBeforeLast('.').replace('.', '/')}/$simpleName" +
        if (night) "__Night" else "__Day"
    override val displayName: String = "$simpleName [${if (night) "Night" else "Day"}]"

    override fun toString(): String = displayName
}

/** A `<fragment>` or `<dialog>` destination from a navigation graph XML, with its arguments. */
class NavDestinationInfo(val idName: String, val isDialog: Boolean, val arguments: List<NavArgument>)

class NavArgument(val name: String, val type: String, val defaultValue: String?, val nullable: Boolean)

/** Opens a Fragment through Navigation (so `findNavController()` and `navArgs()` work). Lives in the navigation part. */
interface FragmentNavLauncher {
    fun launch(activity: FragmentActivity, case: FragmentCase, arguments: Bundle)
}

internal object Fragments {

    /**
     * The module's own, concrete Fragments (from its compiled classes), each with its navigation destination.
     * Base classes other Fragments of the module extend are left out: they're templates, not screens.
     */
    fun scan(): List<FragmentCase> {
        val resDirs = System.getProperty("darkroom.resDirs").orEmpty().split(File.pathSeparator)
            .filter { it.isNotBlank() }.map(::File).filter { it.isDirectory }
        val destinations = navDestinations(resDirs)
        val hasNight = resDirs.any { res -> res.listFiles().orEmpty().any { it.isDirectory && "-night" in it.name } }

        val fragments = ModuleClasses.names
            .filter { !it.substringAfterLast('.').startsWith("Hilt_") }
            .mapNotNull { ModuleClasses.load(it) }
            .filter { runCatching { Fragment::class.java.isAssignableFrom(it) }.getOrDefault(false) }
        val bases = fragments.mapNotNull { it.superclass }.toSet()

        return fragments.filter { cls ->
            cls !in bases && !Modifier.isAbstract(cls.modifiers) && runCatching { cls.constructors.any { it.parameterCount == 0 } }.getOrDefault(false)
        }.flatMap { cls ->
            listOfNotNull(false, if (hasNight) true else null).map { FragmentCase(cls.name, destinations[cls.name], it) }
        }
    }

    /** Opens [case] in [host] and takes its screenshot. Shared by the plain and the Hilt test. */
    fun screenshot(case: FragmentCase, host: Class<out AppCompatActivity>) {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        Offline.install()
        FixedRandom.install()
        ImageLoads.install(app)
        AppServices.install(app)
        // Darkroom's host activities aren't in the app's manifest: tell Robolectric about them.
        org.robolectric.Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(android.content.ComponentName(app, host))
        // Not closed afterwards: closing waits for the UI thread to be idle, which never happens on a screen that
        // keeps posting work. Robolectric tears the activity down between tests.
        ActivityScenario.launch(host).let { scenario ->
            scenario.onActivity { activity ->
                val arguments = arguments(case)
                val launcher = navLauncher()
                if (case.destination != null && launcher != null) {
                    launcher.launch(activity, case, arguments)
                } else {
                    attach(activity, case, arguments)
                }
                ViewSettle.settle()
                Output.writePng(case, Screenshot.take(activity))
            }
        }
    }

    private fun attach(activity: FragmentActivity, case: FragmentCase, arguments: Bundle) {
        val fragments = activity.supportFragmentManager
        val fragment = fragments.fragmentFactory.instantiate(activity.classLoader, case.className)
        fragment.arguments = arguments
        if (fragment is DialogFragment) {
            fragment.showNow(fragments, "darkroom")
        } else {
            fragments.beginTransaction().add(android.R.id.content, fragment, "darkroom").commitNow()
        }
    }

    /** The navigation launcher, when the module uses Navigation (its source part is only compiled then). */
    private fun navLauncher(): FragmentNavLauncher? = runCatching {
        Class.forName("com.netbug94.darkroom.android.runtime.NavLauncher").getDeclaredConstructor().newInstance() as FragmentNavLauncher
    }.getOrNull()

    /**
     * The destination's arguments: its default values, null where allowed, and placeholders for required ones
     * ("", 0, false, the first enum value, data classes built by [Placeholders]). When even that isn't possible the
     * argument is left out (the Fragment may then fail, and is listed as "couldn't render").
     */
    private fun arguments(case: FragmentCase): Bundle {
        val bundle = Bundle()
        for (arg in case.destination?.arguments.orEmpty()) {
            val value = arg.defaultValue
            when (arg.type) {
                "string" -> bundle.putString(arg.name, value?.removeSurrounding("\"") ?: if (arg.nullable) null else "")
                "integer", "reference" -> bundle.putInt(arg.name, value?.toIntOrNull() ?: 0)
                "long" -> bundle.putLong(arg.name, value?.removeSuffix("L")?.toLongOrNull() ?: 0L)
                "float" -> bundle.putFloat(arg.name, value?.toFloatOrNull() ?: 0f)
                "boolean" -> bundle.putBoolean(arg.name, value?.toBooleanStrictOrNull() ?: false)
                "string[]" -> bundle.putStringArray(arg.name, if (arg.nullable && value == null) null else emptyArray())
                else -> {
                    val cls = runCatching { Class.forName(arg.type) }.getOrNull()
                    when {
                        cls?.isEnum == true -> {
                            @Suppress("UNCHECKED_CAST")
                            val constants = cls.enumConstants as Array<Enum<*>>
                            val constant = constants.firstOrNull { it.name == value } ?: constants.firstOrNull()
                            bundle.putSerializable(arg.name, constant)
                        }
                        arg.nullable && (value == null || value == "@null") -> bundle.putParcelable(arg.name, null)
                        cls != null -> when (val placeholder = Placeholders.create(cls)) {
                            is android.os.Parcelable -> bundle.putParcelable(arg.name, placeholder)
                            is java.io.Serializable -> bundle.putSerializable(arg.name, placeholder)
                        }
                    }
                }
            }
        }
        return bundle
    }

    /** Fragment class name → its destination, from every navigation graph XML of the module. */
    private fun navDestinations(resDirs: List<File>): Map<String, NavDestinationInfo> {
        val files = resDirs.flatMap { res ->
            res.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith("navigation") }
                .flatMap { dir -> dir.listFiles().orEmpty().filter { it.name.endsWith(".xml") } }
        }
        val result = mutableMapOf<String, NavDestinationInfo>()
        for (file in files) {
            val root = runCatching {
                DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file).documentElement
            }.getOrNull() ?: continue
            root.getElementsByTagName("*").let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }
                .filter { it.localName == "fragment" || it.localName == "dialog" }
                .forEach { e ->
                    val name = e.getAttributeNS(ANDROID, "name").ifEmpty { return@forEach }
                    val id = e.getAttributeNS(ANDROID, "id").substringAfter('/', "").ifEmpty { return@forEach }
                    val args = e.childNodes.let { nodes -> (0 until nodes.length).map { nodes.item(it) } }
                        .filterIsInstance<Element>().filter { it.localName == "argument" }
                        .map {
                            NavArgument(
                                name = it.getAttributeNS(ANDROID, "name"),
                                type = it.getAttributeNS(APP, "argType").ifEmpty { "string" },
                                defaultValue = it.getAttributeNS(ANDROID, "defaultValue").ifEmpty { null },
                                nullable = it.getAttributeNS(APP, "nullable") == "true",
                            )
                        }
                    result.putIfAbsent(name, NavDestinationInfo(id, e.localName == "dialog", args))
                }
        }
        return result
    }

    private const val ANDROID = "http://schemas.android.com/apk/res/android"
    private const val APP = "http://schemas.android.com/apk/res-auto"
}
