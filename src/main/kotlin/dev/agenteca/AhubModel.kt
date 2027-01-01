package dev.agenteca

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/*
 * Reading of the "ahub --json" contract (schema: agenteca-cli/schemas/cli-output.v1.schema.json).
 * This file does not depend on the IntelliJ platform: it is tested on its own.
 */

const val SUPPORTED_SCHEMA_MAJOR = "1"

/** `notices`: what ahub had to say to the user besides the error. */
class AhubException(val code: String, message: String, val notices: List<String> = emptyList()) : Exception(message)

/** A warning of ahub: its code, and its message in the language of the IDE. */
data class AhubWarning(val code: String, val message: String)

/** `notices`: messages meant for the user, such as the one about anonymous install counts. */
data class Envelope(
    val command: String,
    val ok: Boolean,
    val data: JsonObject?,
    val warnings: List<String>,
    val errorCode: String?,
    val errorMessage: String?,
    val notices: List<String> = emptyList(),
    val coded: List<AhubWarning> = emptyList(),
)

/** Result of an applied plan, with the notices of ahub to show to the user. */
data class Applied(val data: JsonObject, val notices: List<String>)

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
) {
    /** What the plan touches at the top of the project: `.claude`, `.mcp.json`… */
    fun topNames(): Set<String> = (files.map { it.path } + removals.map { it.path } + configs.map { it.path })
        .map { it.substringBefore('/') }.filterTo(sortedSetOf()) { it.isNotEmpty() && it != "." && it != ".." }
}

