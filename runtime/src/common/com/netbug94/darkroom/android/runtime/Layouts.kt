package com.netbug94.darkroom.android.runtime

import java.io.File

/** One XML layout to screenshot, in day or night mode. */
class LayoutCase(
    val name: String,
    val layoutId: Int,
    /** The layout's source file (for `tools:` attributes), from the default `layout` folder when there is one. */
    val source: File,
    /** All the module's `res` folders, to find `<include>`d layouts. */
    val resDirs: List<File>,
    val night: Boolean,
) : Shot {
    override val path: String = "layout/$name" + if (night) "__Night" else "__Day"
    override val displayName: String = "$name [${if (night) "Night" else "Day"}]"

    override fun toString(): String = displayName
}

/**
 * Finds the module's own layouts in its `res` folders (`-Ddarkroom.resDirs`, from the init script) and their ids
 * in the module's own R class (`<namespace>.R$layout`). Night cases only when the module has `-night` resources.
 */
internal object Layouts {
    fun scan(): List<LayoutCase> {
        val namespace = System.getProperty("darkroom.packages").orEmpty().substringBefore(',').trim()
        val resDirs = System.getProperty("darkroom.resDirs").orEmpty().split(File.pathSeparator)
            .filter { it.isNotBlank() }.map(::File).filter { it.isDirectory }
        if (namespace.isEmpty() || resDirs.isEmpty()) return emptyList()

        val ids = runCatching { Class.forName("$namespace.R\$layout") }.getOrNull()
            ?.fields?.associate { it.name to it.getInt(null) }
            ?: return emptyList()

        val folders = resDirs.flatMap { res -> res.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith("layout") } }
        val files = folders.flatMap { dir -> dir.listFiles().orEmpty().filter { it.name.endsWith(".xml") } }
        val byName = files.groupBy { it.name.removeSuffix(".xml") }
        val hasNight = resDirs.any { res -> res.listFiles().orEmpty().any { it.isDirectory && "-night" in it.name } }

        return byName.keys.sorted().mapNotNull { name ->
            val id = ids[name] ?: return@mapNotNull null
            val source = byName.getValue(name).let { list -> list.firstOrNull { it.parentFile.name == "layout" } ?: list.first() }
            listOfNotNull(false, if (hasNight) true else null).map { night -> LayoutCase(name, id, source, resDirs, night) }
        }.flatten()
    }
}

/** Opens a layout full screen in [host] (with the app's theme), fills in its `tools:` sample content, and captures it. */
internal object LayoutScreenshot {
    fun take(case: LayoutCase, host: Class<out androidx.appcompat.app.AppCompatActivity>) {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        Offline.install()
        FixedRandom.install()
        ImageLoads.install(app)
        AppServices.install(app)
        org.robolectric.Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(android.content.ComponentName(app, host))
        // Not closed afterwards: closing waits for the UI thread to be idle, which never happens on a screen that
        // keeps posting work. Robolectric tears the activity down between tests.
        androidx.test.core.app.ActivityScenario.launch(host).let { scenario ->
            scenario.onActivity { activity ->
                activity.setContentView(case.layoutId)
                val content = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
                ToolsAttributes.apply(case, content)
                ViewSettle.settle()
                // One root: capture it (a list item is captured at its own size). Several (a <merge>): the frame.
                val target = if (content.childCount == 1) content.getChildAt(0) else content
                Output.writePng(case, Screenshot.take(activity, target))
            }
        }
    }
}
