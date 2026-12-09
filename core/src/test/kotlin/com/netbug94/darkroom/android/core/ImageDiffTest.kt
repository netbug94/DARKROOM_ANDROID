package com.netbug94.darkroom.android.core

import java.awt.Rectangle
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageDiffTest {
    private fun image(w: Int = 10, h: Int = 10, color: Int = 0xFFFFFFFF.toInt()) =
        BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).apply {
            for (x in 0 until w) for (y in 0 until h) setRGB(x, y, color)
        }

    @Test
    fun identicalImagesHaveNoChanges() {
        val result = ImageDiff().compare(image(), image())
        assertEquals(0, result.changedPixels)
        assertNull(result.changedArea)
        assertTrue(result.passes(0.0))
    }

    @Test
    fun smallColorNoiseIsTolerated() {
        val noisy = image().apply { setRGB(3, 3, 0xFFFAFAFA.toInt()) }
        assertEquals(0, ImageDiff(channelTolerance = 8).compare(image(), noisy).changedPixels)
    }

    @Test
    fun realChangeIsDetectedWithBoundingBox() {
        val changed = image().apply { setRGB(2, 4, 0xFF000000.toInt()); setRGB(5, 6, 0xFF000000.toInt()) }
        val result = ImageDiff().compare(image(), changed)
        assertEquals(2, result.changedPixels)
        assertEquals(Rectangle(2, 4, 4, 3), result.changedArea)
        assertFalse(result.passes(1.0))
    }

    @Test
    fun ignoredRegionsAreSkipped() {
        val changed = image().apply { setRGB(1, 1, 0xFF000000.toInt()) }
        val result = ImageDiff().compare(image(), changed, ignore = listOf(Rectangle(0, 0, 3, 3)))
        assertEquals(0, result.changedPixels)
    }

    @Test
    fun sizeChangeFails() {
        val result = ImageDiff().compare(image(), image(h = 12))
        assertTrue(result.sizeChanged)
        assertFalse(result.passes(100.0))
    }
}
