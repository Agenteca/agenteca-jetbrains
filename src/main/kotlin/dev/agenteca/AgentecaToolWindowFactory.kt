package dev.agenteca

import com.intellij.DynamicBundle
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.execution.process.ProcessOutput
import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.testFramework.LightVirtualFile
import com.intellij.ui.CollectionListModel
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.jcef.JBCefApp
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import java.util.concurrent.CompletableFuture
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListSelectionModel

/** Runs ahub with the environment of a terminal (an ahub set in the settings may rely on its PATH). */
private val ideRunner = object : ProcessRunner {
    override fun run(command: List<String>, workDir: String): String = output(command, workDir) { it.runProcess(120_000) }

    override fun runUntil(command: List<String>, workDir: String, stopped: CompletableFuture<Unit>): String {
        val waiting = EmptyProgressIndicator()
        stopped.thenRun(waiting::cancel)
        // Longer than a sign-in code works.
        return output(command, workDir) { it.runProcessWithProgressIndicator(waiting, 16 * 60_000) }
    }

    private fun output(command: List<String>, workDir: String, wait: (CapturingProcessHandler) -> ProcessOutput): String {
        val line = GeneralCommandLine(command)
            .withWorkDirectory(workDir)
            .withCharset(Charsets.UTF_8)
            .withEnvironment("AHUB_LANG", Texts.ahubLanguage)
            .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
        val output = try {
            wait(CapturingProcessHandler(line))
        } catch (e: Exception) {
            throw AhubException("AHUB_UNAVAILABLE", Texts.t("error.notFound", command.first()))
        }
        if (output.isTimeout) throw AhubException("AHUB_TIMEOUT", Texts.t("error.timeout"))
        return output.stdout
    }
}

class AgentecaToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        Texts.locale = DynamicBundle.getLocale()
        Welcome.done()
        val base = project.basePath ?: return
        val files = ProjectFiles(project, base, toolWindow.disposable)
        val cli = AhubCli(
            { ahubCommand(AgentecaSettings.getInstance().ahubPath, IncludedAhub::node) { IncludedAhub.script.toString() } },
            base,
            ideRunner,
            files::written,
        )
        // The web interface needs the IDE's browser (JCEF); without it, the plain lists below remain.
        if (JBCefApp.isSupported()) {
            AgentecaWebUi(toolWindow, cli, files).install()
            return
        }
        val ui = AgentecaPanels(project, cli, files)
        val factory = ContentFactory.getInstance()
        toolWindow.contentManager.addContent(factory.createContent(ui.installed.component, Texts.t("tab.installed"), false))
        toolWindow.contentManager.addContent(factory.createContent(ui.updates.component, Texts.t("tab.updates"), false))
        toolWindow.contentManager.addContent(factory.createContent(ui.catalog.component, Texts.t("tab.catalog"), false))
        ui.refreshAll()
        files.onChange(ui::refreshAll)
    }
}

private class PackageList(emptyText: String, toolbarPlace: String, actions: List<AnAction>) {
    val model = CollectionListModel<PackageRow>()
    val list = JBList(model).apply {
        selectionMode = ListSelectionModel.SINGLE_SELECTION
        this.emptyText.text = emptyText
        cellRenderer = object : ColoredListCellRenderer<PackageRow>() {
            override fun customizeCellRenderer(list: JList<out PackageRow>, value: PackageRow, index: Int, selected: Boolean, hasFocus: Boolean) {
                icon = AllIcons.Nodes.PpLib
                append(value.name)
                if (value.detail.isNotEmpty()) append("  ${value.detail}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                toolTipText = value.tooltip
            }
        }
        accessibleContext.accessibleName = toolbarPlace
    }
    val component: JComponent = SimpleToolWindowPanel(true, true).apply {
        val toolbar = ActionManager.getInstance().createActionToolbar(toolbarPlace, DefaultActionGroup(actions), true)
        toolbar.targetComponent = this
        setToolbar(toolbar.component)
        setContent(JBScrollPane(list))
    }
    val selected: PackageRow? get() = list.selectedValue
}

private class AgentecaPanels(private val project: Project, private val cli: AhubCli, private val files: ProjectFiles) {
    private var catalogQuery = ""

