package com.netbug94.darkroom.android.inject

import java.io.File

/**
 * The files Darkroom injects into a target project's Gradle build, bundled in this module's resources:
 * - `darkroom/init.gradle`: the init script (generated screenshot tests, the darkroomCapture task).
 * - `darkroom/runtime/...`: Darkroom's runtime sources (from `runtime/src`), compiled into the target's unit
 *   tests, so they build against the app's own Compose and Kotlin versions.
 */
object InitScript {
    private const val SCRIPT = "/darkroom/init.gradle"

    /** Gradle property telling the init script where the runtime sources are. */
    const val RUNTIME_DIR_PROPERTY = "darkroom.runtimeDir"

    val text: String by lazy { resource(SCRIPT) }

    /** Paths of the runtime sources, e.g. `com/netbug94/darkroom/android/runtime/Settle.kt`. */
    val runtimeSources: List<String> by lazy { resource("/darkroom/runtime.index").lines().filter { it.isNotBlank() } }

    /**
     * Changes whenever the script or the runtime changes, which can change screenshots: goldens taken by another
     * Darkroom version are taken again rather than compared.
     */
    val fingerprint: String by lazy {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update(text.toByteArray())
        for (path in runtimeSources) digest.update(resource("/darkroom/runtime/$path").toByteArray())
        digest.digest().take(5).joinToString("") { "%02x".format(it) }
    }

    /** Writes the script to [dir] (overwriting an older copy) so Gradle can load it with --init-script. */
    fun writeTo(dir: File): File {
        dir.mkdirs()
        return File(dir, "darkroom.init.gradle").apply { writeText(text) }
    }

    /** Writes the runtime sources under [dir] (replacing older ones) and returns that source root. */
    fun writeRuntimeTo(dir: File): File {
        dir.deleteRecursively()
        for (path in runtimeSources) {
            File(dir, path).apply { parentFile.mkdirs() }.writeText(resource("/darkroom/runtime/$path"))
        }
        return dir
    }

    private fun resource(path: String): String =
        InitScript::class.java.getResourceAsStream(path)?.bufferedReader()?.use { it.readText() }
            ?: error("Missing $path in the Darkroom jar")
}
