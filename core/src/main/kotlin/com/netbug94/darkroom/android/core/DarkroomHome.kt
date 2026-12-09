package com.netbug94.darkroom.android.core

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Darkroom's own folder (~/.darkroom): everything it writes lives here, never in the project. Per project: golden
 * screenshots (the last 5 golden commits), a copy of the golden's files with its build outputs (the biggest part),
 * this branch's screenshots and the last report. Deleting any of it is safe: the next compare makes it again.
 */
object DarkroomHome {
    val root: File get() = File(System.getProperty("user.home"), ".darkroom")

    /** [root] as people write it: `~/.darkroom` (the full path on Windows, where `~` isn't a thing). */
    val displayPath: String
        get() {
            val home = System.getProperty("user.home")
            val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
            return if (!windows && root.path.startsWith(home)) "~" + root.path.removePrefix(home) else root.path
        }

    /** Bytes in [dir] and below (0 when it doesn't exist). Links aren't followed. */
    fun sizeOf(dir: File): Long {
        if (!dir.exists()) return 0
        return Files.walk(dir.toPath()).use { paths ->
            paths.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
                .mapToLong { runCatching { Files.size(it) }.getOrDefault(0L) }
                .sum()
        }
    }

    /** Deletes everything Darkroom keeps for [projectDir]; returns the bytes freed. */
    fun clearProject(projectDir: File): Long = clear(project(projectDir))

    /** Deletes all of [root], every project's files; returns the bytes freed. */
    fun clearAll(): Long = clear(root)

    private fun clear(dir: File): Long {
        val size = sizeOf(dir)
        dir.deleteRecursively()
        return size - sizeOf(dir)
    }

    /** "3.9 GB", "120 MB", "0 bytes". */
    fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(java.util.Locale.ROOT, "%.1f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%d MB".format(bytes shr 20)
        bytes >= 1L shl 10 -> "%d KB".format(bytes shr 10)
        else -> "$bytes bytes"
    }

    /** ~/.darkroom/projects/<project folder name> */
    fun project(projectDir: File): File = File(root, "projects/${projectDir.absoluteFile.normalize().name}")

    /** Golden screenshots, one folder per golden commit (and Darkroom version), reused while the commit doesn't change. */
    fun goldens(projectDir: File): File = File(project(projectDir), "goldens")

    /** The golden commit checked out in a shared clone of the project, built there so the project itself is never touched. */
    fun goldenSource(projectDir: File): File = File(project(projectDir), "golden-source")

    /** Screenshots of this branch from the last run (one subfolder per module). */
    fun run(projectDir: File): File = File(project(projectDir), "run")

    /** The last comparison's page: index.html and its images. */
    fun report(projectDir: File): File = File(project(projectDir), "report")
}
