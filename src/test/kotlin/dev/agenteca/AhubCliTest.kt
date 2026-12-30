package dev.agenteca

import java.util.concurrent.CompletableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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
    fun `says in the plan what will not be installed`() {
        val answer = """{"schemaVersion":"1.12","command":"add","ok":true,"data":{},"error":null,"warnings":[
          {"code":"HOOK_SCRIPT_BUNDLE_UNSUPPORTED","message":"for the author"},
          {"code":"PARTS_NOT_INSTALLED_NOTICE","message":"not its automations"}
        ]}"""
        val plan = AhubCli({ listOf("ahub") }, "/projet", { _, _ -> answer }).planData(ChangeKind.ADD, listOf("x@y"), emptyList(), emptyList())
        assertEquals(listOf("not its automations"), plan.getAsJsonArray("notes").map { it.asString })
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
    fun `asks for the private spaces, signs in in two steps, and gives up when told to`() {
        val answers = ArrayDeque(
            listOf(
                """{"accounts":[],"spaces":[]}""", """{"accounts":[],"spaces":[]}""",
                """{"code":{"userCode":"ABCD-1234","verificationUri":"https://github.com/login/device","expiresAt":"","workToo":true}}""", "{}", "{}",
                """{"url":"https://agenteca.acme.example","code":{"userCode":"WXYZ-5678","verificationUri":"https://agenteca.acme.example/activate","expiresAt":""}}""", "{}",
                """{"url":"https://-x.example","code":{"userCode":"A","verificationUri":"https://-x.example/activate","expiresAt":""}}""",
                """{"url":"https://agenteca.org","code":{"userCode":"B","verificationUri":"https://agenteca.org/activate","expiresAt":""}}""",
            ),
        )
        val warnings = """[{"code":"SIGN_IN_EXPIRED","message":"x"},{"code":"SPACE_NOT_READ","message":"timeout"},{"code":"OTHER","message":"y"}]"""
        var waited: CompletableFuture<Unit>? = null
        val runner = object : ProcessRunner {
            override fun run(command: List<String>, workDir: String): String {
                calls += command
                return """{"schemaVersion":"1.8","command":"x","ok":true,"data":${answers.removeFirst()},"warnings":$warnings,"error":null}"""
            }
            override fun runUntil(command: List<String>, workDir: String, stopped: CompletableFuture<Unit>): String {
                waited = stopped
                return run(command, workDir)
            }
        }
        val cli = AhubCli({ listOf("ahub") }, "/projet", runner)
        // By itself, the plugin asks no server about someone who had no space there.
        val unread = cli.spacesData().getAsJsonArray("unread").map { it.asString }
        assertEquals(listOf("Your sign-in is no longer valid: sign in again to use your private space.", "Your private space cannot be reached: timeout"), unread)
        cli.spacesData(ask = true)
        val github = cli.beginLogin()
        assertEquals("ABCD-1234", github.text)
        assertTrue(github.workToo)
        val stop = CompletableFuture<Unit>()
        cli.finishLogin(stop)
        assertSame(stop, waited)
        cli.logout("agenteca")
        // The site of a company: the second step takes the address that the first one found.
        val company = cli.beginLogin("agenteca.acme.example")
        assertEquals("https://agenteca.acme.example/activate", company.url)
        cli.finishLogin(stop, company.server)
        // What a person typed is never read as an option.
        cli.beginLogin("--json")
        val work = cli.beginLogin(work = true)
        assertEquals("https://agenteca.org/activate", work.url)
        assertFalse(work.workToo)
        assertEquals(
            listOf("spaces --known", "spaces", "login --begin", "login --finish", "logout --registry agenteca",
                "login --begin agenteca.acme.example", "login --finish https://agenteca.acme.example", "login --begin https://--json",
                "login --begin --work"),
            calls.map { it.drop(1).dropLast(1).joinToString(" ") },
        )
    }

    @Test
    fun `tells what an applied plan wrote, and nothing of a plan that is only shown`() {
        val told = mutableListOf<Set<String>>()
        val queue = ArrayDeque(listOf("plan-add", "applied-add", "applied-add", "error-no-target"))
        val cli = AhubCli({ listOf("ahub") }, "/projet", { _, _ -> fixture(queue.removeFirst()) }) { told += it.topNames() }
        cli.planData(ChangeKind.ADD, listOf("./pkg"), emptyList(), emptyList())
        assertTrue(told.isEmpty())
        cli.applyData(ChangeKind.ADD, listOf("./pkg"), "sha256-x", emptyList(), emptyList())
        cli.apply(ChangeKind.ADD, listOf("./pkg"), "sha256-x")
        assertEquals(List(2) { setOf(".claude", ".mcp.json") }, told)
        assertThrows(AhubException::class.java) { cli.apply(ChangeKind.ADD, listOf("./pkg"), "sha256-x") }
        assertEquals(2, told.size)
    }

    @Test
    fun `passes on the ahub error with its code`() {
        val e = assertThrows(AhubException::class.java) { cli("error-no-target").plan(ChangeKind.ADD, listOf("./pkg")) }
        assertEquals("NO_TARGET", e.code)
    }
}
