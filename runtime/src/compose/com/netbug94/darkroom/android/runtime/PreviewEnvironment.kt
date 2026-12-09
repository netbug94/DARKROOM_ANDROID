// Adapted from Roborazzi (https://github.com/takahirom/roborazzi), Apache License 2.0:
// RoborazziComposeOptions.kt (size, background, uiMode, locale, fontScale options) and
// RoborazziPreviewScannerSupport.kt (preview device, configuration rule). See runtime/NOTICE.md in the Darkroom repo.
package com.netbug94.darkroom.android.runtime

import android.app.Activity
import android.graphics.Color
import android.util.DisplayMetrics
import androidx.compose.runtime.Composable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowDisplay
import sergio.sastre.composable.preview.scanner.android.AndroidPreviewInfo
import sergio.sastre.composable.preview.scanner.android.device.domain.RobolectricDeviceQualifierBuilder

/**
 * Applies a preview's @Preview settings to the Robolectric device before its Activity starts (device, size,
 * night mode, locale, font scale), and puts the device back afterwards.
 */
internal class PreviewEnvironment(private val info: AndroidPreviewInfo) : TestRule {

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val savedQualifiers = RuntimeEnvironment.getQualifiers()
            val savedFontScale = RuntimeEnvironment.getFontScale()
            try {
                DarkroomActivity.register()
                RuntimeEnvironment.setQualifiers(qualifiers().joinToString(" ") { "+$it" })
                if (info.fontScale > 0f && info.fontScale != savedFontScale) RuntimeEnvironment.setFontScale(info.fontScale)
                base.evaluate()
            } finally {
                RuntimeEnvironment.setQualifiers(savedQualifiers)
                if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
            }
        }
    }

    private fun qualifiers(): List<String> = buildList {
        if (info.device.isNotBlank()) RobolectricDeviceQualifierBuilder.build(info.device)?.let { add(it) }
        sizeQualifier()?.let { add(it) }
        add(if (info.uiMode and NIGHT_MASK == NIGHT_YES) "night" else "notnight")
        add(info.locale.ifBlank { "en" })
    }

    private fun sizeQualifier(): String? {
        val (w, h) = info.widthDp to info.heightDp
        if (w <= 0 && h <= 0) return null
        val parts = mutableListOf<String>()
        if (w > 0) parts += "w${w}dp"
        if (h > 0) parts += "h${h}dp"
        val (fullW, fullH) = if (w > 0 && h > 0) w to h else screenDp().let { (sw, sh) -> (if (w > 0) w else sw) to (if (h > 0) h else sh) }
        parts += if (fullW > fullH) "land" else "port"
        return parts.joinToString("-")
    }

    private fun screenDp(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        ShadowDisplay.getDefaultDisplay().getRealMetrics(dm)
        return (dm.widthPixels / dm.density).toInt() to (dm.heightPixels / dm.density).toInt()
    }

    companion object {
        private const val NIGHT_MASK = 0x30 // Configuration.UI_MODE_NIGHT_MASK
        private const val NIGHT_YES = 0x20

        /** showBackground: the preview's backgroundColor (white by default); otherwise transparent. */
        fun applyBackground(activity: Activity, info: AndroidPreviewInfo) {
            val color = when {
                !info.showBackground -> Color.TRANSPARENT
                info.backgroundColor != 0L -> info.backgroundColor.toInt()
                else -> Color.WHITE
            }
            activity.window.decorView.setBackgroundColor(color)
        }

        /**
         * widthDp / heightDp: the preview gets exactly that size (content placed top-left, like a Box).
         * Uses only compose-ui's Layout: some Compose modules don't have compose-foundation.
         */
        @Composable
        fun Sized(info: AndroidPreviewInfo, content: @Composable () -> Unit) {
            if (info.widthDp <= 0 && info.heightDp <= 0) return content()
            Layout(content = content) { measurables, constraints ->
                val width = if (info.widthDp > 0) info.widthDp.dp.roundToPx() else null
                val height = if (info.heightDp > 0) info.heightDp.dp.roundToPx() else null
                val childConstraints = Constraints(
                    maxWidth = width ?: constraints.maxWidth,
                    maxHeight = height ?: constraints.maxHeight,
                )
                val placeables = measurables.map { it.measure(childConstraints) }
                layout(width ?: placeables.maxOfOrNull { it.width } ?: 0, height ?: placeables.maxOfOrNull { it.height } ?: 0) {
                    placeables.forEach { it.place(0, 0) }
                }
            }
        }
    }
}
