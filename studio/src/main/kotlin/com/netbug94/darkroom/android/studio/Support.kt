package com.netbug94.darkroom.android.studio

import com.intellij.ide.util.PropertiesComponent
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import org.jetbrains.plugins.gradle.service.GradleInstallationManager
import java.io.File

/** The JDK Android Studio runs this project's Gradle with (Settings ▸ Build Tools ▸ Gradle ▸ Gradle JDK). */
internal object GradleJdk {
    /**
     * Callable from any background thread: Studio's lookup needs a progress indicator on the thread (without one it
     * logs an IDE error and fails), so one is provided when the caller has none, e.g. a plain pooled thread.
     */
    fun of(project: Project, dir: File): File? =
        runCatching {
            val lookup = { GradleInstallationManager.getInstance().getGradleJvmPath(project, dir.path) }
            if (ProgressManager.getInstance().hasProgressIndicator()) lookup()
            else ProgressManager.getInstance().runProcess<String?>(lookup, EmptyProgressIndicator())
        }.getOrNull()
            ?.let(::File)?.takeIf { it.isDirectory }
            // Studio's own runtime is a full JDK: a safe fallback.
            ?: File(System.getProperty("java.home")).takeIf { File(it, "bin/java").exists() }
}

/** The project's root folder, when it's a Gradle project Darkroom can run (it has a gradlew). */
internal fun projectDir(project: com.intellij.openapi.project.Project): File? =
    project.basePath?.let(::File)?.takeIf { File(it, "gradlew").exists() || File(it, "gradlew.bat").exists() }

/** Gradle's log of a failed run, opened in the editor. */
internal object Logs {
    fun open(project: Project, log: File) {
        com.intellij.openapi.vfs.LocalFileSystem.getInstance().refreshAndFindFileByIoFile(log)
            ?.let { com.intellij.openapi.fileEditor.OpenFileDescriptor(project, it).navigate(true) }
    }
}

/** The last report's page, per project. Shown in the default browser (Android Studio has no built-in one). */
internal object Reports {
    private const val KEY = "darkroom.lastReport"

    fun remember(project: Project, page: File) = PropertiesComponent.getInstance(project).setValue(KEY, page.path)

    fun open(page: File) = com.intellij.ide.BrowserUtil.browse(page.toPath())

    fun lastPage(project: Project): File? =
        PropertiesComponent.getInstance(project).getValue(KEY)?.let(::File)?.takeIf { it.isFile }
}

internal object Notices {
    private fun group() = NotificationGroupManager.getInstance().getNotificationGroup("Darkroom")

    fun info(project: Project, text: String, actions: List<com.intellij.openapi.actionSystem.AnAction> = emptyList()) =
        notify(project, text, NotificationType.INFORMATION, actions)

    fun warning(project: Project, text: String, actions: List<com.intellij.openapi.actionSystem.AnAction> = emptyList()) =
        notify(project, text, NotificationType.WARNING, actions)

    private fun notify(project: Project, text: String, type: NotificationType, actions: List<com.intellij.openapi.actionSystem.AnAction>) {
        val n = group().createNotification("Darkroom", text, type)
        actions.forEach { n.addAction(it) }
        n.notify(project)
    }

    fun error(project: Project, title: String, details: String?, actions: List<com.intellij.openapi.actionSystem.AnAction>) {
        val n = group().createNotification(title, details.orEmpty().replace("\n", "<br>"), NotificationType.ERROR)
        actions.forEach { n.addAction(it) }
        n.notify(project)
    }
}
