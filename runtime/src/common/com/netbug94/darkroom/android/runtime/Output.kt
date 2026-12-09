package com.netbug94.darkroom.android.runtime

import android.graphics.Bitmap
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File

/**
 * Where results go: `<darkroom.outputDir>/<preview path>.png`, or `.error.txt` with the stack trace when the
 * preview crashed. The darkroom CLI reads these files after Gradle finishes.
 */
/** Robolectric qualifiers for a Pixel 4a, Darkroom's default screen. */
const val PIXEL_4A = "w393dp-h851dp-normal-long-notround-any-440dpi-keyshidden-nonav"

/** One screenshot the runtime takes: a Compose preview, an XML layout, a Fragment. */
interface Shot {
    /** File path without extension, relative to the module's output folder, e.g. `com/app/HomeKt.HomePreview__Night`. */
    val path: String

    /** What reports and test names show, e.g. `HomePreview [Night]`. */
    val displayName: String
}

internal object Output {
    private val dir: File
        get() = File(System.getProperty("darkroom.outputDir") ?: error("darkroom.outputDir is not set"))

    private fun png(case: Shot) = File(dir, "${case.path}.png")
    private fun error(case: Shot) = File(dir, "${case.path}.error.txt")

    /**
     * Written with the JDK's ImageIO, called by name: the tests run on a desktop JVM that has it, but Kotlin compiled
     * by the Kotlin Gradle plugin (AGP 8) compiles them against Android's classes, which don't include java.awt.
     */
    fun writePng(case: Shot, bitmap: Bitmap) {
        val (w, h) = bitmap.width to bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val int = Int::class.javaPrimitiveType
        val bufferedImage = Class.forName("java.awt.image.BufferedImage")
        val image = bufferedImage.getConstructor(int, int, int).newInstance(w, h, TYPE_INT_ARGB)
        bufferedImage.getMethod("setRGB", int, int, int, int, IntArray::class.java, int, int)
            .invoke(image, 0, 0, w, h, pixels, 0, w)
        val file = png(case).apply { parentFile.mkdirs() }
        val written = Class.forName("javax.imageio.ImageIO")
            .getMethod("write", Class.forName("java.awt.image.RenderedImage"), String::class.java, File::class.java)
            .invoke(null, image, "png", file) as Boolean
        check(written) { "No PNG writer available" }
    }

    /** java.awt.image.BufferedImage.TYPE_INT_ARGB */
    private const val TYPE_INT_ARGB = 2

    /**
     * Outermost rule: a crashing preview is written down as `.error.txt` and the test still passes,
     * so one broken preview never stops the run.
     */
    class Recorder(private val case: Shot) : TestRule {
        override fun apply(base: Statement, description: Description): Statement = object : Statement() {
            override fun evaluate() {
                png(case).delete()
                error(case).delete()
                ExitWatch.current = case
                try {
                    base.evaluate()
                } catch (t: Throwable) {
                    png(case).delete()
                    error(case).apply { parentFile.mkdirs() }.writeText(t.stackTraceToString())
                } finally {
                    ExitWatch.current = null
                }
            }
        }
    }

    /**
     * App code run by a screen may end the whole test process (`exitProcess`, `System.exit`). Then the screen
     * being captured is recorded as "couldn't render", with the stack of the code that ended the process.
     */
    private object ExitWatch {
        @Volatile var current: Shot? = null

        init {
            Runtime.getRuntime().addShutdownHook(Thread {
                val case = current ?: return@Thread
                val stacks = Thread.getAllStackTraces().entries
                    .filter { (_, frames) -> frames.any { it.className == "java.lang.Shutdown" || it.methodName == "exit" } }
                    .ifEmpty { Thread.getAllStackTraces().entries }
                    .joinToString("\n\n") { (thread, frames) ->
                        "Thread ${thread.name}:\n" + frames.joinToString("\n") { "\tat $it" }
                    }
                val stopped = "java.lang.Terminator" in stacks // a signal (Ctrl+C, the run was stopped), not the app
                val reason = if (stopped) "The run was stopped while this screen was being captured."
                else "The screen shut down the test process (the app's code called exit)."
                runCatching { error(case).apply { parentFile.mkdirs() }.writeText("$reason\n\n$stacks") }
            })
        }
    }
}
