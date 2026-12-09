// Adapted from Roborazzi (https://github.com/takahirom/roborazzi), Apache License 2.0:
// ViewScreenshot.kt (PixelCopy capture) and Roborazzi.kt (capturing all windows when a dialog is open).
// See runtime/NOTICE.md in the Darkroom repo.
package com.netbug94.darkroom.android.runtime

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager

/**
 * Takes the screenshot with PixelCopy (Robolectric's hardware rendering: shadows, elevation, blur).
 * - One window: just the preview's own bounds.
 * - Several windows (a dialog, bottom sheet or popup is open): the whole screen with every window on it.
 */
internal object Screenshot {

    /**
     * [target]: what to capture when only one window is open; by default the activity's content view
     * (a Compose preview's root, or an XML layout's root).
     */
    fun take(activity: Activity, target: View? = null): Bitmap {
        idleMainLooper() // dialogs are added to the window manager asynchronously
        val roots = windowRoots()
        if (roots.size > 1) return screen(activity, roots)
        val view = target ?: activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            ?: error("The screen drew nothing")
        check(view.width > 0 && view.height > 0) { "The screen has no size (${view.width}x${view.height})" }
        val location = IntArray(2).also(view::getLocationInWindow)
        val bounds = Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
        return pixelCopy(activity.window, bounds, view.width, view.height)
    }

    private fun screen(activity: Activity, roots: List<Root>): Bitmap {
        val decor = activity.window.decorView
        val out = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        for (root in roots) {
            if (root.params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) {
                canvas.drawColor(Color.argb((root.params.dimAmount * 255).toInt(), 0, 0, 0))
            }
            val view = root.view
            val image = windowOf(view)?.let { pixelCopy(it, null, view.width, view.height) } ?: draw(view)
            val position = position(root, decor)
            canvas.drawBitmap(image, position.x.toFloat(), position.y.toFloat(), null)
        }
        return out
    }

    /**
     * Where the window sits on screen. Robolectric leaves every window at the top-left, so when it hasn't placed
     * one, it's placed like Android's window manager does: by its gravity (alert dialogs: centered) and x/y offset.
     */
    private fun position(root: Root, decor: View): android.graphics.Point {
        val location = IntArray(2).also(root.view::getLocationOnScreen)
        if (location[0] != 0 || location[1] != 0) return android.graphics.Point(location[0], location[1])
        val placed = Rect()
        android.view.Gravity.apply(
            root.params.gravity.takeIf { it != 0 } ?: (android.view.Gravity.TOP or android.view.Gravity.START),
            root.view.width, root.view.height, Rect(0, 0, decor.width, decor.height),
            root.params.x, root.params.y, placed,
        )
        return android.graphics.Point(placed.left, placed.top)
    }

    private fun pixelCopy(window: Window, bounds: Rect?, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        var result: Int? = null
        PixelCopy.request(window, bounds, bitmap, { result = it }, Handler(Looper.getMainLooper()))
        repeat(20) { if (result == null) idleMainLooper() } // the result arrives as a UI task
        check(result == PixelCopy.SUCCESS) { "PixelCopy failed: $result" }
        return bitmap
    }

    /** Fallback for windows without a Window object (popups): software drawing. */
    private fun draw(view: View): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    private class Root(val view: View, val params: WindowManager.LayoutParams)

    /** Every window on screen, bottom to top (Android's own list in WindowManagerGlobal). */
    @Suppress("UNCHECKED_CAST")
    private fun windowRoots(): List<Root> {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        fun <T> field(name: String) = global.getDeclaredField(name).apply { isAccessible = true }.get(instance) as List<T>
        val views = field<View>("mViews")
        val params = field<WindowManager.LayoutParams>("mParams")
        return views.zip(params)
            .filter { (view, _) -> view.visibility == View.VISIBLE && view.width > 0 && view.height > 0 }
            .map { (view, p) -> Root(view, p) }
    }

    private fun windowOf(root: View): Window? = runCatching {
        root.javaClass.getDeclaredField("mWindow").apply { isAccessible = true }.get(root) as Window
    }.getOrNull()

    /** Runs the UI tasks due now, bounded: a screen that keeps posting work can't stall the capture. */
    private fun idleMainLooper() = ViewSettle.runDueTasks()
}
