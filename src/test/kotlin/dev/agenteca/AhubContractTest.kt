package dev.agenteca

import com.google.gson.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The files of src/test/resources/fixtures are real outputs of "ahub --json"
 * (CLI 0.1.0, contract 1.0): these tests check that the plugin reads that contract correctly.
 */
class AhubContractTest {
    private fun fixture(name: String): String = javaClass.getResource("/fixtures/$name.json")!!.readText()
    private fun data(name: String) = AhubJson.dataOrThrow(AhubJson.parseEnvelope(fixture(name)))

    @Test
    fun `reads the envelope and the version`() {
        val envelope = AhubJson.parseEnvelope(fixture("version"))
        assertTrue(envelope.ok)
        assertEquals("version", envelope.command)
        assertNull(envelope.errorCode)
        assertEquals("0.1.0", envelope.data!!.get("version").asString)
    }

    @Test
    fun `keeps the notices of ahub apart from its warnings`() {
        val envelope = AhubJson.parseEnvelope(
            """{"schemaVersion":"1.0","command":"add","ok":true,"data":{},"error":null,"warnings":[
              {"code":"INSTALL_COUNT_NOTICE","message":"Agenteca counts installs anonymously."},
              {"code":"RENAMED_NOTICE","message":"renamed"},
              {"code":"CONFIG_ENTRY_SKIPPED","message":"skipped"}
            ]}""",
        )
        assertEquals(listOf("Agenteca counts installs anonymously.", "renamed", "skipped"), envelope.warnings)
        // Only this one comes with a way to turn the counts off.
        assertEquals(listOf("Agenteca counts installs anonymously."), envelope.notices)
    }

    @Test
    fun `an error carries the notices of ahub, which says them once`() {
        val envelope = AhubJson.parseEnvelope(
            """{"schemaVersion":"1.0","command":"add","ok":false,"data":null,"error":{"code":"RESOLUTION_FAILED","message":"no"},
              "warnings":[{"code":"INSTALL_COUNT_NOTICE","message":"Agenteca counts anonymously."}]}""",
        )
        val error = assertThrows(AhubException::class.java) { AhubJson.dataOrThrow(envelope) }
        assertEquals("RESOLUTION_FAILED", error.code)
        assertEquals(listOf("Agenteca counts anonymously."), error.notices)
    }

    @Test
    fun `refuses unreadable output or a contract of another major version`() {
        assertEquals("AHUB_OUTPUT", assertThrows(AhubException::class.java) { AhubJson.parseEnvelope("pas du json") }.code)
        assertEquals("AHUB_OUTPUT", assertThrows(AhubException::class.java) { AhubJson.parseEnvelope("[]") }.code)
        val future = fixture("version").replace("\"schemaVersion\": \"1.0\"", "\"schemaVersion\": \"2.0\"")
        assertEquals("AHUB_VERSION", assertThrows(AhubException::class.java) { AhubJson.parseEnvelope(future) }.code)
        // A more recent minor version stays readable.
        assertTrue(AhubJson.parseEnvelope(fixture("version").replace("\"schemaVersion\": \"1.0\"", "\"schemaVersion\": \"1.7\"")).ok)
    }

    @Test
    fun `passes on the ahub error code`() {
        val e = assertThrows(AhubException::class.java) { data("error-no-target") }
        assertEquals("NO_TARGET", e.code)
        assertTrue(e.message!!.contains("--tool"))
    }

    @Test
    fun `lists installed packages, packages to update and catalog packages`() {
        assertTrue(AhubJson.installed(data("list-empty")).isEmpty())
        val installed = AhubJson.installed(data("list"))
        assertEquals(listOf("demo-pack"), installed.map { it.name })
        assertEquals("./pkg", installed.single().ref)
        assertEquals("1.0.0 · claude", installed.single().detail)
        assertTrue(AhubJson.outdated(data("outdated")).isEmpty())
        val catalog = AhubJson.catalog(data("search"))
        assertEquals("demo-pack@tests", catalog.single().ref)
        assertEquals("v1.0.0 · claude, cursor", catalog.single().detail)
        assertEquals("Paquet de démonstration", catalog.single().tooltip)
    }

