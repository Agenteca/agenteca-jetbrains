package dev.agenteca

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** Runs a process and returns its standard output. Abstract so that it can be tested without an IDE. */
fun interface ProcessRunner {
    fun run(command: List<String>, workDir: String): String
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
class AhubCli(private val command: () -> List<String>, private val workDir: String, private val runner: ProcessRunner) {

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
    fun searchData(query: String): JsonObject = data(listOf("search") + query.split(" ").filter(String::isNotBlank))
    fun infoData(ref: String): JsonObject = data(listOf("info", ref, "--files"))
    /** The packs of the catalogs: ready-made sets of packages for a job. */
    fun packsData(): JsonObject = data(listOf("packs"))
    /** One pack, `name@registry`, with its packages. */
    fun packData(ref: String): JsonObject =
        data(listOf("packs", ref.substringBefore('@')) + ref.substringAfter('@', "").let { if (it.isEmpty()) emptyList() else listOf("--registry", it) })
    /** [pack]: the pack, `name@registry`, the packages were chosen in: it says how to install them. */
    fun planData(kind: ChangeKind, packages: List<String>, tools: List<String>, overwrite: List<String>, pack: String? = null): JsonObject =
        call(listOf(kind.command) + asked(packages, pack) + "--dry-run" + changeArgs(tools, overwrite)).let { envelope ->
            AhubJson.dataOrThrow(envelope).apply { add("notes", JsonArray().apply { envelope.notes.forEach(::add) }) }
        }
    fun applyData(kind: ChangeKind, packages: List<String>, planHash: String, tools: List<String>, overwrite: List<String>, pack: String? = null): Applied {
        val envelope = call(listOf(kind.command) + asked(packages, pack) + listOf("--yes", "--expect-plan", planHash) + changeArgs(tools, overwrite))
        return Applied(AhubJson.dataOrThrow(envelope), envelope.notices)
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
        AhubJson.plan(data(listOf(kind.command) + packages + listOf("--yes", "--expect-plan", planHash) + changeArgs(tools, overwrite)))
}
