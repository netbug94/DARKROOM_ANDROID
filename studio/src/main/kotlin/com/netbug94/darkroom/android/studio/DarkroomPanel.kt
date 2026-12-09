package com.netbug94.darkroom.android.studio

import com.intellij.icons.AllIcons
import com.intellij.ide.actions.RevealFileAction
import com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI
import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.wm.ex.ToolWindowManagerListener
import com.intellij.ui.AnimatedIcon
import com.intellij.ui.JBColor
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBTextField
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.popup.list.GroupedItemsListRenderer
import com.intellij.openapi.ui.popup.ListItemDescriptorAdapter
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.MAX_LINE_LENGTH_WORD_WRAP
import com.intellij.ui.dsl.builder.TopGap
import com.intellij.ui.dsl.builder.actionButton
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.Alarm
import com.intellij.util.ui.JBFont
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.NamedColorUtil
import com.intellij.util.ui.UIUtil
import com.netbug94.darkroom.android.core.DarkroomHome
import com.netbug94.darkroom.android.engine.Engine
import com.netbug94.darkroom.android.engine.GoldenSource.Choice
import com.netbug94.darkroom.android.studio.DarkroomRuns.Kind
import com.netbug94.darkroom.android.studio.DarkroomRuns.State
import java.awt.Dimension
import java.io.File
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.ScrollPaneConstants
import javax.swing.Scrollable
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

/** The Darkroom tool window, on the right side next to Gradle and Device Manager. */
class DarkroomToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val dir = projectDir(project) ?: return
        val panel = DarkroomPanel(project, dir, toolWindow.disposable)
        toolWindow.contentManager.addContent(ContentFactory.getInstance().createContent(panel.component, null, false))
        toolWindow.setTitleActions(listOf(PopOutAction(toolWindow)))
        project.messageBus.connect(toolWindow.disposable).subscribe(
            ToolWindowManagerListener.TOPIC,
            object : ToolWindowManagerListener {
                override fun toolWindowShown(shown: ToolWindow) {
                    if (shown.id == ID) {
                        panel.refreshBranches()
                        panel.measureStorage()
                    }
                }
            },
        )
    }

    override fun shouldBeAvailable(project: Project) = projectDir(project) != null

    companion object {
        const val ID = "Darkroom"
    }
}

/** The title bar's pop-out button: one click floats the panel in its own window, another docks it back. */
private class PopOutAction(private val toolWindow: ToolWindow) : DumbAwareAction(
    "Open in Floating Window", null, AllIcons.Actions.MoveToWindow,
) {
    // Shown only while docked: a floating or windowed panel already gets Studio's own Dock button.
    private val docked get() = toolWindow.type == ToolWindowType.DOCKED || toolWindow.type == ToolWindowType.SLIDING

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = docked
    }

    override fun actionPerformed(e: AnActionEvent) {
        toolWindow.setType(ToolWindowType.FLOATING, null)
    }

    override fun getActionUpdateThread() = ActionUpdateThread.EDT
}

/**
 * Three steps, top to bottom: 1. the golden (the reference: a branch, tag or commit the user picks), 2. what's
 * compared against it (the checked-out branch, shown, not picked), 3. the build variant (read from Gradle).
 * Then Compare, its progress, and the last result with its report.
 */
internal class DarkroomPanel(private val project: Project, private val dir: File, parent: Disposable) {

    private val settings = PropertiesComponent.getInstance(project)
    private val runs = DarkroomRuns.of(project)
    private var branches: List<Choice> = emptyList()
    private var filling = false
    /** Whether the user has typed in the golden field: only then does the list narrow to what matches. */
    private var typed = false

