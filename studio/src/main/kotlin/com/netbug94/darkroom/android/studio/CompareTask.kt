package com.netbug94.darkroom.android.studio

import com.intellij.notification.NotificationAction
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.netbug94.darkroom.android.core.Comparison
import com.netbug94.darkroom.android.core.ScreenResult.Status
import com.netbug94.darkroom.android.engine.Engine
import com.netbug94.darkroom.android.studio.DarkroomRuns.Kind
import com.netbug94.darkroom.android.studio.DarkroomRuns.State
import java.io.File

/**
 * Runs a compare in the background (progress in the status bar and in the Darkroom panel, cancellable), then opens
 * the page and says how it went in a notification, for when the panel is closed.
 */
class CompareTask(
    project: Project,
    private val dir: File,
    private val golden: String,
    private val variant: String?,
) : Task.Backgroundable(project, "Darkroom: comparing screens with $golden", true) {

    private val runs = DarkroomRuns.of(project)
    private var outcome: Engine.Outcome? = null

    override fun run(indicator: ProgressIndicator) {
        runs.indicator = indicator
        indicator.isIndeterminate = true
        var phase = "Starting"
        val engine = Engine(dir, javaHome = GradleJdk.of(project, dir), variant = variant)
        outcome = engine.compare(golden, object : Engine.Listener {
            override fun phase(text: String) {
                phase = text
                indicator.text = "Darkroom: $text"
                indicator.text2 = ""
                runs.update(State.Running(text))
            }

            override fun task(text: String) {
                indicator.text2 = text
                runs.update(State.Running(phase, text))
            }

            override fun note(text: String) = Notices.info(project, text)

            override val cancelled: Boolean get() = indicator.isCanceled
        })
    }

    override fun onSuccess() {
        when (val result = outcome) {
            is Engine.Outcome.Compared -> {
                Reports.remember(project, result.page)
                Reports.open(result.page)
                val (summary, kind) = summarize(result.comparison, result.golden.name)
                runs.update(State.Finished(summary, kind, page = result.page))
                val again = listOf(NotificationAction.createSimple("Open report") { Reports.open(result.page) })
                if (kind == Kind.MATCH) Notices.info(project, summary, again) else Notices.warning(project, summary, again)
            }
            is Engine.Outcome.Failed -> {
                runs.update(State.Finished(result.message, Kind.FAILED, log = result.log))
                val actions = listOfNotNull(result.log?.let { log -> NotificationAction.createSimpleExpiring("Open log") { Logs.open(project, log) } })
                Notices.error(project, result.message, result.details?.lines()?.take(12)?.joinToString("\n"), actions)
            }
            Engine.Outcome.Cancelled, null -> runs.update(State.Finished("Cancelled", Kind.CANCELLED))
        }
    }

    override fun onCancel() = runs.update(State.Finished("Cancelled", Kind.CANCELLED))

    override fun onThrowable(error: Throwable) {
        runs.update(State.Finished("Darkroom failed: ${error.message ?: error.javaClass.simpleName}", Kind.FAILED))
        super.onThrowable(error)
    }

    override fun onFinished() {
        runs.indicator = null
    }

    private fun summarize(c: Comparison, golden: String): Pair<String, Kind> {
        val failed = c.with(Status.FAILED).size
        val compared = c.screens.size - failed
        val notRendered = if (failed > 0) ". $failed couldn't render on either branch" else ""
        if (c.differences.isEmpty()) return "✔ All $compared screens match $golden$notRendered" to Kind.MATCH
        val parts = listOf(Status.CHANGED to "changed", Status.BROKE to "crash now", Status.NEW to "new", Status.REMOVED to "removed")
            .mapNotNull { (status, label) -> c.with(status).size.takeIf { it > 0 }?.let { "$it $label" } }
        return "${c.differences.size} of $compared screens differ from $golden: ${parts.joinToString()}$notRendered" to Kind.DIFFER
    }
}
