package dev.agenteca

import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText

/** A project on the disk, changed as ahub, a terminal or git changes it: without telling the IDE. */
class ProjectFilesPlatformTest : BasePlatformTestCase() {
    private lateinit var base: Path
    private lateinit var root: VirtualFile
    private lateinit var files: ProjectFiles
    private var changes = 0

    override fun setUp() {
        super.setUp()
        base = Files.createTempDirectory("agenteca-project").toRealPath()
        VfsRootAccess.allowRootAccess(testRootDisposable, base.toString())
        base.resolve(".claude/skills/old").createDirectories().resolve("SKILL.md").writeText("old")
        base.resolve("apm.lock.yaml").writeText("one")
        root = LocalFileSystem.getInstance().refreshAndFindFileByPath(base.toString())!!
        // The IDE has already listed them, as its project view does.
        VfsUtil.collectChildrenRecursively(root)
        val parent = Disposer.newDisposable(testRootDisposable, "tool window")
        files = ProjectFiles(project, base.toString(), parent)
        files.onChange { changes++ }
        files.reading()
    }

    override fun tearDown() {
        try {
            base.toFile().deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    private fun plan(created: List<String>, removed: List<String> = emptyList()) = Plan(
        "sha256-x", "project", listOf("claude"), emptyList(), emptyList(), created.map { PlanFile(it, "create") },
        removed.map { PlanFile(it, "remove") }, emptyList(), emptyList(), emptyList(), false, 0, 0, emptyList(), true, created.size, removed.size,
    )

    private fun until(said: String, done: () -> Boolean) = PlatformTestUtil.waitWithEventsDispatching(said, done, 20)

    /** Longer than the pause before a change is read. */
    private fun quiet() {
        val end = System.currentTimeMillis() + 1_500
        until("time does not pass") { System.currentTimeMillis() > end }
    }

    fun testWhatAhubWroteIsShownAtOnce() {
        base.resolve(".claude/skills/new").createDirectories().resolve("SKILL.md").writeText("new")
        base.resolve(".agents/skills/new").createDirectories().resolve("SKILL.md").writeText("new")
        base.resolve(".claude/skills/old/SKILL.md").deleteExisting()
        base.resolve("apm.lock.yaml").writeText("two")
        files.written(plan(listOf(".claude/skills/new/SKILL.md", ".agents/skills/new/SKILL.md"), listOf(".claude/skills/old/SKILL.md")))
        until("the new files are not shown") {
            // findChild asks the disk about a name it does not know: only what is listed counts.
            val claude = root.children.first { it.name == ".claude" }.children.first { it.name == "skills" }
            root.children.any { it.name == ".agents" } && claude.children.any { it.name == "new" } &&
                claude.children.first { it.name == "old" }.children.isEmpty()
        }
        // The lists are read again by whoever installed: not a second time from here.
        quiet()
        assertEquals(0, changes)
    }

    fun testWhoeverReadsFirstIsToldOfAChange() {
        assertFalse(files.reading())
        base.resolve("apm.lock.yaml").writeText("two")
        assertTrue(files.reading())
        assertFalse(files.reading())
        // Already told: the IDE noticing it later says nothing more.
        VfsUtil.markDirtyAndRefresh(false, false, true, root)
        quiet()
        assertEquals(0, changes)
    }

    fun testAChangeMadeElsewhereIsReadOnce() {
        for (text in listOf("two", "three")) {
            base.resolve("apm.lock.yaml").writeText(text)
            VfsUtil.markDirtyAndRefresh(false, false, true, root)
        }
        until("the change is not seen") { changes > 0 }
        quiet()
        assertEquals(1, changes)
        // Another file of the project says nothing of its packages.
        files.reading()
        base.resolve("notes.txt").writeText("x")
        VfsUtil.markDirtyAndRefresh(false, false, true, root)
        quiet()
        assertEquals(1, changes)
        // Its last package removed, the project no longer has the file.
        base.resolve("apm.lock.yaml").deleteExisting()
        VfsUtil.markDirtyAndRefresh(false, false, true, root)
        until("the removal is not seen") { changes == 2 }
    }
}
