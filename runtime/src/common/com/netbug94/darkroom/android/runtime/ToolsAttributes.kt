package com.netbug94.darkroom.android.runtime

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Fills an inflated layout with its `tools:` sample content, like Android Studio's layout preview: the build
 * removes `tools:` attributes, so they're read from the layout's source file and applied to the inflated views.
 *
 * The XML tree and the view tree are walked together (`<include>` and `<merge>` resolved), so views without an
 * id get their sample content too. Where a view builds its own children (e.g. TextInputLayout), the walk falls
 * back to matching by id inside it.
 *
 * Supported: text, hint, src, background, visibility, checked, progress.
 */
internal object ToolsAttributes {
    private const val TOOLS = "http://schemas.android.com/tools"
    private const val ANDROID = "http://schemas.android.com/apk/res/android"
    private val nonViewTags = setOf("requestFocus", "tag", "data")

    fun apply(case: LayoutCase, content: ViewGroup) {
        val root = parse(case.source) ?: return
        val views = (0 until content.childCount).map { content.getChildAt(it) }
        walk(expand(listOf(root), case.resDirs, depth = 0), views, case.resDirs, content.context)
    }

    private fun walk(elements: List<Element>, views: List<View>, resDirs: List<File>, context: Context) {
        if (elements.size != views.size) {
            elements.forEach { byId(it, views, resDirs, context) }
            return
        }
        elements.zip(views).forEach { (element, view) ->
            applyTo(element, view, context)
            if (view is ViewGroup) {
                val childElements = expand(element.childElements(), resDirs, depth = 0)
                val childViews = (0 until view.childCount).map { view.getChildAt(it) }
                if (childElements.isNotEmpty()) walk(childElements, childViews, resDirs, context)
            }
        }
    }

    /** Fallback: find the element's view (and its children's) by android:id anywhere under [views]. */
    private fun byId(element: Element, views: List<View>, resDirs: List<File>, context: Context) {
        val id = element.getAttributeNS(ANDROID, "id").substringAfter('/', "")
        if (id.isNotEmpty()) {
            val resId = context.resources.getIdentifier(id, "id", context.packageName)
            if (resId != 0) views.firstNotNullOfOrNull { it.findViewById<View>(resId) }?.let { applyTo(element, it, context) }
        }
        expand(element.childElements(), resDirs, depth = 0).forEach { byId(it, views, resDirs, context) }
    }

    /** XML elements as the views they become: `<include>` → the included root (or its `<merge>` children). */
    private fun expand(elements: List<Element>, resDirs: List<File>, depth: Int): List<Element> = elements.flatMap { e ->
        when {
            e.tagName in nonViewTags -> emptyList()
            e.tagName == "layout" -> expand(e.childElements(), resDirs, depth) // data binding wrapper
            e.tagName == "merge" -> expand(e.childElements(), resDirs, depth)
            e.tagName == "include" && depth < 10 -> {
                val name = e.getAttribute("layout").substringAfter("@layout/", "")
                val file = resDirs.firstNotNullOfOrNull { res ->
                    File(res, "layout/$name.xml").takeIf { it.isFile }
                }
                val included = file?.let(::parse) ?: return@flatMap emptyList()
                expand(listOf(included), resDirs, depth + 1)
            }
            else -> listOf(e)
        }
    }

    private fun applyTo(element: Element, view: View, context: Context) {
        fun tools(name: String): String? = element.getAttributeNS(TOOLS, name).takeIf { it.isNotEmpty() }
        tools("text")?.let { value -> (view as? TextView)?.text = string(value, context) }
        tools("hint")?.let { value -> (view as? TextView)?.hint = string(value, context) }
        tools("src")?.let { value -> drawable(value, context)?.let { (view as? ImageView)?.setImageDrawable(it) } }
        tools("background")?.let { value -> drawable(value, context)?.let { view.background = it } }
        tools("visibility")?.let { value ->
            view.visibility = when (value) {
                "gone" -> View.GONE
                "invisible" -> View.INVISIBLE
                else -> View.VISIBLE
            }
        }
        tools("checked")?.let { value -> (view as? CompoundButton)?.isChecked = value == "true" }
        tools("progress")?.toIntOrNull()?.let { value -> (view as? ProgressBar)?.progress = value }
    }

    private fun string(value: String, context: Context): CharSequence =
        resource(value, "string", context)?.let { context.getText(it) } ?: value

    private fun drawable(value: String, context: Context): Drawable? {
        if (value.startsWith("#")) return runCatching { ColorDrawable(android.graphics.Color.parseColor(value)) }.getOrNull()
        val type = if (value.startsWith("@color/") || value.startsWith("@android:color/")) "color" else "drawable"
        val id = resource(value, type, context) ?: resource(value, "mipmap", context) ?: return null
        return runCatching { ContextCompat.getDrawable(context, id) }.getOrNull()
    }

    /** `@string/name`, `@android:drawable/name` → resource id, or null for plain values. */
    private fun resource(value: String, type: String, context: Context): Int? {
        if (!value.startsWith("@")) return null
        val android = value.startsWith("@android:")
        val name = value.substringAfter('/', "").ifEmpty { return null }
        val pkg = if (android) "android" else context.packageName
        return context.resources.getIdentifier(name, type, pkg).takeIf { it != 0 }
    }

    private fun parse(file: File): Element? = runCatching {
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file).documentElement
    }.getOrNull()

    private fun Element.childElements(): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>()
}
