package dev.agenteca

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileTypes.PlainTextFileType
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
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.BoxLayout
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListSelectionModel

/** Lance ahub avec l'environnement d'un terminal, pour retrouver un binaire installé par npm. */
private val ideRunner = ProcessRunner { command, workDir ->
    val line = GeneralCommandLine(command)
        .withWorkDirectory(workDir)
        .withCharset(Charsets.UTF_8)
        .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
    val output = try {
        CapturingProcessHandler(line).runProcess(120_000)
    } catch (e: Exception) {
        throw AhubException("AHUB_UNAVAILABLE", "Commande « ${command.first()} » introuvable. Installez la CLI (npm install -g @agenteca/cli) ou indiquez son chemin dans Réglages > Outils > Agenteca.")
    }
    if (output.isTimeout) throw AhubException("AHUB_TIMEOUT", "ahub n'a pas répondu à temps.")
    output.stdout
}

class AgentecaToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val base = project.basePath ?: return
        val cli = AhubCli({ AgentecaSettings.getInstance().ahubPath }, base, ideRunner)
        val ui = AgentecaPanels(project, cli)
        val factory = ContentFactory.getInstance()
        toolWindow.contentManager.addContent(factory.createContent(ui.installed.component, "Installés", false))
        toolWindow.contentManager.addContent(factory.createContent(ui.updates.component, "Mises à jour", false))
        toolWindow.contentManager.addContent(factory.createContent(ui.catalog.component, "Catalogue", false))
        ui.refreshAll()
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

private class AgentecaPanels(private val project: Project, private val cli: AhubCli) {
    private var catalogQuery = ""

    val installed: PackageList = PackageList(
        "Aucun paquet installé dans ce projet", "AgentecaInstalled",
        listOf(
            action("Installer un paquet…", AllIcons.General.Add) { askAndInstall() },
            action("Voir le contenu", AllIcons.Actions.Preview, { installed.selected != null }) { installed.selected?.let(::showPackage) },
            action("Retirer", AllIcons.General.Remove, { installed.selected != null }) { installed.selected?.let { change(ChangeKind.REMOVE, listOf(it.ref), "Retirer ${it.name}") } },
            action("Actualiser", AllIcons.Actions.Refresh) { refreshAll() },
        ),
    )
    val updates: PackageList = PackageList(
        "Tous les paquets sont à jour", "AgentecaUpdates",
        listOf(
            action("Mettre à jour", AllIcons.Actions.Download, { updates.selected != null }) { updates.selected?.let { change(ChangeKind.UPDATE, listOf(it.ref), "Mettre à jour ${it.name}") } },
            action("Tout mettre à jour", AllIcons.Actions.Upload, { !updates.model.isEmpty }) { change(ChangeKind.UPDATE, emptyList(), "Mettre à jour tous les paquets") },
            action("Actualiser", AllIcons.Actions.Refresh) { refreshAll() },
        ),
    )
    val catalog: PackageList = PackageList(
        "Catalogue vide, ou aucun registre configuré (ahub registry add <url>)", "AgentecaCatalog",
        listOf(
            action("Chercher…", AllIcons.Actions.Find) {
                val q = Messages.showInputDialog(project, "Mots à chercher (vide : tout le catalogue)", "Chercher dans le catalogue", null, catalogQuery, null)
                if (q != null) {
                    catalogQuery = q
                    refreshAll()
                }
            },
            action("Voir le contenu", AllIcons.Actions.Preview, { catalog.selected != null }) { catalog.selected?.let(::showPackage) },
            action("Installer", AllIcons.Actions.Install, { catalog.selected != null }) { catalog.selected?.let { change(ChangeKind.ADD, listOf(it.ref), "Installer ${it.name}") } },
            action("Actualiser", AllIcons.Actions.Refresh) { refreshAll() },
        ),
    )

