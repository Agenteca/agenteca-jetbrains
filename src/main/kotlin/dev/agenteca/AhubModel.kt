package dev.agenteca

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/*
 * Lecture du contrat « ahub --json » (schéma : agenteca-cli/schemas/cli-output.v1.schema.json).
 * Ce fichier ne dépend pas de la plateforme IntelliJ : il se teste seul.
 */

const val SUPPORTED_SCHEMA_MAJOR = "1"

class AhubException(val code: String, message: String) : Exception(message)

data class Envelope(val command: String, val ok: Boolean, val data: JsonObject?, val warnings: List<String>, val errorCode: String?, val errorMessage: String?)

data class PackageRow(val ref: String, val name: String, val detail: String, val tooltip: String)

data class PlanFile(val path: String, val action: String)
data class PlanConfig(val path: String, val action: String, val changes: List<String>)
data class PlanExecutable(val kind: String, val target: String, val name: String, val detail: String, val command: String)
data class PlanFinding(val severity: String, val ruleId: String, val path: String, val line: Int, val message: String)

data class Plan(
    val planHash: String,
    val scope: String,
    val targets: List<String>,
    val packages: List<String>,
    val removedPackages: List<String>,
    val files: List<PlanFile>,
    val removals: List<PlanFile>,
    val configs: List<PlanConfig>,
    val executables: List<PlanExecutable>,
    val findings: List<PlanFinding>,
    val scanBlocked: Boolean,
    val critical: Int,
    val warning: Int,
    val conflicts: List<String>,
    val hasChanges: Boolean,
    val written: Int,
    val removed: Int,
)

