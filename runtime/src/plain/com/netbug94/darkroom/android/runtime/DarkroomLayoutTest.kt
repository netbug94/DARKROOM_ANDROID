package com.netbug94.darkroom.android.runtime

import android.app.Application
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshots every XML layout of the module (`res/layout*`), one test per layout and theme mode, filled with its
 * `tools:` sample content (what Android Studio's layout preview shows). See [LayoutScreenshot].
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = PIXEL_4A, application = Application::class)
class DarkroomLayoutTest(private val case: LayoutCase) {

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(Output.Recorder(case)).around(NightMode(case.night))

    @Test
    fun screenshot() = LayoutScreenshot.take(case, DarkroomViewActivity::class.java)

    companion object {
        private val cases: List<LayoutCase> by lazy { Layouts.scan() }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<LayoutCase> = cases
    }
}
