package com.netbug94.darkroom.android.runtime

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import dagger.hilt.android.AndroidEntryPoint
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
 * Screenshots every Fragment of a Hilt module. Uses the app's real dependency graph (its @InstallIn modules) with
 * Hilt's test application, so @AndroidEntryPoint Fragments and their ViewModels get injected. See [Fragments].
 */
@HiltAndroidTest
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = PIXEL_4A, application = HiltTestApplication::class)
class DarkroomFragmentTest(private val case: FragmentCase) {

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(Output.Recorder(case)).around(NightMode(case.night)).around(HiltAndroidRule(this))

    @Test
    fun screenshot() {
        Fragments.screenshot(case, DarkroomHiltActivity::class.java)
    }

    companion object {
        private val cases: List<FragmentCase> by lazy { Fragments.scan() }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<FragmentCase> = cases
    }
}

/** Host for Hilt Fragments (they must be attached to an @AndroidEntryPoint activity), with the app's theme. */
@AndroidEntryPoint
class DarkroomHiltActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Themes.appTheme(this))
        super.onCreate(savedInstanceState)
    }
}
