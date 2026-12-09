package com.netbug94.darkroom.android.runtime

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/**
 * The screen XML layouts (and Fragments) are shown in: an AppCompatActivity, like real apps use, so AppCompat and
 * Material views inflate exactly as in the app. Uses the app's own theme ([Themes.appTheme]).
 */
class DarkroomViewActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Themes.appTheme(this))
        super.onCreate(savedInstanceState)
    }
}

internal object Themes {
    /**
     * The app's theme: its `<application android:theme>`, or, when that's a splash-screen theme (androidx
     * core-splashscreen), the theme the app switches to after launch (`postSplashScreenTheme`). Library modules have
     * none: then the most likely base theme on the classpath (Material 3, Material Components, AppCompat, all
     * DayNight). Only a theme AppCompat accepts is used, since the screens are shown in an AppCompatActivity.
     */
    fun appTheme(context: Context): Int {
        val app = context.applicationInfo.theme.takeIf { it != 0 }
        val afterSplash = app?.let { resolve(context, it, attr(context, "androidx.core.splashscreen.R\$attr", "postSplashScreenTheme")) }
        val fallbacks = listOf(
            "com.google.android.material.R\$style" to "Theme_Material3_DayNight_NoActionBar",
            "com.google.android.material.R\$style" to "Theme_MaterialComponents_DayNight_NoActionBar",
            "androidx.appcompat.R\$style" to "Theme_AppCompat_DayNight_NoActionBar",
        ).mapNotNull { (cls, field) -> runCatching { Class.forName(cls).getField(field).getInt(null) }.getOrNull() }
        val appCompat = attr(context, "androidx.appcompat.R\$attr", "windowActionBar")
        return (listOfNotNull(afterSplash, app) + fallbacks)
            .firstOrNull { appCompat == 0 || resolve(context, it, appCompat) != null }
            ?: android.R.style.Theme_DeviceDefault_DayNight
    }

    /** An attribute's id from a library's R class, else by name in the app's merged resources; 0 if unknown. */
    private fun attr(context: Context, rClass: String, name: String): Int =
        runCatching { Class.forName(rClass).getField(name).getInt(null) }.getOrNull()
            ?: context.resources.getIdentifier(name, "attr", context.packageName)

    /** [attr]'s value in [theme] (a resource id, or the raw data), or null when the theme doesn't set it. */
    private fun resolve(context: Context, theme: Int, attr: Int): Int? {
        if (attr == 0) return null
        val value = android.util.TypedValue()
        val t = context.resources.newTheme().apply { applyStyle(theme, true) }
        return if (t.resolveAttribute(attr, value, true)) value.resourceId.takeIf { it != 0 } ?: value.data else null
    }
}