    // 1. Golden
    private val goldenField = JBTextField(settings.getValue(LAST_GOLDEN).orEmpty()).apply {
        emptyText.text = "Type or pick a branch, tag or commit"
    }
    private val branchModel = DefaultListModel<Choice>()
    private val branchList = JBList(branchModel).apply {
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        emptyText.text = "Reading branches…"
        cellRenderer = GroupedItemsListRenderer(object : ListItemDescriptorAdapter<Choice>() {
            override fun getTextFor(value: Choice) = value.name
            override fun hasSeparatorAboveOf(value: Choice) = startsGroup(value)
            override fun getCaptionAboveOf(value: Choice) = if (startsGroup(value)) value.kind.title else null
        })
        addListSelectionListener { if (!it.valueIsAdjusting) selectedValue?.let { choice -> fillGolden(choice.name) } }
    }

    /** True for the first local branch, remote branch or tag shown: the list puts its group's header above it. */
    private fun startsGroup(choice: Choice): Boolean {
        val index = branchModel.indexOf(choice)
        return index == 0 || (index > 0 && branchModel[index - 1].kind != choice.kind)
    }

    /** Under the list, only when it matters: the golden's screenshots are already saved, or the name doesn't exist. */
    private val goldenHint = JBLabel().apply {
        setAllowAutoWrapping(true)
        isVisible = false
    }
    private val goldenCheck = Alarm(Alarm.ThreadToUse.POOLED_THREAD, parent)

    // 2. Compared
    private val currentLabel = JBLabel("…").apply { font = JBFont.label().asBold() }

    // 3. Variant
    private data class Variant(val name: String?) {
        override fun toString() = name ?: "Default (each module's debug build)"
    }
    private val variantBox = ComboBox<Variant>()
    private val variantNote = note("")
    private var readingVariants = false

    // Compare, progress, result
    private val compareButton = JButton("Compare screens").apply {
        putClientProperty(DarculaButtonUI.DEFAULT_STYLE_KEY, true)
        addActionListener { compareOrCancel() }
    }
    private val status = JBLabel().apply { setAllowAutoWrapping(true) }
    private val openReport = ActionLink("Open report") { Reports.lastPage(project)?.let(Reports::open) }
    private val openLog = ActionLink("Open log") { (runs.state as? State.Finished)?.log?.let { Logs.open(project, it) } }

    // Storage: what Darkroom keeps in ~/.darkroom, where, and a way to clear it.
    private var projectBytes = 0L
    private var allBytes = 0L
    private val storageLabel = JBLabel("Measuring…")
    private val revealLink = ActionLink(RevealFileAction.getActionName()) {
        DarkroomHome.root.mkdirs()
        RevealFileAction.openDirectory(DarkroomHome.root)
    }
    private val clearButton = JButton("Clear…").apply { addActionListener { clearStorage() } }

    val component: JComponent = ScrollPaneFactory.createScrollPane(
        FitsWidth(panel {
            row {
                text(
                    "Darkroom screenshots every screen of your app twice, once on the <b>golden</b> branch and once on " +
                        "<b>your</b> branch, then shows what changed between them.",
                    MAX_LINE_LENGTH_WORD_WRAP,
                )
            }
            group("1. Golden: the reference to compare against") {
                row { cell(goldenField).align(AlignX.FILL) }
                row {
                    cell(ScrollPaneFactory.createScrollPane(branchList).apply { preferredSize = Dimension(JBUI.scale(200), JBUI.scale(190)) })
                        .align(AlignX.FILL)
                }
                row { cell(goldenHint).align(AlignX.FILL) }
                row { comment("The branch, tag or commit your screens are compared against, usually your main branch (e.g. develop).", MAX_LINE_LENGTH_WORD_WRAP) }
            }
            group("2. Compared: your branch") {
                row {
                    cell(currentLabel).resizableColumn()
                    actionButton(refresh("Read the branches again") { refreshBranches() })
                }
                row { comment("The branch you have checked out, including changes you haven't committed. Its screens are compared against the golden's. To compare another branch, check it out.", MAX_LINE_LENGTH_WORD_WRAP) }
            }
            group("3. Build variant") {
                row {
                    cell(variantBox).align(AlignX.FILL).resizableColumn()
                    actionButton(refresh("Read the variants again") { loadVariants(asked = true) })
                }
                row { cell(variantNote).align(AlignX.FILL) }
            }
            row { cell(compareButton).align(AlignX.FILL) }.topGap(TopGap.MEDIUM)
            row { cell(status).align(AlignX.FILL) }
            row {
                cell(openReport)
                cell(openLog)
            }
            group("Storage") {
                row { cell(storageLabel).resizableColumn(); cell(clearButton) }
                row {
                    comment(
                        "Screenshots, reports and a copy of the golden, in <code>${DarkroomHome.displayPath}</code>. " +
                            "Clearing is safe: your projects aren't touched, the next compare just takes longer.",
                        MAX_LINE_LENGTH_WORD_WRAP,
                    )
                }
                row { cell(revealLink) }
            }
        }.apply { border = JBUI.Borders.empty(4, 12, 12, 12) }),
        true,
    ).apply { horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER }

