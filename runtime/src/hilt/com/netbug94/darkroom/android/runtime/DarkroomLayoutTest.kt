package com.netbug94.darkroom.android.runtime

import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshots every XML layout of a Hilt module, like the plain version, but in the Hilt host activity: a layout
 * can embed @AndroidEntryPoint Fragments (`<fragment>`, FragmentContainerView), which need it. See [LayoutScreenshot].
 */
@HiltAndroidTest
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = PIXEL_4A, application = HiltTestApplication::class)
class DarkroomLayoutTest(private val case: LayoutCase) {

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(Output.Recorder(case)).around(NightMode(case.night)).around(HiltAndroidRule(this))

    @Test
    fun screenshot() = LayoutScreenshot.take(case, DarkroomHiltActivity::class.java)

    companion object {
        private val cases: List<LayoutCase> by lazy { Layouts.scan() }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<LayoutCase> = cases
    }
}
