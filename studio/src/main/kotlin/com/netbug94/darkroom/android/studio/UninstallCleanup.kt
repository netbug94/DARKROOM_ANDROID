package com.netbug94.darkroom.android.studio

import com.intellij.ide.plugins.DynamicPluginListener
import com.intellij.ide.plugins.IdeaPluginDescriptor
import com.intellij.ide.plugins.PluginStateListener
import com.intellij.ide.plugins.PluginStateManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.util.SystemInfo
import com.netbug94.darkroom.android.core.DarkroomHome
import java.io.File

/*
 * Uninstalling Darkroom deletes its folder (~/.darkroom: screenshots, saved goldens, golden copies with their build
 * outputs; easily gigabytes), so nothing is left behind. Disabling or updating Darkroom keeps it.
 *
 * Android Studio uninstalls a plugin one of two ways, and each is caught here:
 *  - Right away, unloading it: Studio says only "unloading", the same as for disabling. [UninstallCleanup] tells them
 *    apart by the plugin's own folder, which only an uninstall deletes.
 *  - At the next restart, when it can't unload it: the plugin keeps running until then, and Studio says "uninstalled"
 *    to [UninstallWatch], which deletes the folder at once.
 * The deleting is done by a small shell started outside Studio, so it finishes even if Studio unloads Darkroom or
 * restarts meanwhile. Windows is skipped (not tried there yet).
 */

private const val PLUGIN_ID = "com.netbug94.darkroom.android"

private fun isDarkroom(plugin: IdeaPluginDescriptor) = plugin.pluginId.idString == PLUGIN_ID

/** Runs [script] in a shell outside Studio with $1 = [pluginDir] and $2 = ~/.darkroom. Only ever Darkroom's own folder. */
private fun deleteDarkroomHome(script: String, pluginDir: File) {
    val home = DarkroomHome.root
    if (SystemInfo.isWindows || home.name != ".darkroom" || home.parentFile != File(System.getProperty("user.home")) || !home.isDirectory) return
    runCatching {
        ProcessBuilder("/bin/sh", "-c", script, "darkroom-cleanup", pluginDir.path, home.path)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    }
}

/** Deletes $2 once $1 is gone; gives up after two minutes (then it was a disable: the plugin's folder stays). */
private const val WAIT_THEN_DELETE = "i=0; while [ \$i -lt 120 ]; do [ -e \"\$1\" ] || { rm -rf \"\$2\"; exit 0; }; sleep 1; i=\$((i+1)); done"
private const val DELETE_NOW = "rm -rf \"\$2\""

/** Studio unloads Darkroom: on an uninstall, or when it's disabled. Updates say so and are skipped. */
class UninstallCleanup : DynamicPluginListener {
    override fun beforePluginUnload(pluginDescriptor: IdeaPluginDescriptor, isUpdate: Boolean) {
        if (isUpdate || !isDarkroom(pluginDescriptor)) return
        deleteDarkroomHome(WAIT_THEN_DELETE, pluginDescriptor.pluginPath?.toFile() ?: return)
    }
}

/** Hears Studio's "uninstalled" while Darkroom is running; stops listening when Darkroom is unloaded. */
@Service(Service.Level.APP)
class UninstallWatch : Disposable {
    private val listener = object : PluginStateListener {
        override fun install(descriptor: IdeaPluginDescriptor) {}

        override fun uninstall(descriptor: IdeaPluginDescriptor) {
            if (isDarkroom(descriptor)) deleteDarkroomHome(DELETE_NOW, descriptor.pluginPath?.toFile() ?: return)
        }
    }

    init {
        PluginStateManager.addStateListener(listener)
    }

    override fun dispose() = PluginStateManager.removeStateListener(listener)
}

/** Starts [UninstallWatch] once a project is open (also right after Darkroom is installed). */
class UninstallWatchStarter : ProjectActivity {
    override suspend fun execute(project: Project) {
        service<UninstallWatch>()
    }
}