private fun JsonObject.str(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString
private fun JsonObject.bool(key: String): Boolean = get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
private fun JsonObject.int(key: String): Int = get(key)?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
private fun JsonObject.arr(key: String): JsonArray = get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
private fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
private fun JsonArray.objects(): List<JsonObject> = filter(JsonElement::isJsonObject).map { it.asJsonObject }
private fun JsonArray.strings(): List<String> = filter(JsonElement::isJsonPrimitive).map { it.asString }

private val GRAVITY = listOf("critical", "warning", "info")

/** What the check noticed, the most serious first: it is the reason when the installation is refused. */
internal fun gravestFirst(scan: JsonObject): List<JsonObject> =
    scan.arr("findings").objects().sortedBy { GRAVITY.indexOf(it.str("severity")).let { rank -> if (rank < 0) GRAVITY.size else rank } }

object AhubJson {
    /** Parses the standard output of "ahub … --json". */
    fun parseEnvelope(stdout: String): Envelope {
        val root = try {
            JsonParser.parseString(stdout).takeIf { it.isJsonObject }?.asJsonObject
        } catch (e: Exception) {
            null
        } ?: throw AhubException("AHUB_OUTPUT", Texts.t("error.output.unreadable"))
        val schema = root.str("schemaVersion") ?: throw AhubException("AHUB_OUTPUT", Texts.t("error.output.noEnvelope"))
        if (schema.substringBefore('.') != SUPPORTED_SCHEMA_MAJOR) {
            throw AhubException("AHUB_VERSION", Texts.t("error.version", schema, SUPPORTED_SCHEMA_MAJOR))
        }
        val error = root.obj("error")
        return Envelope(
            command = root.str("command") ?: "",
            ok = root.bool("ok"),
            data = root.obj("data"),
            warnings = root.arr("warnings").objects().mapNotNull { it.str("message") },
            errorCode = error?.str("code"),
            errorMessage = error?.str("message"),
            notices = root.arr("warnings").objects()
                .filter { it.str("code") == "INSTALL_COUNT_NOTICE" }
                .mapNotNull { it.str("message") },
            coded = root.arr("warnings").objects().map { AhubWarning(it.str("code") ?: "", it.str("message") ?: "") },
        )
    }

    /** Data of a successful envelope, or an exception carrying ahub's error code. */
    fun dataOrThrow(envelope: Envelope): JsonObject {
        if (!envelope.ok || envelope.data == null) {
            throw AhubException(envelope.errorCode ?: "INTERNAL", envelope.errorMessage ?: Texts.t("error.unknown"), envelope.notices)
        }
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
            tooltip = Texts.t("row.latest", p.str("latest")),
        )
    }

    fun catalog(data: JsonObject): List<PackageRow> = data.arr("results").objects().map { r ->
        val name = r.str("name") ?: ""
        val title = r.str("title")?.takeIf { it.isNotBlank() }
        PackageRow(
            ref = r.str("reference") ?: "$name@${r.str("registry")}",
            name = title ?: name,
            detail = listOfNotNull(name.takeIf { title != null }, r.str("version"), r.arr("tools").strings().joinToString(", ").ifEmpty { null }).joinToString(" · "),
            tooltip = r.str("description") ?: Texts.t("row.noDescription"),
        )
    }

    fun plan(data: JsonObject): Plan {
        val files = data.arr("files").objects().map { PlanFile(it.str("path") ?: "", it.str("action") ?: "") }.filter { it.action != "unchanged" }
        val removals = data.arr("removals").objects().map { PlanFile(it.str("path") ?: "", it.str("action") ?: "") }.filter { it.action != "missing" }
        val configs = data.arr("configFiles").objects().map { PlanConfig(it.str("path") ?: "", it.str("action") ?: "", it.arr("changes").strings()) }.filter { it.action != "unchanged" }
        val packages = data.arr("packages").objects().filter { it.str("change") != "unchanged" }.map {
            "${if (it.str("change") == "added") "+" else "~"} ${it.str("name")} ${it.str("resolvedTag") ?: it.str("version") ?: ""}  (${it.str("identity")})"
        }
        // Their names came with contract 1.8: in a private space, an identity is only a number.
        val names = data.arr("removedNames").strings()
        val removed = data.arr("removedPackages").strings().mapIndexed { i, id -> names.getOrNull(i)?.let { "$it  ($id)" } ?: id }
        val scan = data.obj("scan") ?: JsonObject()
        val summary = scan.obj("summary") ?: JsonObject()
        val result = data.obj("result")
        return Plan(
            planHash = data.str("planHash") ?: "",
            scope = data.str("scope") ?: "project",
            // The tools the change is for; an ahub older than 0.8.2 only gives those of the project.
            targets = (if (data.has("appliesTo")) data.arr("appliesTo") else data.arr("targets")).strings(),
            packages = packages,
            removedPackages = removed,
            files = files,
            removals = removals,
            configs = configs,
            // Without those of the packages already in place, which this plan does not touch.
            executables = data.arr("executables").objects().filter { !it.bool("alreadyInstalled") }.map {
                PlanExecutable(it.str("kind") ?: "", it.str("target") ?: "", it.str("name") ?: "", it.str("detail") ?: "", it.str("command") ?: "")
            },
            findings = gravestFirst(scan).map {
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
        lines += Texts.t("package.source", data.str("dep"))
        data.str("license")?.let { lines += Texts.t("package.license", it) }
        val contents = data.obj("contents") ?: JsonObject()
        lines += ""
        lines += Texts.t("package.installs")
        for ((key, label) in listOf("skills" to Texts.t("label.skills"), "agents" to Texts.t("label.agents"), "commands" to Texts.t("label.commands"), "instructions" to Texts.t("label.instructions"), "hooks" to Texts.t("label.hooks"))) {
            val items = contents.arr(key).strings()
            if (items.isNotEmpty()) lines += "  " + Texts.t("labelled", label, items.joinToString(", "))
        }
        for (m in data.arr("mcpServers").objects()) {
            val command = m.str("command")?.let { c -> (listOf(c) + m.arr("args").strings()).joinToString(" ") } ?: m.str("url") ?: ""
            lines += "  " + Texts.t("package.mcp", m.str("name"), command)
        }
        val scan = data.obj("scan") ?: JsonObject()
        lines += ""
        val findings = gravestFirst(scan)
        lines += if (findings.isEmpty()) Texts.t("scan.ok") else if (scan.bool("blocked")) Texts.t("scan.blocked") else Texts.t("scan.toCheck", findings.size)
        for (f in findings) lines += "  ${f.str("message")} (${f.str("path")}:${f.int("line")})"
        for (f in data.arr("files").objects()) {
            lines += ""
            lines += Texts.t("file.header", f.str("path"), f.int("size"))
            lines += f.str("text") ?: Texts.t("file.binary")
        }
        return lines.joinToString("\n")
    }
}

object PlanText {
    private val sign = mapOf("create" to "+", "update" to "~", "conflict" to "!", "remove" to "-")

    /** What to tell once a plan is applied: what is ready, and what to do now. No title: all the packages. */
    fun done(kind: ChangeKind, titles: List<String>): String {
        val one = titles.singleOrNull()?.let { Texts.t("done.name", it) }
        val ready = when {
            kind == ChangeKind.REMOVE -> return Texts.t("done.removed", one ?: "")
            kind == ChangeKind.UPDATE -> if (one != null) Texts.t("done.updated", one) else Texts.t("done.allUpdated")
            one != null -> Texts.t("done.installed", one)
            else -> Texts.t("done.severalInstalled", titles.size)
        }
        return "$ready ${Texts.t("done.next")}"
    }

    /** Plan as plain text, shown before anything is written. */
    fun full(plan: Plan): String {
        val lines = mutableListOf(Texts.t("plan.scope", if (plan.scope == "user") Texts.t("scope.user") else Texts.t("scope.project"), plan.targets.joinToString(", ")))
        if (plan.packages.isNotEmpty() || plan.removedPackages.isNotEmpty()) {
            lines += listOf("", Texts.t("plan.packages")) + plan.packages.map { "  $it" } + plan.removedPackages.map { "  - $it" }
        }
        if (plan.files.isNotEmpty()) {
            lines += listOf("", Texts.t("plan.files", plan.files.size))
            lines += plan.files.map { "  ${sign[it.action] ?: "?"} ${it.path}${if (it.action == "conflict") "   " + Texts.t("plan.conflictUnmanaged") else ""}" }
        }
        if (plan.removals.isNotEmpty()) {
            lines += listOf("", Texts.t("plan.removals", plan.removals.size))
            lines += plan.removals.map { "  ${if (it.action == "conflict") "!" else "-"} ${it.path}${if (it.action == "conflict") "   " + Texts.t("plan.conflictEdited") else ""}" }
        }
        if (plan.configs.isNotEmpty()) {
            lines += listOf("", Texts.t("plan.configs"))
            lines += plan.configs.map { "  ${it.path}: ${it.changes.joinToString(", ")}" }
        }
        if (plan.executables.isNotEmpty()) {
            lines += listOf("", Texts.t("plan.executables"))
            lines += plan.executables.map { "  ${if (it.kind == "hook") "hook" else Texts.t("label.mcpServer")} ${it.name} [${it.target}, ${it.detail}]: ${it.command}" }
        }
        lines += listOf("", if (plan.scanBlocked) Texts.t("scan.blocked") else if (plan.findings.isEmpty()) Texts.t("scan.ok") else Texts.t("scan.toCheck", plan.findings.size))
        lines += plan.findings.map { "  ${it.message} (${it.path}:${it.line})" }
        return lines.joinToString("\n")
    }
}
