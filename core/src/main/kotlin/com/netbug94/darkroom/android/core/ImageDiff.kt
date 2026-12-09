package com.netbug94.darkroom.android.core

import java.awt.Rectangle
import java.awt.image.BufferedImage
import kotlin.math.abs

data class DiffResult(
    val changedPixels: Int,
    val totalPixels: Int,
    val changedArea: Rectangle?,
    val diffImage: BufferedImage,
    val sizeChanged: Boolean,
) {
    val changedPercent: Double get() = if (totalPixels == 0) 0.0 else changedPixels * 100.0 / totalPixels

    fun passes(maxChangedPercent: Double): Boolean = !sizeChanged && changedPercent <= maxChangedPercent
}

/**
 * Compares two screenshots. A pixel only counts as changed if any color channel differs by more than
 * [channelTolerance] (0-255), which filters out anti-aliasing noise that strict differs reject.
 */
class ImageDiff(private val channelTolerance: Int = 8) {

    fun compare(golden: BufferedImage, actual: BufferedImage, ignore: List<Rectangle> = emptyList()): DiffResult {
        val width = maxOf(golden.width, actual.width)
        val height = maxOf(golden.height, actual.height)
        val diff = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        var changed = 0
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = -1
        var maxY = -1

        for (y in 0 until height) {
            for (x in 0 until width) {
                val inGolden = x < golden.width && y < golden.height
                val inActual = x < actual.width && y < actual.height
                val base = if (inActual) actual.getRGB(x, y) else 0

                if (ignore.any { it.contains(x, y) }) {
                    diff.setRGB(x, y, faded(base))
                    continue
                }

                val isChanged = !inGolden || !inActual || differs(golden.getRGB(x, y), actual.getRGB(x, y))
                if (isChanged) {
                    changed++
                    if (x < minX) minX = x
                    if (y < minY) minY = y
                    if (x > maxX) maxX = x
                    if (y > maxY) maxY = y
                    diff.setRGB(x, y, HIGHLIGHT)
                } else {
                    diff.setRGB(x, y, faded(base))
                }
            }
        }

        val area = if (maxX >= 0) Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1) else null
        return DiffResult(
            changedPixels = changed,
            totalPixels = width * height,
            changedArea = area,
            diffImage = diff,
            sizeChanged = golden.width != actual.width || golden.height != actual.height,
        )
    }

    private fun differs(a: Int, b: Int): Boolean {
        if (a == b) return false
        for (shift in intArrayOf(0, 8, 16, 24)) {
            if (abs(((a shr shift) and 0xFF) - ((b shr shift) and 0xFF)) > channelTolerance) return true
        }
        return false
    }

    // Unchanged pixels are drawn semi-transparent so red highlights stand out.
    private fun faded(argb: Int): Int = (argb and 0x00FFFFFF) or (0x40 shl 24)

    private companion object {
        const val HIGHLIGHT = 0xFFFF0000.toInt()
    }
}