    val installed: PackageList = PackageList(
        Texts.t("empty.installed"), "AgentecaInstalled",
        listOf(
            action(Texts.t("action.installPackage"), AllIcons.General.Add) { askAndInstall() },
            action(Texts.t("action.show"), AllIcons.Actions.Preview, { installed.selected != null }) { installed.selected?.let(::showPackage) },
            action(Texts.t("action.remove"), AllIcons.General.Remove, { installed.selected != null }) { installed.selected?.let { change(ChangeKind.REMOVE, listOf(it.ref), Texts.t("title.remove", it.name)) } },
            action(Texts.t("action.refresh"), AllIcons.Actions.Refresh) { refreshAll() },
        ),
    )
    val updates: PackageList = PackageList(
        Texts.t("empty.updates"), "AgentecaUpdates",
        listOf(
            action(Texts.t("action.update"), AllIcons.Actions.Download, { updates.selected != null }) { updates.selected?.let { change(ChangeKind.UPDATE, listOf(it.ref), Texts.t("title.update", it.name)) } },
            action(Texts.t("action.updateAll"), AllIcons.Actions.Upload, { !updates.model.isEmpty }) { change(ChangeKind.UPDATE, emptyList(), Texts.t("title.updateAll")) },
            action(Texts.t("action.refresh"), AllIcons.Actions.Refresh) { refreshAll() },
        ),
    )
    val catalog: PackageList = PackageList(
        Texts.t("empty.catalog"), "AgentecaCatalog",
        listOf(
            action(Texts.t("action.search"), AllIcons.Actions.Find) {
                val q = Messages.showInputDialog(project, Texts.t("search.prompt"), Texts.t("search.title"), null, catalogQuery, null)
                if (q != null) {
                    catalogQuery = q
                    refreshAll()
                }
            },
            action(Texts.t("action.show"), AllIcons.Actions.Preview, { catalog.selected != null }) { catalog.selected?.let(::showPackage) },
            action(Texts.t("action.install"), AllIcons.Actions.Install, { catalog.selected != null }) { catalog.selected?.let { change(ChangeKind.ADD, listOf(it.ref), Texts.t("title.install", it.name)) } },
            action(Texts.t("action.refresh"), AllIcons.Actions.Refresh) { refreshAll() },
        ),
    )

    private fun action(text: String, icon: Icon, enabled: () -> Boolean = { true }, run: () -> Unit): AnAction = object : DumbAwareAction(text, null, icon) {
        override fun actionPerformed(e: AnActionEvent) = run()
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = enabled()
        }
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
    }

    /** Work off the UI thread, result delivered on the UI thread. */
    private fun <T> background(title: String, work: () -> T, done: (T) -> Unit) {
        ProgressManager.getInstance().run(object : Task.Backgroundable(project, Texts.t("progress.title", title), true) {
            override fun run(indicator: ProgressIndicator) {
                val outcome = runCatching(work)
                ApplicationManager.getApplication().invokeLater {
                    outcome.onSuccess(done).onFailure { e -> if (e !is AhubException || e.code != "NOT_FOUND") Messages.showErrorDialog(project, e.message ?: e.toString(), "Agenteca") }
                }
            }
        })
    }

    fun refreshAll() {
        background(Texts.t("progress.reading"), { files.reading(); Triple(runCatching { cli.installed() }, runCatching { cli.outdated() }, runCatching { cli.catalog(catalogQuery) }) }) { (i, u, c) ->
            installed.model.replaceAll(i.getOrDefault(emptyList()))
            updates.model.replaceAll(u.getOrDefault(emptyList()))
            catalog.model.replaceAll(c.getOrDefault(emptyList()))
            val unavailable = listOf(i, u, c).mapNotNull { it.exceptionOrNull() as? AhubException }.firstOrNull { it.code.startsWith("AHUB_") }
            if (unavailable != null) Messages.showErrorDialog(project, unavailable.message ?: "", "Agenteca")
        }
    }

    private fun askAndInstall() {
        val ref = Messages.showInputDialog(project, Texts.t("install.prompt"), Texts.t("install.title"), null)?.trim()
        if (!ref.isNullOrEmpty()) change(ChangeKind.ADD, listOf(ref), Texts.t("title.install", ref))
    }

    private fun showPackage(row: PackageRow) {
        background(Texts.t("progress.readingPackage", row.name), { cli.packageText(row.ref) }) { text ->
            // Read-only plain text: the content of a package is not trusted.
            val file = LightVirtualFile("${row.name} — content.txt", PlainTextFileType.INSTANCE, text)
            file.isWritable = false
            OpenFileDescriptor(project, file).navigate(true)
        }
    }

