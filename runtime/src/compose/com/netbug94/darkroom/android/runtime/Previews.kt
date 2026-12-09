package com.netbug94.darkroom.android.runtime

import sergio.sastre.composable.preview.scanner.android.AndroidComposablePreviewScanner
import sergio.sastre.composable.preview.scanner.android.AndroidPreviewInfo
import sergio.sastre.composable.preview.scanner.core.preview.ComposablePreview
import java.io.File

/**
 * One preview to screenshot.
 * - [path]: file path without extension, e.g. `com/example/ui/HomeKt.HomePreview__Night`.
 * - [displayName]: what reports show, e.g. `HomePreview [Night]`.
 */
class PreviewCase(
    val preview: ComposablePreview<AndroidPreviewInfo>,
    override val path: String,
    override val displayName: String,
) : Shot {
    override fun toString(): String = displayName

    /**
     * What Darkroom invokes: the preview the scanner wraps. The scanner's wrapper is compiled against a newer Compose
     * than many apps use (it calls Composer.startReplaceGroup, Compose 1.7+) and only adds a replace group around the
     * call; the wrapped preview is invoked through Compose's own reflection, which works on the app's Compose. Called
     * from Darkroom's code, compiled with the app's own Compose, previews render on the app's version.
     */
    val invocable: ComposablePreview<AndroidPreviewInfo> by lazy {
        @Suppress("UNCHECKED_CAST")
        preview.javaClass.declaredFields.firstOrNull { ComposablePreview::class.java.isAssignableFrom(it.type) }
            ?.apply { isAccessible = true }?.get(preview) as? ComposablePreview<AndroidPreviewInfo> ?: preview
    }
}

/** Finds the module's @Previews with ComposablePreviewScanner and gives each a stable, unique name. */
internal object Previews {

    fun scan(): List<PreviewCase> {
        val packages = System.getProperty("darkroom.packages").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        require(packages.isNotEmpty()) { "darkroom.packages is not set" }
        // @PreviewParameter providers build their sample values here, and those may be random.
        FixedRandom.install()

        val ownClasses = OwnClasses(System.getProperty("darkroom.classDirs").orEmpty())
        val previews = AndroidComposablePreviewScanner()
            .scanPackageTrees(*packages.toTypedArray())
            .includePrivatePreviews()
            .getPreviews()
            // The app's classpath also holds its library modules (often in the same package tree):
            // keep only previews compiled in this module, so each preview is captured once.
            .filter { ownClasses.contains(it.declaringClass) }

        return previews
            .groupBy { it.declaringClass to it.methodName }
            .flatMap { (_, group) -> name(group) }
            .sortedBy { it.path }
    }

    /** Names the previews of one function: its @Preview name, then more detail only if names clash. */
    private fun name(group: List<ComposablePreview<AndroidPreviewInfo>>): List<PreviewCase> {
        var labels = group.map { label(it, detailed = false) }
        if (labels.toSet().size < labels.size) labels = group.map { label(it, detailed = true) }
        val seen = mutableMapOf<String, Int>()
        labels = labels.map { label ->
            val count = seen.merge(label, 1, Int::plus)!!
            if (count == 1) label else listOf(label, "$count").filter { it.isNotEmpty() }.joinToString("_")
        }
        return group.zip(labels) { preview, label ->
            val cls = preview.declaringClass
            val file = cls.replace('.', '/') + "." + preview.methodName + if (label.isEmpty()) "" else "__$label"
            PreviewCase(preview, file, preview.methodName + if (label.isEmpty()) "" else " [${label.replace('_', ' ')}]")
        }
    }

    private fun label(preview: ComposablePreview<AndroidPreviewInfo>, detailed: Boolean): String {
        val info = preview.previewInfo
        val parts = buildList {
            add(info.name)
            if (detailed) {
                add(info.group)
                if (info.uiMode and NIGHT_MASK == NIGHT_YES) add("night")
                add(info.locale)
                if (info.fontScale != 1f) add("font${info.fontScale}")
                if (info.widthDp > 0 || info.heightDp > 0) add("${info.widthDp}x${info.heightDp}")
                add(info.device.substringAfter(':'))
            }
            preview.previewIndex?.let { add(preview.previewIndexDisplayName ?: "$it") } // @PreviewParameter
        }
        return parts.map { it.replace(UNSAFE, "_").trim('_') }.filter { it.isNotEmpty() }.joinToString("_")
    }

    private val UNSAFE = Regex("[^A-Za-z0-9.-]+")
    private const val NIGHT_MASK = 0x30 // Configuration.UI_MODE_NIGHT_MASK
    private const val NIGHT_YES = 0x20

    /** Classes compiled by this module (its Kotlin/Java output folders, passed by the init script). */
    private class OwnClasses(dirs: String) {
        private val roots = dirs.split(File.pathSeparator).filter { it.isNotBlank() }.map(::File).filter { it.isDirectory }

        fun contains(className: String): Boolean {
            if (roots.isEmpty()) return true // unknown layout: don't filter
            // The scanner reports nested classes with dots (Outer.Inner); try each dot as a '$' from the right.
            var candidate = className
            while (true) {
                val relative = candidate.replace('.', '/') + ".class"
                if (roots.any { File(it, relative).isFile }) return true
                val lastDot = candidate.lastIndexOf('.')
                if (lastDot < 0) return false
                candidate = candidate.substring(0, lastDot) + '$' + candidate.substring(lastDot + 1)
            }
        }
    }
}