    init {
        goldenField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = edited()
            override fun removeUpdate(e: DocumentEvent) = edited()
            override fun changedUpdate(e: DocumentEvent) = edited()
            private fun edited() {
                if (!filling) typed = true
                filterBranches()
                checkGolden()
            }
        })
        variantBox.addActionListener {
            (variantBox.selectedItem as? Variant)?.let { settings.setValue(LAST_VARIANT, it.name) }
            checkGolden()
        }
        showVariants(settings.getValue(VARIANTS)?.split(',')?.filter { it.isNotBlank() }.orEmpty())
        runs.onChange(parent) {
            render()
            if (runs.state is State.Finished) {
                measureStorage()
                checkGolden()
            }
        }
        refreshBranches()
        loadVariants()
        measureStorage()
        render()
    }

    /** Sizes of this project's files and of all of ~/.darkroom (walks the folders: a second or two when big). */
    fun measureStorage() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val forProject = DarkroomHome.sizeOf(DarkroomHome.project(dir))
            val all = DarkroomHome.sizeOf(DarkroomHome.root)
            ApplicationManager.getApplication().invokeLater({
                projectBytes = forProject
                allBytes = all
                storageLabel.text = "<html>This project: <b>${DarkroomHome.formatSize(forProject)}</b> · " +
                    "All projects: <b>${DarkroomHome.formatSize(all)}</b></html>"
                clearButton.isEnabled = all > 0 && !runs.running
            }, project.disposed)
        }
    }

    private fun clearStorage() {
        if (runs.running) return
        val choice = Messages.showDialog(
            project,
            "Delete Darkroom's files?\n\n" +
                "This project: ${DarkroomHome.formatSize(projectBytes)} (its golden screenshots, golden copy and reports).\n" +
                "All projects: ${DarkroomHome.formatSize(allBytes)} (everything in ${DarkroomHome.displayPath}).\n\n" +
                "Your projects aren't touched. The next compare takes longer, as it takes the golden screenshots again.",
            "Clear Darkroom Storage",
            arrayOf("Clear This Project", "Clear All Projects", "Cancel"),
            2,
            Messages.getQuestionIcon(),
        )
        if (choice !in 0..1) return
        clearButton.isEnabled = false
        storageLabel.text = "Clearing…"
        ApplicationManager.getApplication().executeOnPooledThread {
            val freed = if (choice == 0) DarkroomHome.clearProject(dir) else DarkroomHome.clearAll()
            ApplicationManager.getApplication().invokeLater({
                Notices.info(project, "Darkroom freed ${DarkroomHome.formatSize(freed)}.")
                measureStorage()
                checkGolden()
                render()
            }, project.disposed)
        }
    }

    /** Branches and the checked-out one, from git (fast): when the panel opens and on Refresh. */
    fun refreshBranches() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val engine = Engine(dir)
            val choices = engine.goldenChoices()
            val current = engine.currentLabel()
            ApplicationManager.getApplication().invokeLater({
                branches = choices
                branchList.emptyText.text = if (choices.isEmpty()) "No branches found" else "No match: Darkroom will try it as a commit"
                filterBranches()
                currentLabel.text = current ?: "Not a git repository"
                checkGolden()
            }, project.disposed)
        }
    }

    /**
     * Updates [goldenHint] for the golden and variant picked: asks git for the commit and looks for its saved
     * screenshots. Waits for a pause in typing, so it doesn't run on every key.
     */
    private fun checkGolden() {
        val name = goldenField.text.trim()
        val variant = (variantBox.selectedItem as? Variant)?.name
        goldenCheck.cancelAllRequests()
        if (name.isEmpty()) {
            goldenHint.isVisible = false
            return
        }
        goldenCheck.addRequest({
            val status = Engine(dir, variant = variant).goldenStatus(name)
            ApplicationManager.getApplication().invokeLater({
                if (goldenField.text.trim() == name) showGoldenStatus(name, status)
            }, project.disposed)
        }, 250)
    }

    /** Shown only when it matters: the golden's screenshots are saved already, or the name doesn't exist. */
    private fun showGoldenStatus(name: String, status: Engine.GoldenStatus) {
        val (icon, text) = when (status) {
            is Engine.GoldenStatus.Saved -> AllIcons.General.InspectionsOK to "Golden screenshots saved (${esc(status.ref.short)})"
            is Engine.GoldenStatus.New -> null to null
            Engine.GoldenStatus.NotFound -> AllIcons.General.Warning to "No branch, tag or commit named \"${esc(name)}\""
        }
        goldenHint.icon = icon
        goldenHint.text = text?.let { "<html>$it</html>" }.orEmpty()
        goldenHint.isVisible = text != null
    }

    /**
     * Reads the variants from Gradle. [asked]: the user clicked Refresh, so the note says what the read found even
     * when nothing changed (otherwise the click looks like it did nothing). Clicks while reading are ignored.
     */
    private fun loadVariants(asked: Boolean = false) {
        if (readingVariants) return
        readingVariants = true
        val before = settings.getValue(VARIANTS).orEmpty()
        variantNote.icon = AnimatedIcon.Default.INSTANCE
        variantNote.text = "Reading your app's build variants from Gradle…"
        ApplicationManager.getApplication().executeOnPooledThread {
            val found = Engine(dir, javaHome = GradleJdk.of(project, dir)).buildVariants { project.isDisposed }
            ApplicationManager.getApplication().invokeLater({
                readingVariants = false
                variantNote.icon = null
                if (found == null) {
                    variantNote.text = "<html>Couldn't read the variants (Gradle failed). The default still works.</html>"
                    return@invokeLater
                }
                val now = found.joinToString(",")
                settings.setValue(VARIANTS, now)
                showVariants(found)
                val count = if (found.size == 1) "1 variant" else "${found.size} variants"
                val what = when {
                    now != before -> "Updated from your Gradle build: $count."
                    asked -> "Checked your Gradle build just now: no changes ($count)."
                    else -> "Read from your Gradle build."
                }
                variantNote.text = "<html>$what Keep the default unless you need a specific flavor.</html>"
            }, project.disposed)
        }
    }

    private fun showVariants(names: List<String>) {
        val wanted = settings.getValue(LAST_VARIANT)
        val items = listOf(Variant(null)) + names.map(::Variant)
        variantBox.removeAllItems()
        items.forEach(variantBox::addItem)
        variantBox.selectedItem = items.find { it.name == wanted } ?: items.first()
    }

    private fun fillGolden(ref: String) {
        filling = true
        try { goldenField.text = ref } finally { filling = false }
    }

    /** Typing narrows the list; picking from the list fills the field without narrowing it. */
    private fun filterBranches() {
        if (filling) return
        val text = goldenField.text.trim()
        val shown = if (text.isEmpty() || !typed) branches else branches.filter { it.name.contains(text, ignoreCase = true) }
        filling = true
        try {
            branchModel.clear()
            shown.forEach(branchModel::addElement)
            shown.find { it.name == text }?.let { branchList.setSelectedValue(it, true) }
        } finally { filling = false }
    }

    private fun compareOrCancel() {
        if (runs.running) return runs.cancel()
        val golden = goldenField.text.trim()
        if (golden.isEmpty()) {
            show("Pick the golden first (step 1): the branch, tag or commit to compare against.", NamedColorUtil.getErrorForeground())
            goldenField.requestFocusInWindow()
            return
        }
        val variant = (variantBox.selectedItem as? Variant)?.name
        settings.setValue(LAST_GOLDEN, golden)
        runs.start(dir, golden, variant)
    }

    private fun render() {
        val state = runs.state
        compareButton.text = if (state is State.Running) "Cancel" else "Compare screens"
        compareButton.putClientProperty(DarculaButtonUI.DEFAULT_STYLE_KEY, state !is State.Running)
        compareButton.repaint()
        when (state) {
            State.Idle -> show(null, null)
            is State.Running -> show(
                "⏳ ${esc(state.phase)}" + (if (state.task.isNotEmpty()) "<br><small>${esc(state.task)}</small>" else ""),
                UIUtil.getLabelForeground(),
            )
            is State.Finished -> show(
                esc(state.summary),
                when (state.kind) {
                    Kind.MATCH -> SUCCESS
                    Kind.DIFFER -> WARNING
                    Kind.FAILED -> NamedColorUtil.getErrorForeground()
                    Kind.CANCELLED -> UIUtil.getContextHelpForeground()
                },
            )
        }
        openReport.isVisible = state !is State.Running && Reports.lastPage(project) != null &&
            (state !is State.Finished || state.kind != Kind.FAILED)
        openReport.text = if (state is State.Finished && state.page != null) "Open report" else "Open last report"
        openLog.isVisible = state is State.Finished && state.log != null
        clearButton.isEnabled = state !is State.Running && allBytes > 0
    }

    private fun show(html: String?, color: java.awt.Color?) {
        status.isVisible = html != null
        status.text = html?.let { "<html>$it</html>" }.orEmpty()
        color?.let { status.foreground = it }
    }

    /** A refresh icon button; a toolbar-style button, so it also works from the keyboard and screen readers. */
    private fun refresh(text: String, run: () -> Unit) = object : DumbAwareAction(text, null, AllIcons.Actions.Refresh) {
        override fun actionPerformed(e: AnActionEvent) = run()
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    private fun note(text: String) = JBLabel(text).apply {
        foreground = UIUtil.getContextHelpForeground()
        font = JBFont.small()
        setAllowAutoWrapping(true)
    }

    private fun esc(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private companion object {
        const val LAST_GOLDEN = "darkroom.golden"
        const val LAST_VARIANT = "darkroom.variant"
        const val VARIANTS = "darkroom.variants"
        val SUCCESS = JBColor(0x1F7A3A, 0x6FD28D)
        val WARNING = JBColor(0x9A5B00, 0xF0B75A)
    }
}

/** Lays its content out at the side window's width (texts wrap), scrolling only up and down. */
private class FitsWidth(content: JComponent) : JPanel(java.awt.BorderLayout()), Scrollable {
    init {
        add(content)
    }

    override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
    override fun getScrollableUnitIncrement(visible: java.awt.Rectangle, orientation: Int, direction: Int) = JBUI.scale(16)
    override fun getScrollableBlockIncrement(visible: java.awt.Rectangle, orientation: Int, direction: Int) = visible.height
    override fun getScrollableTracksViewportWidth() = true
    override fun getScrollableTracksViewportHeight() = false
}