    private fun action(text: String, icon: Icon, enabled: () -> Boolean = { true }, run: () -> Unit): AnAction = object : DumbAwareAction(text, null, icon) {
        override fun actionPerformed(e: AnActionEvent) = run()
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = enabled()
        }
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
    }

    /** Travail hors du fil d'interface, résultat rendu sur le fil d'interface. */
    private fun <T> background(title: String, work: () -> T, done: (T) -> Unit) {
        ProgressManager.getInstance().run(object : Task.Backgroundable(project, "Agenteca : $title", true) {
            override fun run(indicator: ProgressIndicator) {
                val outcome = runCatching(work)
                ApplicationManager.getApplication().invokeLater {
                    outcome.onSuccess(done).onFailure { e -> if (e !is AhubException || e.code != "NOT_FOUND") Messages.showErrorDialog(project, e.message ?: e.toString(), "Agenteca") }
                }
            }
        })
    }

    fun refreshAll() {
        background("lecture des paquets", { Triple(runCatching { cli.installed() }, runCatching { cli.outdated() }, runCatching { cli.catalog(catalogQuery) }) }) { (i, u, c) ->
            installed.model.replaceAll(i.getOrDefault(emptyList()))
            updates.model.replaceAll(u.getOrDefault(emptyList()))
            catalog.model.replaceAll(c.getOrDefault(emptyList()))
            val unavailable = listOf(i, u, c).mapNotNull { it.exceptionOrNull() as? AhubException }.firstOrNull { it.code.startsWith("AHUB_") }
            if (unavailable != null) Messages.showErrorDialog(project, unavailable.message ?: "", "Agenteca")
        }
    }

    private fun askAndInstall() {
        val ref = Messages.showInputDialog(project, "propriétaire/dépôt, propriétaire/dépôt@tag, URL git, chemin local, ou nom@registre", "Installer un paquet", null)?.trim()
        if (!ref.isNullOrEmpty()) change(ChangeKind.ADD, listOf(ref), "Installer $ref")
    }

    private fun showPackage(row: PackageRow) {
        background("lecture de ${row.name}", { cli.packageText(row.ref) }) { text ->
            // Texte brut en lecture seule : le contenu d'un paquet n'est pas de confiance.
            val file = LightVirtualFile("${row.name} — contenu.txt", PlainTextFileType.INSTANCE, text)
            file.isWritable = false
            FileEditorManager.getInstance(project).openFile(file, true)
        }
    }

    /** Plan → lecture → accord → application du plan exact. */
    private fun change(kind: ChangeKind, packages: List<String>, title: String, tools: List<String> = AgentecaSettings.getInstance().tools, overwrite: List<String> = emptyList()) {
        background("$title — calcul du plan", {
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
                Messages.showInfoMessage(project, "Tout est à jour, rien à faire.", "Agenteca")
                return@background
            }
            if (plan.scanBlocked) {
                PlanDialog(project, "$title — refusé", "Le scan de sécurité a relevé ${plan.critical} problème(s) critique(s) : l'installation est refusée.", PlanText.full(plan), null).show()
                return@background
            }
            if (plan.conflicts.isNotEmpty() && overwrite.isEmpty()) {
                val answer = Messages.showYesNoDialog(
                    project,
                    "${plan.conflicts.size} fichier(s) modifié(s) à la main seraient écrasés ou supprimés :\n\n${plan.conflicts.joinToString("\n")}",
                    "Agenteca", "Écraser ces fichiers", "Annuler", Messages.getWarningIcon(),
                )
                // Le plan change avec cet accord : il est recalculé, puis soumis de nouveau.
                if (answer == Messages.YES) change(kind, packages, title, tools, plan.conflicts)
                return@background
            }
            if (!PlanDialog(project, title, "Voici tout ce qui sera fait. Rien n'est encore écrit.", PlanText.full(plan), "Appliquer").showAndGet()) return@background
            background(title, { cli.apply(kind, packages, plan.planHash, tools, overwrite) }) { done ->
                refreshAll()
                Messages.showInfoMessage(project, "${done.written} fichier(s) écrit(s), ${done.removed} retiré(s).", "Agenteca")
            }
        }
    }
}

private class PlanDialog(project: Project, title: String, private val intro: String, private val text: String, okText: String?) : DialogWrapper(project) {
    private val onlyClose = okText == null

    init {
        this.title = title
        if (okText != null) setOKButtonText(okText)
        setCancelButtonText(if (onlyClose) "Fermer" else "Annuler")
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
    private val boxes = listOf("claude" to "Claude Code", "codex" to "Codex", "copilot" to "GitHub Copilot", "cursor" to "Cursor").map { (id, label) -> id to JBCheckBox(label) }

    init {
        title = "Pour quels outils installer ?"
        init()
    }

    fun selected(): List<String> = boxes.filter { it.second.isSelected }.map { it.first }

    override fun createCenterPanel(): JComponent = JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        add(com.intellij.ui.components.JBLabel("Aucun outil détecté dans ce projet."))
        boxes.forEach { add(it.second) }
    }
}
