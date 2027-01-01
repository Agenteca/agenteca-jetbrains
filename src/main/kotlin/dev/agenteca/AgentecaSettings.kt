package dev.agenteca

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.options.Configurable
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent

@State(name = "AgentecaSettings", storages = [Storage("agenteca.xml")])
class AgentecaSettings : PersistentStateComponent<AgentecaSettings.State> {
    class State {
        /** Empty: the ahub included in the plugin. */
        var ahubPath: String = ""
        var tools: String = ""
    }

    private var state = State()

    override fun getState(): State = state

    override fun loadState(loaded: State) {
        state = loaded
    }

    /** Path of an ahub command set by the user; empty: the one included in the plugin. */
    val ahubPath: String get() = state.ahubPath.trim()

    /** Target tools at installation; empty: those of the manifest or those detected. */
    val tools: List<String> get() = state.tools.split(',').map(String::trim).filter { it in SUPPORTED_TOOLS }

    companion object {
        val SUPPORTED_TOOLS = listOf(
            "claude", "codex", "copilot", "cursor", "opencode", "antigravity", "codebuddy", "deepseek", "gemini", "junie", "kimi", "mistral", "qoder", "qwen", "trae", "zcode", "agent-skills",
        )
        fun getInstance(): AgentecaSettings = service()
    }
}

class AgentecaConfigurable : Configurable {
    private val pathField = JBTextField()
    private val toolsField = JBTextField()

    override fun getDisplayName(): String = "Agenteca"

    override fun createComponent(): JComponent {
        Texts.locale = com.intellij.DynamicBundle.getLocale()
        return form()
    }

    private fun form(): JComponent = FormBuilder.createFormBuilder()
        .addLabeledComponent(Texts.t("settings.command.label"), pathField)
        .addTooltip(Texts.t("settings.command.tooltip"))
        .addLabeledComponent(Texts.t("settings.tools.label"), toolsField)
        .addTooltip(Texts.t("settings.tools.tooltip"))
        .addComponentFillVertically(javax.swing.JPanel(), 0)
        .panel

    override fun isModified(): Boolean {
        val s = AgentecaSettings.getInstance().state
        return pathField.text != s.ahubPath || toolsField.text != s.tools
    }

    override fun apply() {
        val s = AgentecaSettings.getInstance().state
        s.ahubPath = pathField.text.trim()
        s.tools = toolsField.text.trim()
    }

    override fun reset() {
        val s = AgentecaSettings.getInstance().state
        pathField.text = s.ahubPath
        toolsField.text = s.tools
    }
}