private fun JsonObject.str(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString
private fun JsonObject.bool(key: String): Boolean = get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
private fun JsonObject.int(key: String): Int = get(key)?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
private fun JsonObject.arr(key: String): JsonArray = get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
private fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
private fun JsonArray.objects(): List<JsonObject> = filter(JsonElement::isJsonObject).map { it.asJsonObject }
private fun JsonArray.strings(): List<String> = filter(JsonElement::isJsonPrimitive).map { it.asString }

object AhubJson {
    /** Analyse la sortie standard de « ahub … --json ». */
    fun parseEnvelope(stdout: String): Envelope {
        val root = try {
            JsonParser.parseString(stdout).takeIf { it.isJsonObject }?.asJsonObject
        } catch (e: Exception) {
            null
        } ?: throw AhubException("AHUB_OUTPUT", "Sortie de ahub illisible.")
        val schema = root.str("schemaVersion") ?: throw AhubException("AHUB_OUTPUT", "Sortie de ahub inattendue : enveloppe absente.")
        if (schema.substringBefore('.') != SUPPORTED_SCHEMA_MAJOR) {
            throw AhubException("AHUB_VERSION", "Version de contrat incompatible : ahub parle $schema, ce plugin $SUPPORTED_SCHEMA_MAJOR.x. Mettez à jour ahub ou le plugin.")
        }
        val error = root.obj("error")
        return Envelope(
            command = root.str("command") ?: "",
            ok = root.bool("ok"),
            data = root.obj("data"),
            warnings = root.arr("warnings").objects().mapNotNull { it.str("message") },
            errorCode = error?.str("code"),
            errorMessage = error?.str("message"),
        )
    }

    /** Données d'une enveloppe réussie, ou exception portant le code d'erreur de ahub. */
    fun dataOrThrow(envelope: Envelope): JsonObject {
        if (!envelope.ok || envelope.data == null) throw AhubException(envelope.errorCode ?: "INTERNAL", envelope.errorMessage ?: "Erreur inconnue.")
        return envelope.data
    }

    fun installed(data: JsonObject): List<PackageRow> = data.arr("packages").objects().filter { it.bool("direct") }.map { p ->
        val identity = p.str("identity") ?: ""
        val version = p.str("resolvedTag") ?: p.str("version") ?: p.str("commit")?.take(7) ?: ""
        val tools = p.arr("targets").strings().joinToString(", ")
        PackageRow(
            ref = if (p.str("source") == "local") identity.removePrefix("local:") else identity,
            name = p.str("name") ?: identity,
            detail = listOf(version, tools).filter(String::isNotEmpty).joinToString(" · "),
            tooltip = identity,
        )
    }

    fun outdated(data: JsonObject): List<PackageRow> = data.arr("packages").objects().filter { it.bool("outdated") }.map { p ->
        PackageRow(
            ref = p.str("identity") ?: "",
            name = p.str("name") ?: "",
            detail = "${p.str("current")} → ${p.str("wanted")}",
            tooltip = "Dernière version : ${p.str("latest")}",
        )
    }

    fun catalog(data: JsonObject): List<PackageRow> = data.arr("results").objects().map { r ->
        val name = r.str("name") ?: ""
        PackageRow(
            ref = "$name@${r.str("registry")}",
            name = name,
            detail = listOfNotNull(r.str("version"), r.arr("tools").strings().joinToString(", ").ifEmpty { null }).joinToString(" · "),
            tooltip = r.str("description") ?: "Pas de description.",
        )
    }

    fun plan(data: JsonObject): Plan {
        val files = data.arr("files").objects().map { PlanFile(it.str("path") ?: "", it.str("action") ?: "") }.filter { it.action != "unchanged" }
        val removals = data.arr("removals").objects().map { PlanFile(it.str("path") ?: "", it.str("action") ?: "") }.filter { it.action != "missing" }
        val configs = data.arr("configFiles").objects().map { PlanConfig(it.str("path") ?: "", it.str("action") ?: "", it.arr("changes").strings()) }.filter { it.action != "unchanged" }
        val packages = data.arr("packages").objects().filter { it.str("change") != "unchanged" }.map {
            "${if (it.str("change") == "added") "+" else "~"} ${it.str("name")} ${it.str("resolvedTag") ?: it.str("version") ?: ""}  (${it.str("identity")})"
        }
        val removed = data.arr("removedPackages").strings()
        val scan = data.obj("scan") ?: JsonObject()
        val summary = scan.obj("summary") ?: JsonObject()
        val result = data.obj("result")
        return Plan(
            planHash = data.str("planHash") ?: "",
            scope = data.str("scope") ?: "project",
            targets = data.arr("targets").strings(),
            packages = packages,
            removedPackages = removed,
            files = files,
            removals = removals,
            configs = configs,
            executables = data.arr("executables").objects().map {
                PlanExecutable(it.str("kind") ?: "", it.str("target") ?: "", it.str("name") ?: "", it.str("detail") ?: "", it.str("command") ?: "")
            },
            findings = scan.arr("findings").objects().map {
                PlanFinding(it.str("severity") ?: "", it.str("ruleId") ?: "", it.str("path") ?: "", it.int("line"), it.str("message") ?: "")
            },
            scanBlocked = scan.bool("blocked"),
            critical = summary.int("critical"),
            warning = summary.int("warning"),
            conflicts = data.arr("conflicts").objects().filter { it.str("reason") != "merge" }.mapNotNull { it.str("path") },
            hasChanges = packages.isNotEmpty() || removed.isNotEmpty() || files.isNotEmpty() || removals.isNotEmpty() || configs.isNotEmpty(),
            written = result?.arr("written")?.size() ?: 0,
            removed = result?.arr("removed")?.size() ?: 0,
        )
    }

    /** Fiche d'un paquet en texte brut : son contenu, avant de l'installer. */
    fun packageText(data: JsonObject): String {
        val lines = mutableListOf<String>()
        lines += "${data.str("name")} ${data.str("version") ?: ""}".trim()
        data.str("description")?.let { lines += it }
        lines += "Source : ${data.str("dep")}"
        data.str("license")?.let { lines += "Licence : $it" }
        val contents = data.obj("contents") ?: JsonObject()
        lines += ""
        lines += "CE QUE CE PAQUET INSTALLE"
        for ((key, label) in listOf("skills" to "Skills", "agents" to "Agents", "commands" to "Commandes", "instructions" to "Instructions", "hooks" to "Hooks (commandes lancées automatiquement)")) {
            val items = contents.arr(key).strings()
            if (items.isNotEmpty()) lines += "  $label : ${items.joinToString(", ")}"
        }
        for (m in data.arr("mcpServers").objects()) {
            val command = m.str("command")?.let { c -> (listOf(c) + m.arr("args").strings()).joinToString(" ") } ?: m.str("url") ?: ""
            lines += "  Serveur MCP ${m.str("name")} : $command"
        }
        val scan = data.obj("scan") ?: JsonObject()
        lines += ""
        val findings = scan.arr("findings").objects()
        lines += if (findings.isEmpty()) "CONTRÔLE DE SÉCURITÉ : rien à signaler" else if (scan.bool("blocked")) "CONTRÔLE DE SÉCURITÉ : PROBLÈME CRITIQUE — installation refusée par défaut" else "CONTRÔLE DE SÉCURITÉ : ${findings.size} point(s) à vérifier"
        for (f in findings) lines += "  [${f.str("severity")}] ${f.str("ruleId")} ${f.str("path")}:${f.int("line")} — ${f.str("message")}"
        for (f in data.arr("files").objects()) {
            lines += ""
            lines += "──────── ${f.str("path")} (${f.int("size")} octets)"
            lines += f.str("text") ?: "(fichier binaire, non affiché)"
        }
        return lines.joinToString("\n")
    }
}

object PlanText {
    private val sign = mapOf("create" to "+", "update" to "~", "conflict" to "!", "remove" to "-")

    /** Plan en texte brut, montré avant toute écriture. */
    fun full(plan: Plan): String {
        val lines = mutableListOf("Portée : ${if (plan.scope == "user") "utilisateur" else "projet"} — outils : ${plan.targets.joinToString(", ")}")
        if (plan.packages.isNotEmpty() || plan.removedPackages.isNotEmpty()) {
            lines += listOf("", "PAQUETS") + plan.packages.map { "  $it" } + plan.removedPackages.map { "  - $it" }
        }
        if (plan.files.isNotEmpty()) {
            lines += listOf("", "FICHIERS ÉCRITS (${plan.files.size})")
            lines += plan.files.map { "  ${sign[it.action] ?: "?"} ${it.path}${if (it.action == "conflict") "   ← modifié à la main ou non géré" else ""}" }
        }
        if (plan.removals.isNotEmpty()) {
            lines += listOf("", "FICHIERS RETIRÉS (${plan.removals.size})")
            lines += plan.removals.map { "  ${if (it.action == "conflict") "!" else "-"} ${it.path}${if (it.action == "conflict") "   ← modifié à la main" else ""}" }
        }
        if (plan.configs.isNotEmpty()) {
            lines += listOf("", "FICHIERS DE CONFIGURATION MODIFIÉS (seules ces entrées changent)")
            lines += plan.configs.map { "  ${it.path} : ${it.changes.joinToString(", ")}" }
        }
        if (plan.executables.isNotEmpty()) {
            lines += listOf("", "ÉLÉMENTS EXÉCUTABLES — des commandes seront lancées sur cette machine")
            lines += plan.executables.map { "  ${if (it.kind == "hook") "hook" else "serveur MCP"} ${it.name} [${it.target}, ${it.detail}] : ${it.command}" }
        }
        lines += listOf("", "SCAN DE SÉCURITÉ : ${plan.critical} critique(s), ${plan.warning} avertissement(s)")
        lines += plan.findings.map { "  [${it.severity}] ${it.ruleId} ${it.path}:${it.line} — ${it.message}" }
        return lines.joinToString("\n")
    }
}
