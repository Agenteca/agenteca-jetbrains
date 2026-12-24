package dev.agenteca

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Checks the command lines built, with a fake launcher that returns real ahub outputs. */
class AhubCliTest {
    private val calls = mutableListOf<List<String>>()
    private fun fixture(name: String): String = javaClass.getResource("/fixtures/$name.json")!!.readText()

    private fun cli(vararg answers: String): AhubCli {
        val queue = ArrayDeque(answers.toList())
        return AhubCli({ listOf("/opt/ahub") }, "/projet", ProcessRunner { command, workDir ->
            assertEquals("/projet", workDir)
            calls += command
            fixture(queue.removeFirst())
        })
    }

    @Test
    fun `asks for a plan without writing anything then applies that exact plan`() {
        val cli = cli("plan-add", "applied-add")
        val plan = cli.plan(ChangeKind.ADD, listOf("./pkg"), listOf("claude", "cursor"))
        assertEquals(listOf("/opt/ahub", "add", "./pkg", "--dry-run", "--tool", "claude,cursor", "--json"), calls[0])
        cli.apply(ChangeKind.ADD, listOf("./pkg"), plan.planHash, listOf("claude", "cursor"), listOf("a.md", "b.md"))
        assertEquals(
            listOf("/opt/ahub", "add", "./pkg", "--yes", "--expect-plan", plan.planHash, "--tool", "claude,cursor", "--overwrite", "a.md", "--overwrite", "b.md", "--json"),
            calls[1],
        )
    }

    @Test
    fun `uses the tools of the settings only to install`() {
        val settings = listOf("claude")
        assertEquals(settings, ChangeKind.ADD.tools(null, settings))
        // With an update, they would take the package out of the other tools.
        assertEquals(emptyList<String>(), ChangeKind.UPDATE.tools(null, settings))
        assertEquals(emptyList<String>(), ChangeKind.REMOVE.tools(null, settings))
        assertEquals(listOf("cursor"), ChangeKind.UPDATE.tools(listOf("cursor"), settings))
    }

    @Test
    fun `exposes no way to override the scan`() {
        val cli = cli("plan-blocked")
        cli.plan(ChangeKind.ADD, listOf("./bad"))
        assertEquals(listOf("/opt/ahub", "add", "./bad", "--dry-run", "--json"), calls.single())
        assertEquals(emptyList<String>(), calls.flatten().filter { it.contains("unsafe") || it == "--force" })
    }

    @Test
    fun `builds the read commands`() {
        val cli = cli("version", "list", "outdated", "search", "info")
        assertEquals("0.1.0", cli.version())
        cli.installed(); cli.outdated(); cli.catalog("relecture de code"); cli.packageText("demo-pack@tests")
        assertEquals(listOf("version", "list", "outdated", "search", "info"), calls.map { it[1] })
        assertEquals(listOf("/opt/ahub", "search", "relecture", "de", "code", "--json"), calls[3])
        assertEquals(listOf("/opt/ahub", "info", "demo-pack@tests", "--files", "--json"), calls[4])
    }

    @Test
    fun `passes on the ahub error with its code`() {
        val e = assertThrows(AhubException::class.java) { cli("error-no-target").plan(ChangeKind.ADD, listOf("./pkg")) }
        assertEquals("NO_TARGET", e.code)
    }
}