    @Test
    fun `a plan names the tools it is for, not every tool of the project`() {
        val several = data("plan-add").apply { getAsJsonArray("targets").add("codex") }
        assertEquals(listOf("claude", "codex"), AhubJson.plan(several).targets) // An older ahub does not say it.
        several.add("appliesTo", com.google.gson.JsonArray().apply { add("claude") })
        assertEquals(listOf("claude"), AhubJson.plan(several).targets)
    }

    @Test
    fun `reads a complete installation plan`() {
        val plan = AhubJson.plan(data("plan-add"))
        assertTrue(plan.planHash.matches(Regex("[0-9a-f]{64}")))
        assertEquals(listOf("claude"), plan.targets)
        assertTrue(plan.hasChanges)
        assertFalse(plan.scanBlocked)
        assertEquals(listOf(".claude/skills/hello/SKILL.md"), plan.files.map { it.path })
        assertEquals(listOf(".claude/settings.json", ".mcp.json"), plan.configs.map { it.path })
        assertEquals(listOf("hook", "mcp"), plan.executables.map { it.kind })
        assertEquals("npx -y @example/tracker", plan.executables.last().command)
        assertTrue(plan.conflicts.isEmpty())

        val text = PlanText.full(plan)
        assertTrue(text.contains("+ demo-pack 1.0.0"))
        assertTrue(text.contains("+ .claude/skills/hello/SKILL.md"))
        assertTrue(text.contains(".mcp.json: + mcpServers.tracker"))
        assertTrue(text.contains("hook notify [claude, Stop]: echo fin"))
        assertTrue(text.contains("MCP server tracker [claude, stdio]: npx -y @example/tracker"))
        assertTrue(text.contains("SECURITY: our check found nothing suspicious"))
    }

    @Test
    fun `a plan leaves out the programs and services that were already there`() {
        val data = data("plan-add")
        data.getAsJsonArray("executables").last().asJsonObject.addProperty("alreadyInstalled", true)
        val plan = AhubJson.plan(data)
        assertEquals(listOf("notify"), plan.executables.map { it.name })
        assertFalse(PlanText.full(plan).contains("MCP server tracker"))
    }

    @Test
    fun `recognises a plan blocked by the scan`() {
        val plan = AhubJson.plan(data("plan-blocked"))
        assertTrue(plan.scanBlocked)
        assertEquals(1, plan.critical)
        assertEquals("AHUB-U001", plan.findings.single().ruleId)
        assertTrue(PlanText.full(plan).contains("SECURITY: we found a serious problem"))
    }

    @Test
    fun `recognises a file edited by hand`() {
        val plan = AhubJson.plan(data("plan-remove-conflict"))
        assertEquals(listOf(".claude/skills/hello/SKILL.md"), plan.conflicts)
        assertTrue(PlanText.full(plan).contains("! .claude/skills/hello/SKILL.md   ← edited by hand"))
        // An ahub older than 0.11 does not give the names of what it removes.
        assertTrue(PlanText.full(plan).contains("  - local:./pkg"))
        val named = data("plan-remove-conflict").apply { add("removedNames", JsonArray().apply { add("hello") }) }
        assertTrue(PlanText.full(AhubJson.plan(named)).contains("  - hello  (local:./pkg)"))
    }

    @Test
    fun `reads the result of an application`() {
        val done = AhubJson.plan(data("applied-add"))
        assertEquals(3, done.written)
        assertEquals(0, done.removed)
    }

    @Test
    fun `presents the content of a package as plain text`() {
        val text = AhubJson.packageText(data("info"))
        assertTrue(text.startsWith("demo-pack 1.0.0"))
        assertTrue(text.contains("Skills: hello"))
        assertTrue(text.contains("Hooks (commands run automatically): notify"))
        assertTrue(text.contains("MCP server tracker: npx -y @example/tracker"))
        assertTrue(text.contains("SECURITY: our check found nothing suspicious"))
        assertTrue(text.contains("Bonjour."))
    }

    @Test
    fun `says first why an extension is refused`() {
        val finding = { severity: String -> """{"severity":"$severity","ruleId":"X","path":"a.md","line":1,"message":"$severity"}""" }
        val scan = """{"blocked":true,"summary":{"critical":1,"warning":1,"info":1},"findings":[${listOf("info", "warning", "critical").joinToString(",", transform = finding)}]}"""
        val json = com.google.gson.JsonParser.parseString(scan).asJsonObject
        assertEquals(listOf("critical", "warning", "info"), gravestFirst(json).map { it.get("severity").asString })
    }
}
