package com.netbug94.darkroom.android.runtime

import android.content.Context

/**
 * Starts the services an app normally starts at launch (in its Application, or through Google's build plugins)
 * that screens use directly, so they don't crash in a screenshot run. Only those the app actually uses, found by
 * reflection, so apps without them need nothing.
 *
 * - Firebase: a default FirebaseApp with dummy options (the network is off, nothing is sent anywhere).
 * - ML Kit (barcode, text recognition): its context, which ML Kit's own startup provider sets up in a real app.
 * - Permissions: every permission the app's manifest asks for is granted, like a user who tapped "Allow", so
 *   screens show their normal state (a camera screen would otherwise close itself, asking for the camera).
 *
 * Crash reporters (Crashlytics and others) replace the process's crash handler, and theirs ends the process on
 * an error thrown in the background. The test's own handler is put back, so such an error fails only that
 * screen ("couldn't render") instead of ending the whole run.
 */
internal object AppServices {
    private val testCrashHandler: Thread.UncaughtExceptionHandler? = Thread.getDefaultUncaughtExceptionHandler()

    fun install(context: Context) {
        firebase(context)
        mlKit(context)
        grantPermissions(context)
        Thread.setDefaultUncaughtExceptionHandler(testCrashHandler)
    }

    private fun grantPermissions(context: Context) {
        runCatching {
            val requested = context.packageManager
                .getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty()
            if (requested.isNotEmpty()) {
                org.robolectric.Shadows.shadowOf(context.applicationContext as android.app.Application).grantPermissions(*requested)
            }
        }
    }

    private fun mlKit(context: Context) {
        runCatching {
            Class.forName("com.google.mlkit.common.sdkinternal.MlKitContext")
                .getMethod("initializeIfNeeded", Context::class.java)
                .invoke(null, context)
        }
    }

    private fun firebase(context: Context) {
        runCatching {
            val app = Class.forName("com.google.firebase.FirebaseApp")
            val apps = app.getMethod("getApps", Context::class.java).invoke(null, context) as List<*>
            if (apps.isNotEmpty()) return
            val builderClass = Class.forName("com.google.firebase.FirebaseOptions\$Builder")
            val builder = builderClass.getDeclaredConstructor().newInstance()
            builderClass.getMethod("setApplicationId", String::class.java).invoke(builder, "1:000000000000:android:0000000000000000")
            builderClass.getMethod("setApiKey", String::class.java).invoke(builder, "darkroom")
            builderClass.getMethod("setProjectId", String::class.java).invoke(builder, "darkroom")
            val options = builderClass.getMethod("build").invoke(builder)
            app.getMethod("initializeApp", Context::class.java, Class.forName("com.google.firebase.FirebaseOptions"))
                .invoke(null, context, options)
        }
    }
}