    /** Plan → reading → agreement → application of the exact plan. */
    private fun change(kind: ChangeKind, packages: List<String>, title: String, tools: List<String> = kind.tools(null, AgentecaSettings.getInstance().tools), overwrite: List<String> = emptyList()) {
        background(Texts.t("progress.planning", title), {
            try {
                cli.plan(kind, packages, tools, overwrite)
            } catch (e: AhubException) {
                if (e.code != "NO_TARGET") throw e
                null
            }
        }) { plan ->
            if (plan == null) {
                val picked = ToolsDialog(project).takeIf { it.showAndGet() }?.selected().orEmpty()
                if (picked.isNotEmpty()) change(kind, packages, title, picked, overwrite)
                return@background
            }
            if (!plan.hasChanges) {
                Messages.showInfoMessage(project, Texts.t("upToDate"), "Agenteca")
                return@background
            }
            if (plan.scanBlocked) {
                PlanDialog(project, Texts.t("plan.refused.title", title), Texts.t("plan.refused.message", plan.critical), PlanText.full(plan), null).show()
                return@background
            }
            if (plan.conflicts.isNotEmpty() && overwrite.isEmpty()) {
                val answer = Messages.showYesNoDialog(
                    project,
                    Texts.t("conflicts.message", plan.conflicts.size, plan.conflicts.joinToString("\n")),
                    "Agenteca", Texts.t("conflicts.overwrite"), Texts.t("conflicts.cancel"), Messages.getWarningIcon(),
                )
                // The plan changes with this agreement: it is computed again, then submitted again.
                if (answer == Messages.YES) change(kind, packages, title, tools, plan.conflicts)
                return@background
            }
            if (!PlanDialog(project, title, Texts.t("plan.intro"), PlanText.full(plan), Texts.t("plan.apply")).showAndGet()) return@background
            background(title, { cli.apply(kind, packages, plan.planHash, tools, overwrite) }) {
                refreshAll()
                Messages.showInfoMessage(project, PlanText.done(kind, packages), "Agenteca")
            }
        }
    }
}

private class PlanDialog(project: Project, title: String, private val intro: String, private val text: String, okText: String?) : DialogWrapper(project) {
    private val onlyClose = okText == null

    init {
        this.title = title
        if (okText != null) setOKButtonText(okText)
        setCancelButtonText(if (onlyClose) Texts.t("dialog.close") else Texts.t("dialog.cancel"))
        init()
    }

    override fun createActions() = if (onlyClose) arrayOf(cancelAction) else super.createActions()

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, JBUI.scale(8))).apply {
        add(com.intellij.ui.components.JBLabel(intro), BorderLayout.NORTH)
        val area = JBTextArea(text).apply {
            isEditable = false
            font = JBUI.Fonts.create(java.awt.Font.MONOSPACED, font.size)
            accessibleContext.accessibleName = "Plan"
        }
        add(JBScrollPane(area).apply { preferredSize = Dimension(JBUI.scale(760), JBUI.scale(420)) }, BorderLayout.CENTER)
    }
}

private class ToolsDialog(project: Project) : DialogWrapper(project) {
    private val boxes = listOf(
        "claude" to "Claude Code",
        "codex" to "Codex",
        "copilot" to "GitHub Copilot",
        "cursor" to "Cursor",
        "opencode" to "OpenCode",
        "antigravity" to "Antigravity",
        "codebuddy" to "CodeBuddy",
        "deepseek" to "DeepSeek Harness",
        "gemini" to "Gemini CLI",
        "junie" to "Junie (JetBrains)",
        "kimi" to "Kimi Code",
        "mistral" to "Mistral Vibe",
        "qoder" to "Qoder",
        "qwen" to "Qwen Code",
        "trae" to "TRAE",
        "zcode" to "ZCode",
        "agent-skills" to "Windsurf, Kiro, Zed…",
    ).map { (id, label) -> id to JBCheckBox(label) }

    init {
        title = Texts.t("tools.title")
        init()
    }

    fun selected(): List<String> = boxes.filter { it.second.isSelected }.map { it.first }

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, JBUI.scale(8))).apply {
        add(com.intellij.ui.components.JBLabel(Texts.t("tools.none")), BorderLayout.NORTH)
        // Seventeen boxes: two columns keep the dialog short.
        add(JPanel(java.awt.GridLayout(0, 2, JBUI.scale(16), 0)).apply { boxes.forEach { add(it.second) } }, BorderLayout.CENTER)
    }
}
