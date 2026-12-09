package com.netbug94.darkroom.android.core

import com.netbug94.darkroom.android.core.ScreenResult.Status
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ComparisonTest {
    private val home = createTempDirectory("darkroom").toFile()
    private val golden = File(home, "golden")
    private val current = File(home, "current")

    @Test
    fun `readable names from capture paths`() {
        assertEquals("HomePreview", ScreenNames.fromPath("app/com/app/ui/ScreensKt.HomePreview"))
        assertEquals("HomePreview [Night es]", ScreenNames.fromPath("app/com/app/ui/ScreensKt.HomePreview__Night_es"))
    }

    @Test
    fun `root cause is the innermost Caused by, or Darkroom's own sentence`() {
        val trace = """
            java.lang.reflect.UndeclaredThrowableException
            	at Foo.bar(Foo.kt:1)
            Caused by: java.lang.reflect.InvocationTargetException
            Caused by: java.lang.IllegalStateException: CompositionLocal Fragment not present
            	at Baz.qux(Baz.kt:2)
        """.trimIndent()
        assertEquals("IllegalStateException: CompositionLocal Fragment not present", Comparison.rootCause(trace))
        assertEquals("NoSuchElementException", Comparison.rootCause("java.util.NoSuchElementException\n\tat X.y(X.kt:3)"))
        assertEquals(
            "The screen shut down the test process (the app's code called exit).",
            Comparison.rootCause("The screen shut down the test process (the app's code called exit).\n\nThread main:"),
        )
    }

    @Test
    fun `every kind of difference`() {
        png(golden, "app/a/AKt.Same", BLUE); png(current, "app/a/AKt.Same", BLUE)
        png(golden, "app/a/AKt.Changed__Night", BLUE); png(current, "app/a/AKt.Changed__Night", RED)
        png(current, "app/a/AKt.Added", BLUE)
        png(golden, "app/a/AKt.Gone", BLUE)
        png(golden, "app/a/AKt.Broke", BLUE); error(current, "app/a/AKt.Broke", "java.lang.IllegalStateException: boom")
        error(golden, "app/a/AKt.Fixed", "java.lang.IllegalStateException: old"); png(current, "app/a/AKt.Fixed", BLUE)
        error(golden, "app/a/AKt.Never", "java.lang.NullPointerException"); error(current, "app/a/AKt.Never", "java.lang.NullPointerException")

        val c = Comparison.of(Captures.read(golden), Captures.read(current), File(home, "diffs"))

        assertEquals(listOf("Same"), c.with(Status.UNCHANGED).map { it.name })
        val changed = c.with(Status.CHANGED).single()
        assertEquals("Changed [Night]", changed.name)
        assertEquals(1.0, changed.diffFraction)
        assertTrue(assertNotNull(changed.diff).isFile)
        assertEquals(listOf("Added", "Fixed"), c.with(Status.NEW).map { it.name })
        assertEquals("Couldn't render on the golden branch: IllegalStateException: old", c.with(Status.NEW).last().reason)
        assertEquals(listOf("Gone"), c.with(Status.REMOVED).map { it.name })
        assertEquals(listOf("IllegalStateException: boom"), c.with(Status.BROKE).map { it.reason })
        assertEquals(listOf("Never"), c.with(Status.FAILED).map { it.name })
        assertEquals(5, c.differences.size)

        val sides = HtmlReport.Sides("app", "main (abc1234)", "feature", goldenTime = java.time.Instant.parse("2024-03-02T10:00:00Z"))
        val page = HtmlReport.write(c, sides, File(home, "report"))
        val html = page.readText()
        assertTrue("5 of 6 screens differ from main (abc1234)" in html)
        assertTrue("1 couldn't render" in html)
        assertTrue("Committed Mar " in html && "2024" in html)
        assertTrue(File(page.parentFile, "images").list()!!.size >= 6)
    }

    @Test
    fun `all screens match`() {
        png(golden, "app/a/AKt.One", BLUE); png(current, "app/a/AKt.One", BLUE)
        error(golden, "app/a/AKt.Never", "java.lang.NullPointerException"); error(current, "app/a/AKt.Never", "java.lang.NullPointerException")

        val c = Comparison.of(Captures.read(golden), Captures.read(current), File(home, "diffs"))

        assertTrue(c.differences.isEmpty())
        val html = HtmlReport.write(c, HtmlReport.Sides("app", "main", "feature"), File(home, "report")).readText()
        assertTrue("✔ The only screen matches main" in html)
    }

    private fun png(dir: File, key: String, argb: Int) {
        val image = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)
        for (x in 0 until 4) for (y in 0 until 4) image.setRGB(x, y, argb)
        val file = File(dir, "$key.png").apply { parentFile.mkdirs() }
        ImageIO.write(image, "png", file)
    }

    private fun error(dir: File, key: String, trace: String) {
        File(dir, "$key.error.txt").apply { parentFile.mkdirs() }.writeText("$trace\n\tat X.y(X.kt:1)")
    }

    private companion object {
        const val BLUE = 0xFF0000FF.toInt()
        const val RED = 0xFFFF0000.toInt()
    }
}
