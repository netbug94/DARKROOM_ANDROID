package com.netbug94.darkroom.android.runtime

import android.os.Looper
import android.os.SystemClock
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowPausedLooper
import java.time.Duration

/**
 * Brings a View-based screen (XML layout, Fragment) to the same state on every run before its screenshot, the
 * View counterpart of Compose's Settle. The UI clock (Robolectric's, not the real one) moves forward [TOTAL_MS]
 * in steps of [STEP_MS]; at each step the UI thread runs its due work, and Darkroom waits until the app's
 * background work (data loading, image and animation loaders, network errors) is done and delivered. Background
 * work then always lands at the same point of the UI clock, so animations and loading states end up identical.
 *
 * Some screens never stop. Limits keep them from stalling the run:
 * - at most [MAX_TASKS] UI tasks per screen, every run the same, so the screenshot is still repeatable;
 * - at most [BACKGROUND_WAIT_MS] of real time waiting for background work, per screen;
 * - at most [MAX_SECONDS] of real time in all: a screen whose UI work is that slow is reported as "couldn't render".
 */
internal object ViewSettle {
    private const val TOTAL_MS = 1_500L
    private const val STEP_MS = 50L
    private const val MAX_TASKS = 1_000
    private const val MAX_SECONDS = 20L
    private const val BACKGROUND_WAIT_MS = 5_000L

    fun settle() {
        val limits = Limits()
        waitForBackground(limits)
        repeat((TOTAL_MS / STEP_MS).toInt()) {
            runFor(STEP_MS, limits)
            waitForBackground(limits)
        }
    }

    /** Runs the UI tasks that are due now, at most [max] (same count every run). */
    fun runDueTasks(max: Int = 200) = runFor(0, Limits(max))

    private class Limits(tasks: Int = MAX_TASKS) {
        var tasksLeft = tasks
        val deadline = System.currentTimeMillis() + MAX_SECONDS * 1_000
        val backgroundDeadline = System.currentTimeMillis() + BACKGROUND_WAIT_MS
    }

    /**
     * Waits until no background work is running, no image is loading and the UI thread has nothing due (what the
     * background posted to it has run). Checked twice, a moment apart, so work just handed to another thread counts.
     */
    private fun waitForBackground(limits: Limits) {
        while (System.currentTimeMillis() < limits.backgroundDeadline) {
            runFor(0, limits)
            if (quiet(limits)) {
                Thread.sleep(2)
                if (quiet(limits)) return
            } else {
                Thread.sleep(1)
            }
        }
    }

    private fun quiet(limits: Limits): Boolean =
        !ImageLoads.busy && !Background.busy() && !(limits.tasksLeft > 0 && uiTaskDue())

    private fun uiTaskDue(): Boolean {
        val next = (shadowOf(Looper.getMainLooper()) as ShadowPausedLooper).nextScheduledTaskTime
        return next != Duration.ZERO && next.toMillis() <= SystemClock.uptimeMillis()
    }

    /** Runs the UI thread's tasks due within [millis] from now (within [limits]), then moves the clock there. */
    private fun runFor(millis: Long, limits: Limits) {
        val looper = shadowOf(Looper.getMainLooper()) as ShadowPausedLooper
        val end = SystemClock.uptimeMillis() + millis
        while (limits.tasksLeft > 0) {
            val next = looper.nextScheduledTaskTime
            if (next == Duration.ZERO || next.toMillis() > end) break
            check(System.currentTimeMillis() < limits.deadline) {
                "The screen kept the UI thread busy for over $MAX_SECONDS s (endless UI work), so it was skipped."
            }
            looper.runOneTask()
            limits.tasksLeft--
        }
        val remaining = end - SystemClock.uptimeMillis()
        if (remaining > 0) org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(remaining))
    }
}
