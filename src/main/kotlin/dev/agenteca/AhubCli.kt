package dev.agenteca

import com.google.gson.JsonObject

/** Lance un processus et rend sa sortie standard. Abstrait pour être testé sans IDE. */
fun interface ProcessRunner {
    fun run(command: List<String>, workDir: String): String
}

enum class ChangeKind(val command: String) { ADD("add"), UPDATE("update"), REMOVE("remove") }

/**
 * Passerelle vers la CLI ahub. Aucune logique d'installation ici : le plugin
 * demande un plan, le montre, puis fait appliquer ce plan exact.
 */
class AhubCli(private val ahubPath: () -> String, private val workDir: String, private val runner: ProcessRunner) {

    private fun call(args: List<String>): Envelope = AhubJson.parseEnvelope(runner.run(listOf(ahubPath()) + args + "--json", workDir))

    private fun data(args: List<String>): JsonObject = AhubJson.dataOrThrow(call(args))

    fun version(): String = data(listOf("version")).get("version").asString

    fun installed(): List<PackageRow> = AhubJson.installed(data(listOf("list")))

    fun outdated(): List<PackageRow> = AhubJson.outdated(data(listOf("outdated")))

    fun catalog(query: String): List<PackageRow> = AhubJson.catalog(data(listOf("search") + query.split(" ").filter(String::isNotBlank)))

    fun packageText(ref: String): String = AhubJson.packageText(data(listOf("info", ref, "--files")))

    private fun changeArgs(tools: List<String>, overwrite: List<String>): List<String> =
        (if (tools.isEmpty()) emptyList() else listOf("--tool", tools.joinToString(","))) + overwrite.flatMap { listOf("--overwrite", it) }

    /** Calcule le plan. Rien n'est écrit. */
    fun plan(kind: ChangeKind, packages: List<String>, tools: List<String> = emptyList(), overwrite: List<String> = emptyList()): Plan =
        AhubJson.plan(data(listOf(kind.command) + packages + "--dry-run" + changeArgs(tools, overwrite)))

    /** Applique le plan exact que l'utilisateur vient d'approuver ; refusé si le contenu a changé depuis. */
    fun apply(kind: ChangeKind, packages: List<String>, planHash: String, tools: List<String> = emptyList(), overwrite: List<String> = emptyList()): Plan =
        AhubJson.plan(data(listOf(kind.command) + packages + listOf("--yes", "--expect-plan", planHash) + changeArgs(tools, overwrite)))
}
