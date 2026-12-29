package dev.agenteca

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.util.Alarm
import java.nio.file.Files
import java.nio.file.Path

/**
 * Keeps the IDE and the lists of the tool window in step with the folder of the project: ahub writes
 * there without the IDE knowing, and a terminal, an assistant or git without the tool window knowing.
 */
class ProjectFiles(private val project: Project, private val base: String, parent: Disposable) {
    private val lock = Path.of(base, LOCK)
    private val lockInIde = "${base.trimEnd('/')}/$LOCK"
    private val pause = Alarm(Alarm.ThreadToUse.POOLED_THREAD, parent)
    private val owner = parent

    /** What the lists and the tabs were last read from. */
    @Volatile
    private var known: Int? = null

    private fun content(): Int? = runCatching { Files.readAllBytes(lock).contentHashCode() }.getOrNull()

    /**
     * To be called off the UI thread, right before what is installed is read. Whether it had changed since the
     * last reading: whoever sees it first, the lists or a tab, tells the others.
     */
    @Synchronized
    fun reading(): Boolean {
        val now = content()
        return (now != known).also { known = now }
    }

    /** Shows in the IDE what ahub has just written; off the UI thread. Whoever asked for it reads the lists again. */
    fun written(plan: Plan) {
        reading()
        val root = LocalFileSystem.getInstance().refreshAndFindFileByPath(base) ?: return
        // What appears in the folder of the project, or leaves it. In depth, only the folders that the plan
        // names: those of a whole project may be very large.
        VfsUtil.markDirtyAndRefresh(true, false, true, root)
        val folders = plan.topNames().mapNotNull(root::findChild)
        if (folders.isNotEmpty()) VfsUtil.markDirtyAndRefresh(true, true, true, *folders.toTypedArray())
    }

    /** Calls [changed], on the UI thread, when the packages of the project were changed by something else. */
    fun onChange(changed: () -> Unit) {
        project.messageBus.connect(owner).subscribe(VirtualFileManager.VFS_CHANGES, object : BulkFileListener {
            override fun after(events: List<VFileEvent>) {
                if (events.none { it.path == lockInIde }) return
                // Several changes in a row are read once.
                pause.cancelAllRequests()
                pause.addRequest({
                    if (reading()) ApplicationManager.getApplication().invokeLater(changed, project.disposed)
                }, PAUSE_MS)
            }
        })
    }

    private companion object {
        const val LOCK = "apm.lock.yaml"
        const val PAUSE_MS = 300
    }
}
