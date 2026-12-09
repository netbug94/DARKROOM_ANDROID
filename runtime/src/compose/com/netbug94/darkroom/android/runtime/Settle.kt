package com.netbug94.darkroom.android.runtime

import androidx.compose.ui.test.junit4.ComposeTestRule

/**
 * Brings a Compose screen to the same state on every run before its screenshot.
 *
 * Compose's clock is paused while the screen is set up ([freeze]). Before the screenshot ([settle]) it moves
 * forward [TOTAL_MS] in steps of [STEP_MS]; before each step Darkroom waits (in real time, clock still paused) until
 * the app's background work is done (images, Lottie animations, data loading) and delivered. Background work then
 * always lands at the same point of Compose's clock, endless animations are captured at the same frame, and
 * waitForIdle() can't hang on them.
 */
internal object Settle {
    /** Long enough for enter/fade animations, and for images to fade in after they load. */
    private const val TOTAL_MS = 1_500L
    private const val STEP_MS = 100L

    /** Most real time spent waiting for background work, per screen; then the screenshot is taken anyway. */
    private const val BACKGROUND_WAIT_MS = 5_000L

    fun freeze(rule: ComposeTestRule) {
        rule.mainClock.autoAdvance = false
    }

    fun settle(rule: ComposeTestRule) {
        val deadline = System.currentTimeMillis() + BACKGROUND_WAIT_MS
        repeat((TOTAL_MS / STEP_MS).toInt()) {
            waitForBackground(rule, deadline)
            rule.mainClock.advanceTimeBy(STEP_MS)
            rule.waitForIdle()
        }
        waitForBackground(rule, deadline)
    }

    /** Checked twice, a moment apart, so work just handed to another thread counts. */
    private fun waitForBackground(rule: ComposeTestRule, deadline: Long) {
        rule.waitForIdle()
        while (System.currentTimeMillis() < deadline) {
            if (quiet()) {
                Thread.sleep(2)
                rule.waitForIdle() // delivers finished work to the UI thread
                if (quiet()) return
            } else {
                Thread.sleep(1)
                rule.waitForIdle()
            }
        }
    }

    private fun quiet() = !ImageLoads.busy && !Background.busy()

    fun unfreeze(rule: ComposeTestRule) {
        rule.mainClock.autoAdvance = true
    }
}
