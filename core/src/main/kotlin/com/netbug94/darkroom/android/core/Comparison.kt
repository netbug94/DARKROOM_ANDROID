package com.netbug94.darkroom.android.core

import java.io.File
import javax.imageio.ImageIO

/**
 * One screenshot (or crash) the runtime wrote to a run folder: `<run>/<module>/<path>.png` or
 * `<path>.error.txt`. [key] (`<module>/<path>`) is the same on every branch, which is how screens are matched.
 */
data class Capture(val key: String, val png: File?, val error: File?) {
    val name: String get() = ScreenNames.fromPath(key)
    val rendered: Boolean get() = png != null && error == null
    val reason: String get() = error?.let { Comparison.rootCause(it.readText()) } ?: "no screenshot"
}

object Captures {
    fun read(runDir: File): List<Capture> {
        if (!runDir.isDirectory) return emptyList()
        val byKey = sortedMapOf<String, Pair<File?, File?>>()
        runDir.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.relativeTo(runDir).invariantSeparatorsPath
            when {
                relative.endsWith(".png") -> byKey.merge(relative.removeSuffix(".png"), file to null) { a, _ -> file to a.second }
                relative.endsWith(".error.txt") -> byKey.merge(relative.removeSuffix(".error.txt"), null to file) { a, _ -> a.first to file }
            }
        }
        return byKey.map { (key, files) -> Capture(key, files.first, files.second) }
    }
}

/** What happened to one screen, comparing this branch with the golden branch. */
data class ScreenResult(
    val key: String,
    val status: Status,
    val golden: File? = null,
    val current: File? = null,
    /** Changed pixels in red over a faded copy of the current screen, for CHANGED screens. */
    val diff: File? = null,
    /** Fraction of pixels that changed (0..1), for CHANGED screens. */
    val diffFraction: Double? = null,
    /** Why the screen couldn't be rendered (FAILED, BROKE), or a note (NEW screens that crashed on the golden branch). */
    val reason: String? = null,
) {
    val name: String get() = ScreenNames.fromPath(key)

    enum class Status {
        /** Same pixels on both branches. */
        UNCHANGED,
        /** Rendered on both, pixels differ. */
        CHANGED,
        /** Only rendered on this branch. */
        NEW,
        /** Only on the golden branch. */
        REMOVED,
        /** Rendered on the golden branch, crashes on this one. */
        BROKE,
        /** Crashes on both branches (or only exists here and crashes): the screen needs setup Darkroom can't give it. */
        FAILED,
    }
}

data class Comparison(val screens: List<ScreenResult>) {
    fun with(status: ScreenResult.Status) = screens.filter { it.status == status }

    /** Screens someone should look at; none means everything matches. */
    val differences: List<ScreenResult>
        get() = screens.filter { it.status !in setOf(ScreenResult.Status.UNCHANGED, ScreenResult.Status.FAILED) }

    companion object {
        /**
         * Compares this branch's captures with the golden branch's. Diff images of changed screens go to [diffsDir].
         */
        fun of(golden: List<Capture>, current: List<Capture>, diffsDir: File, diff: ImageDiff = ImageDiff()): Comparison {
            diffsDir.deleteRecursively()
            val goldenByKey = golden.associateBy { it.key }
            val currentKeys = current.mapTo(HashSet()) { it.key }
            val results = current.map { c ->
                val g = goldenByKey[c.key]?.takeIf { it.rendered }
                when {
                    !c.rendered && g != null -> ScreenResult(c.key, ScreenResult.Status.BROKE, golden = g.png, reason = c.reason)
                    !c.rendered -> ScreenResult(c.key, ScreenResult.Status.FAILED, reason = c.reason)
                    g == null -> ScreenResult(
                        c.key, ScreenResult.Status.NEW, current = c.png,
                        reason = goldenByKey[c.key]?.let { "Couldn't render on the golden branch: ${it.reason}" },
                    )
                    else -> compare(c.key, g.png!!, c.png!!, diffsDir, diff)
                }
            } + golden.filter { it.rendered && it.key !in currentKeys }.map {
                ScreenResult(it.key, ScreenResult.Status.REMOVED, golden = it.png)
            }
            return Comparison(results.sortedBy { it.key })
        }

        private fun compare(key: String, golden: File, current: File, diffsDir: File, diff: ImageDiff): ScreenResult {
            val expected = ImageIO.read(golden)
            val actual = ImageIO.read(current)
            val result = diff.compare(expected, actual)
            if (result.passes(0.0)) return ScreenResult(key, ScreenResult.Status.UNCHANGED, golden = golden, current = current)
            val diffFile = File(diffsDir, "$key.diff.png").apply { parentFile.mkdirs() }
            ImageIO.write(result.diffImage, "png", diffFile)
            return ScreenResult(
                key, ScreenResult.Status.CHANGED, golden = golden, current = current, diff = diffFile,
                diffFraction = result.changedPercent / 100,
            )
        }

        /** The innermost "Caused by:" of a stack trace, as "ExceptionName: message" (first line, trimmed). */
        fun rootCause(trace: String): String {
            val first = trace.lineSequence().firstOrNull().orEmpty()
            // Darkroom's own explanations (e.g. "The screen shut down the test process") are plain sentences.
            if (first.isNotBlank() && !first.contains("Exception") && !first.contains("Error") && first.endsWith(".")) return first
            val line = trace.lineSequence().lastOrNull { it.trimStart().startsWith("Caused by:") }
                ?.substringAfter("Caused by:")
                ?: first
            val exception = line.trim().substringBefore(":").substringAfterLast('.')
            val text = line.substringAfter(":", "").trim()
            return (if (text.isEmpty()) exception else "$exception: $text").take(160)
        }
    }
}

/** Readable names from capture paths. */
object ScreenNames {
    /** `app/com/app/ui/HomeKt.HomePreview__Night_es` -> `HomePreview [Night es]` */
    fun fromPath(key: String): String {
        val file = key.substringAfterLast('/')
        val preview = file.substringBefore("__").substringAfterLast('.')
        val label = file.substringAfter("__", "").replace('_', ' ')
        return if (label.isEmpty()) preview else "$preview [$label]"
    }
}
