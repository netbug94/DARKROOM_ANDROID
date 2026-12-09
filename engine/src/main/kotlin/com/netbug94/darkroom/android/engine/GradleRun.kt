package com.netbug94.darkroom.android.engine

import java.io.File

/**
 * Runs the target project's own Gradle wrapper. Gradle's output is noisy, so it all goes to [log]; [progress]
 * gets the task being run, for a status line or progress bar.
 *
 * [javaHome]: the JDK Gradle runs on (Android Studio passes the project's Gradle JDK); null keeps the
 * environment's JAVA_HOME / PATH, as in a terminal.
 */
class GradleRun(
    private val projectDir: File,
    private val log: File,
    private val javaHome: File?,
    private val progress: (task: String) -> Unit,
    private val cancelled: () -> Boolean,
) {
    /** Returns Gradle's exit code, or null when the run was cancelled. */
    fun run(args: List<String>): Int? {
        log.parentFile.mkdirs()
        val wrapper = File(projectDir, if (isWindows) "gradlew.bat" else "gradlew").absolutePath
        val builder = ProcessBuilder(listOf(wrapper) + args + "--console=plain")
            .directory(projectDir)
            .redirectErrorStream(true)
        javaHome?.let { builder.environment()["JAVA_HOME"] = it.path }
        val process = builder.start()

        // Cancelling stops the Gradle client; Gradle then stops the build.
        val watcher = Thread {
            while (process.isAlive) {
                if (cancelled()) {
                    process.descendants().forEach { it.destroy() }
                    process.destroy()
                    return@Thread
                }
                Thread.sleep(300)
            }
        }.apply { isDaemon = true; start() }

        progress("starting Gradle")
        log.bufferedWriter().use { out ->
            process.inputStream.bufferedReader().forEachLine { line ->
                out.appendLine(line)
                if (line.startsWith("> Task ")) progress(line.removePrefix("> Task ").substringBefore(' '))
            }
        }
        val code = process.waitFor()
        watcher.join(1_000)
        return if (cancelled()) null else code
    }

    /** The "What went wrong" part of the log, for when Gradle itself fails. */
    fun whatWentWrong(): String {
        val lines = log.readLines()
        val from = lines.indexOfFirst { it.startsWith("* What went wrong") }
        if (from < 0) return lines.takeLast(20).joinToString("\n")
        val to = lines.drop(from + 1).indexOfFirst { it.startsWith("* Try") }.let { if (it < 0) lines.size else from + 1 + it }
        return lines.subList(from + 1, to).joinToString("\n").trim()
    }

    private companion object {
        val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows")
    }
}
