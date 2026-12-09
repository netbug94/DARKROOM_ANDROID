// Adapted from Roborazzi (https://github.com/takahirom/roborazzi), Apache License 2.0:
// RoborazziActivity and RegisterActivityToRobolectric.kt. See runtime/NOTICE.md in the Darkroom repo.
package com.netbug94.darkroom.android.runtime

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows

/**
 * The empty screen previews are drawn in: transparent, no title bar, full screen. It isn't in the app's
 * manifest, so [register] tells Robolectric about it before each test.
 */
class DarkroomActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        super.onCreate(savedInstanceState)
    }

    companion object {
        fun register() {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, DarkroomActivity::class.java))
        }
    }
}
