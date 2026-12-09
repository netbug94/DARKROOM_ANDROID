package com.netbug94.darkroom.android.studio

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.wm.ToolWindowManager

/** Tools ▸ Darkroom: Compare Screens… — opens the Darkroom panel (the side tool window), where the compare is set up. */
class ShowPanelAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        ToolWindowManager.getInstance(project).getToolWindow(DarkroomToolWindowFactory.ID)?.activate(null)
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.let(::projectDir) != null
    }

    override fun getActionUpdateThread() = ActionUpdateThread.BGT
}

/** Tools ▸ Darkroom: Open Last Report. */
class OpenReportAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val page = Reports.lastPage(project)
        if (page != null) Reports.open(page) else Notices.info(project, "No Darkroom report yet: run a compare first.")
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.let { Reports.lastPage(it) } != null
    }

    override fun getActionUpdateThread() = ActionUpdateThread.BGT
}
