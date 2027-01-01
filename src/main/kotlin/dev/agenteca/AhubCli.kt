package dev.agenteca

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.util.concurrent.CompletableFuture

/** Runs a process and returns its standard output. Abstract so that it can be tested without an IDE. */
fun interface ProcessRunner {
    fun run(command: List<String>, workDir: String): String

    /** For a command that waits for the user, several minutes if need be: gives up as soon as [stopped] is complete. */
    fun runUntil(command: List<String>, workDir: String, stopped: CompletableFuture<Unit>): String = run(command, workDir)
}

enum class ChangeKind(val command: String) {
    ADD("add"), UPDATE("update"), REMOVE("remove");

    /**
     * The tools to give to ahub: those the user [picked] for this action, otherwise those of the
     * settings ([preferred]) for an installation. `--tool` is the complete list of the tools of a
     * package: with an update, the settings would take the package out of the others.
     */
    fun tools(picked: List<String>?, preferred: List<String>): List<String> =
        picked ?: if (this == ADD) preferred else emptyList()
}

/**
 * Gateway to the ahub CLI. No installation logic here: the plugin
 * asks for a plan, shows it, then has that exact plan applied.
 */
class AhubCli(
    private val command: () -> List<String>,
    private val workDir: String,
    private val runner: ProcessRunner,
    /** Told of each plan once it is applied, on the thread that asked for it. */
    private val written: (Plan) -> Unit = {},
) {

    private fun call(args: List<String>): Envelope = AhubJson.parseEnvelope(runner.run(command() + args + "--json", workDir))

    private fun data(args: List<String>): JsonObject = AhubJson.dataOrThrow(call(args))

    fun version(): String = data(listOf("version")).get("version").asString

    fun installed(): List<PackageRow> = AhubJson.installed(data(listOf("list")))

    fun outdated(): List<PackageRow> = AhubJson.outdated(data(listOf("outdated")))

    fun catalog(query: String): List<PackageRow> = AhubJson.catalog(data(listOf("search") + query.split(" ").filter(String::isNotBlank)))

    fun packageText(ref: String): String = AhubJson.packageText(data(listOf("info", ref, "--files")))

    // Raw data of the contract, for the web interface (see WebModel).
    fun listData(): JsonObject = data(listOf("list"))
    fun outdatedData(): JsonObject = data(listOf("outdated"))
    /** `unread` is added to the results: why a private space of the user could not be read. */
    fun searchData(query: String): JsonObject = withUnread(call(listOf("search") + query.split(" ").filter(String::isNotBlank)))
    /** What is installed, looked at again. `unread` is added: the list of the withdrawn packages could not be read. */
    fun auditData(): JsonObject = call(listOf("audit")).let { envelope ->
        AhubJson.dataOrThrow(envelope).apply { addProperty("unread", envelope.coded.any { it.code == "WITHDRAWN_NOT_READ" }) }
    }
    fun infoData(ref: String): JsonObject = data(listOf("info", ref, "--files"))
    /** The packs of the catalogs: ready-made sets of packages for a job. */
    fun packsData(): JsonObject = data(listOf("packs"))
    /** One pack, `name@registry`, with its packages. */
    fun packData(ref: String): JsonObject =
        data(listOf("packs", ref.substringBefore('@')) + ref.substringAfter('@', "").let { if (it.isEmpty()) emptyList() else listOf("--registry", it) })
    /** [pack]: the pack, `name@registry`, the packages were chosen in: it says how to install them. */
    fun planData(kind: ChangeKind, packages: List<String>, tools: List<String>, overwrite: List<String>, pack: String? = null): JsonObject =
        call(listOf(kind.command) + asked(packages, pack) + "--dry-run" + changeArgs(tools, overwrite)).let { envelope ->
            // `held`: what a private space of the user holds back, not updated or not for one more tool.
            // `notes`: what else to know before agreeing, such as the names that change.
            fun said(codes: Set<String>) = envelope.coded.filter { it.code in codes }.map { it.message }
            with(with(AhubJson.dataOrThrow(envelope), "held", said(HELD)), "notes", said(NOTES))
        }
    fun applyData(kind: ChangeKind, packages: List<String>, planHash: String, tools: List<String>, overwrite: List<String>, pack: String? = null): Applied {
        val envelope = call(listOf(kind.command) + asked(packages, pack) + listOf("--yes", "--expect-plan", planHash) + changeArgs(tools, overwrite))
        return Applied(AhubJson.dataOrThrow(envelope).also { written(AhubJson.plan(it)) }, envelope.notices)
    }

    /** The account of the user and their private spaces. Without [ask], only the servers where there was one are asked. */
    fun spacesData(ask: Boolean = false): JsonObject = withUnread(call(if (ask) listOf("spaces") else listOf("spaces", "--known")))

    /**
     * A code to enter, and the address that [finishLogin] takes for the site of a company. [workToo]: the
     * server also signs in with a work account, Google or Microsoft.
     */
    class Code(val text: String, val url: String, val server: String?, val workToo: Boolean)

    /**
     * A code to enter on GitHub, or on the site of the company at the address [server]; [finishLogin] then
     * waits for the agreement of the user. [work]: with a Google or Microsoft account of their company.
     */
    fun beginLogin(server: String? = null, work: Boolean = false): Code {
        // What a person typed is an address, even when it looks like an option.
        val typed = server?.let { if (it.startsWith("-")) "https://$it" else it }
        val begun = data(listOf("login", "--begin") + listOfNotNull("--work".takeIf { work }, typed))
        val code = begun.getAsJsonObject("code") ?: throw AhubException("INTERNAL", Texts.t("error.unknown"))
        return Code(
            code.get("userCode").asString,
            code.get("verificationUri").asString,
            server?.let { begun.get("url").asString },
            workToo = code.get("workToo")?.asBoolean == true,
        )
    }
    fun finishLogin(stopped: CompletableFuture<Unit>, server: String? = null) {
        val args = listOf("login", "--finish") + listOfNotNull(server) + "--json"
        AhubJson.dataOrThrow(AhubJson.parseEnvelope(runner.runUntil(command() + args, workDir, stopped)))
    }
    fun logout(registry: String?) {
        data(listOf("logout") + (if (registry == null) emptyList() else listOf("--registry", registry)))
    }

    private fun with(data: JsonObject, key: String, values: List<String>) = data.apply { add(key, JsonArray().apply { values.forEach(::add) }) }

    private fun withUnread(envelope: Envelope): JsonObject {
        val data = AhubJson.dataOrThrow(envelope)
        // Said on the line of the account, with a button to sign in again.
        val said = WebModel.endedAt(data) != null
        val unread = envelope.coded.mapNotNull {
            when (it.code) {
                "SIGN_IN_EXPIRED" -> if (said) null else Texts.t("web.signInExpired")
                "SPACE_NOT_READ" -> Texts.t("web.spaceNotRead", it.message)
                else -> null
            }
        }
        return with(data, "unread", unread)
    }

    /** Turns the anonymous install counts of ahub on or off. */
    fun setInstallCount(on: Boolean) {
        data(listOf("config", "set", "install-count", if (on) "on" else "off"))
    }

    private fun asked(packages: List<String>, pack: String?): List<String> =
        if (pack == null) packages else listOf("pack:$pack", "--only", packages.joinToString(",") { it.substringBefore('@') })

    private fun changeArgs(tools: List<String>, overwrite: List<String>): List<String> =
        (if (tools.isEmpty()) emptyList() else listOf("--tool", tools.joinToString(","))) + overwrite.flatMap { listOf("--overwrite", it) }

    /** Computes the plan. Nothing is written. */
    fun plan(kind: ChangeKind, packages: List<String>, tools: List<String> = emptyList(), overwrite: List<String> = emptyList()): Plan =
        AhubJson.plan(data(listOf(kind.command) + packages + "--dry-run" + changeArgs(tools, overwrite)))

    /** Applies the exact plan that the user has just approved; refused if the content changed since. */
    fun apply(kind: ChangeKind, packages: List<String>, planHash: String, tools: List<String> = emptyList(), overwrite: List<String> = emptyList()): Plan =
        AhubJson.plan(data(listOf(kind.command) + packages + listOf("--yes", "--expect-plan", planHash) + changeArgs(tools, overwrite))).also(written)

    private companion object {
        val HELD = setOf("UPDATE_NOT_ACCEPTED", "TARGET_NOT_ACCEPTED")
        val NOTES = setOf("RENAMED_NOTICE", "PARTS_NOT_INSTALLED_NOTICE", "MCP_VALUE_NEEDED_NOTICE")
    }
}
