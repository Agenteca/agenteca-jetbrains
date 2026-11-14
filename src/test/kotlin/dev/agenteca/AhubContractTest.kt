package dev.agenteca

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Les fichiers de src/test/resources/fixtures sont de vraies sorties de « ahub --json »
 * (CLI 0.1.0, contrat 1.0) : ces tests vérifient que le plugin lit bien ce contrat.
 */
class AhubContractTest {
    private fun fixture(name: String): String = javaClass.getResource("/fixtures/$name.json")!!.readText()
    private fun data(name: String) = AhubJson.dataOrThrow(AhubJson.parseEnvelope(fixture(name)))

    @Test
    fun `lit l enveloppe et la version`() {
        val envelope = AhubJson.parseEnvelope(fixture("version"))
        assertTrue(envelope.ok)
        assertEquals("version", envelope.command)
        assertNull(envelope.errorCode)
        assertEquals("0.1.0", envelope.data!!.get("version").asString)
    }

    @Test
    fun `refuse une sortie illisible ou un contrat d une autre version majeure`() {
        assertEquals("AHUB_OUTPUT", assertThrows(AhubException::class.java) { AhubJson.parseEnvelope("pas du json") }.code)
        assertEquals("AHUB_OUTPUT", assertThrows(AhubException::class.java) { AhubJson.parseEnvelope("[]") }.code)
        val future = fixture("version").replace("\"schemaVersion\": \"1.0\"", "\"schemaVersion\": \"2.0\"")
        assertEquals("AHUB_VERSION", assertThrows(AhubException::class.java) { AhubJson.parseEnvelope(future) }.code)
        // Une version mineure plus récente reste lisible.
        assertTrue(AhubJson.parseEnvelope(fixture("version").replace("\"schemaVersion\": \"1.0\"", "\"schemaVersion\": \"1.7\"")).ok)
    }

    @Test
    fun `transmet le code d erreur de ahub`() {
        val e = assertThrows(AhubException::class.java) { data("error-no-target") }
        assertEquals("NO_TARGET", e.code)
        assertTrue(e.message!!.contains("--tool"))
    }

    @Test
    fun `liste les paquets installes, a mettre a jour et du catalogue`() {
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
    fun `lit un plan d installation complet`() {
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
        assertTrue(text.contains(".mcp.json : + mcpServers.tracker"))
        assertTrue(text.contains("hook notify [claude, Stop] : echo fin"))
        assertTrue(text.contains("serveur MCP tracker [claude, stdio] : npx -y @example/tracker"))
        assertTrue(text.contains("SCAN DE SÉCURITÉ : 0 critique(s), 0 avertissement(s)"))
    }

    @Test
    fun `reconnait un plan bloque par le scan`() {
        val plan = AhubJson.plan(data("plan-blocked"))
        assertTrue(plan.scanBlocked)
        assertEquals(1, plan.critical)
        assertEquals("AHUB-U001", plan.findings.single().ruleId)
        assertTrue(PlanText.full(plan).contains("[critical] AHUB-U001"))
    }

    @Test
    fun `reconnait un fichier modifie a la main`() {
        val plan = AhubJson.plan(data("plan-remove-conflict"))
        assertEquals(listOf(".claude/skills/hello/SKILL.md"), plan.conflicts)
        assertTrue(PlanText.full(plan).contains("! .claude/skills/hello/SKILL.md   ← modifié à la main"))
    }

    @Test
    fun `lit le resultat d une application`() {
        val done = AhubJson.plan(data("applied-add"))
        assertEquals(3, done.written)
        assertEquals(0, done.removed)
    }

    @Test
    fun `presente le contenu d un paquet en texte brut`() {
        val text = AhubJson.packageText(data("info"))
        assertTrue(text.startsWith("demo-pack 1.0.0"))
        assertTrue(text.contains("Skills : hello"))
        assertTrue(text.contains("Hooks (commandes lancées automatiquement) : notify"))
        assertTrue(text.contains("Serveur MCP tracker : npx -y @example/tracker"))
        assertTrue(text.contains("CONTRÔLE DE SÉCURITÉ : rien à signaler"))
        assertTrue(text.contains("Bonjour."))
    }
}
