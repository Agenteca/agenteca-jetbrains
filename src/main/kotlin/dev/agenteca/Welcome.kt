package dev.agenteca

import com.intellij.DynamicBundle
import com.intellij.ide.util.PropertiesComponent
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.wm.ToolWindowManager
import java.util.concurrent.atomic.AtomicBoolean

/** Once on a computer: where the catalog is. After the installation, the IDE only shows one more icon at the side. */
class Welcome : ProjectActivity {
    override suspend fun execute(project: Project) {
        if (ApplicationManager.getApplication().isHeadlessEnvironment || seen() || !saying.compareAndSet(false, true)) return
        done()
        Texts.locale = DynamicBundle.getLocale()
        NotificationGroupManager.getInstance().getNotificationGroup("Agenteca")
            .createNotification(Texts.t("welcome.title"), Texts.t("welcome.text"), NotificationType.INFORMATION)
            .addAction(NotificationAction.createSimpleExpiring(Texts.t("welcome.open")) {
                ToolWindowManager.getInstance(project).getToolWindow("Agenteca")?.activate(null)
            })
            .notify(project)
    }

    companion object {
        private const val KEY = "io.github.agenteca.welcomed"

        /** Two projects may open together. */
        private val saying = AtomicBoolean()

        private fun seen() = PropertiesComponent.getInstance().getBoolean(KEY)

        /** Said, or no longer needed: the person found the catalog alone. */
        fun done() = PropertiesComponent.getInstance().setValue(KEY, true)
    }
}
