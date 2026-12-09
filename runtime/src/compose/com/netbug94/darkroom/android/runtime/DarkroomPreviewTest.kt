package com.netbug94.darkroom.android.runtime

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshots every Compose @Preview of the module, one test per preview. Darkroom compiles this into the
 * target module's unit tests and runs only this class. Each test writes `<name>.png` (or `<name>.error.txt`
 * when the preview crashes) under `-Ddarkroom.outputDir`; the darkroom CLI compares them with the goldens.
 *
 * Runs on Robolectric with real (native) graphics, a Pixel 4a screen and a plain Application, so the app's
 * startup code (DI, WorkManager, ...) doesn't run.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = PIXEL_4A, application = Application::class)
class DarkroomPreviewTest(private val case: PreviewCase) {

    // Effects (LaunchedEffect, ...) run on a test dispatcher driven by Compose's clock, so they follow Settle.
    @OptIn(ExperimentalTestApi::class)
    private val compose = createAndroidComposeRule<DarkroomActivity>(effectContext = StandardTestDispatcher())

    @get:Rule
    val rules: TestRule = RuleChain
        .outerRule(Output.Recorder(case))
        .around(PreviewEnvironment(case.preview.previewInfo))
        .around(compose)

    @Test
    fun screenshot() {
        Offline.install()
        FixedRandom.install()
        ImageLoads.install(ApplicationProvider.getApplicationContext())
        AppServices.install(ApplicationProvider.getApplicationContext())
        val info = case.preview.previewInfo

        Settle.freeze(compose)
        compose.runOnUiThread { PreviewEnvironment.applyBackground(compose.activity, info) }
        compose.setContent {
            // Same as Android Studio's preview: apps often show sample data instead of real services here.
            CompositionLocalProvider(LocalInspectionMode provides true) {
                PreviewEnvironment.Sized(info) { case.invocable() }
            }
        }
        Settle.settle(compose)
        Output.writePng(case, Screenshot.take(compose.activity))
    }

    companion object {
        // Scanned once per Robolectric sandbox (each has its own copy of this class).
        private val cases: List<PreviewCase> by lazy { Previews.scan() }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<PreviewCase> = cases
    }
}
