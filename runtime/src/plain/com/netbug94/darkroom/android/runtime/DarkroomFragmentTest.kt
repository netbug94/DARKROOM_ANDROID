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

/** Screenshots every Fragment of a module that doesn't use Hilt. See [Fragments]. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = PIXEL_4A, application = Application::class)
class DarkroomFragmentTest(private val case: FragmentCase) {

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(Output.Recorder(case)).around(NightMode(case.night))

    @Test
    fun screenshot() {
        Fragments.screenshot(case, DarkroomViewActivity::class.java)
    }

    companion object {
        private val cases: List<FragmentCase> by lazy { Fragments.scan() }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<FragmentCase> = cases
    }
}
