package com.netbug94.darkroom.android.studio

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** The project's Darkroom compare: whether one is running, and how the last one ended. The panel shows it. */
@Service(Service.Level.PROJECT)
class DarkroomRuns(private val project: Project) {

    sealed interface State {
        data object Idle : State

        /** [phase] e.g. "Screenshots of develop (3f2a1c9)"; [task] the Gradle task being run. */
        data class Running(val phase: String, val task: String = "") : State

        /** [summary] e.g. "8 of 9 screens differ from main"; [page] the report, [log] Gradle's log when it failed. */
        data class Finished(val summary: String, val kind: Kind, val page: File? = null, val log: File? = null) : State
    }

    enum class Kind { MATCH, DIFFER, FAILED, CANCELLED }

    @Volatile
    var state: State = State.Idle
        private set

    @Volatile
    internal var indicator: ProgressIndicator? = null

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    val running: Boolean get() = state is State.Running

    /** Calls [listener] on the UI thread after every change, until [parent] is disposed. */
    fun onChange(parent: Disposable, listener: () -> Unit) {
        listeners += listener
        Disposer.register(parent) { listeners -= listener }
    }

    internal fun update(next: State) {
        state = next
        ApplicationManager.getApplication().invokeLater({ listeners.forEach { it() } }, project.disposed)
    }

    fun start(dir: File, golden: String, variant: String?) {
        if (running) return
        update(State.Running("Starting"))
        CompareTask(project, dir, golden, variant).queue()
    }

    fun cancel() {
        indicator?.cancel()
    }

    companion object {
        fun of(project: Project): DarkroomRuns = project.service()
    }
}
