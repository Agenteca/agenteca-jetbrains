package dev.agenteca

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.util.SystemInfo
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Command that runs ahub: the one set in the settings, otherwise the copy included in the plugin,
 * run with the Node.js of the machine. Users then install nothing from npm.
 */
fun ahubCommand(customPath: String, node: () -> String, script: () -> String): List<String> {
    val custom = customPath.trim()
    return if (custom.isNotEmpty()) listOf(custom) else listOf(node(), script())
}

/** Where Node.js is usually installed, when the PATH of the IDE does not have it (an IDE started from the Dock, version managers). */
object NodeLocator {
    const val MIN_MAJOR = 20

    fun candidates(home: String, env: Map<String, String>, windows: Boolean, children: (String) -> List<String>): List<String> {
        if (windows) {
            val dirs = listOfNotNull(
                env["NVM_SYMLINK"],
                env["ProgramFiles"]?.let { "$it\\nodejs" },
                env["LOCALAPPDATA"]?.let { "$it\\Programs\\nodejs" },
                env["ProgramFiles"]?.let { "$it\\Volta" },
                "$home\\scoop\\shims",
            )
            return dirs.map { "$it\\node.exe" }
        }
        // nvm keeps one folder per version: the most recent first.
        val nvm = "$home/.nvm/versions/node"
        val nvmVersions = children(nvm).sortedWith(compareByDescending<String> { versionKey(it) }).map { "$nvm/$it/bin/node" }
        return listOf(
            "/opt/homebrew/bin/node",
            "/usr/local/bin/node",
            "/usr/bin/node",
            "/snap/bin/node",
            "$home/.volta/bin/node",
            "$home/.local/share/fnm/aliases/default/bin/node",
            "$home/Library/Application Support/fnm/aliases/default/bin/node",
            "$home/.asdf/shims/node",
            "$home/.local/share/mise/shims/node",
        ) + nvmVersions
    }

    /** Node.js in each folder of a `PATH`, in order. */
    fun inPath(path: String?, windows: Boolean): List<String> =
        path.orEmpty().split(if (windows) ';' else ':').map(String::trim).filter(String::isNotEmpty)
            .map { File(it, if (windows) "node.exe" else "node").path }

    /** `v22.11.0` → [22, 11, 0], for sorting the versions of nvm. */
    fun versionKey(name: String): Long =
        name.removePrefix("v").split('.').take(3).map { it.takeWhile(Char::isDigit).toLongOrNull() ?: 0 }
            .let { (it + listOf(0L, 0L, 0L)).take(3) }
            .fold(0L) { acc, part -> acc * 100_000 + part }

    /** Major version from the output of `node --version`, or null. */
    fun major(versionOutput: String): Int? = Regex("""^v?(\d+)\.""").find(versionOutput.trim())?.groupValues?.get(1)?.toIntOrNull()

    /** What `node --version` answers, or nothing when the program does not start. */
    fun version(node: String): String =
        runCatching { CapturingProcessHandler(GeneralCommandLine(node, "--version")).runProcess(15_000).stdout.trim() }.getOrDefault("")

    /** A Node.js that starts, and recent enough. */
    fun runs(node: String): Boolean = (major(version(node)) ?: 0) >= MIN_MAJOR
}

/** The ahub included in the plugin (resource `/ahub/ahub.cjs`) and the Node.js that runs it. */
object IncludedAhub {
    private const val RESOURCE = "/ahub/ahub.cjs"

    @Volatile private var nodeFound: String? = null

    /** Copies the included ahub out of the plugin once (the file is named after its content) and returns its path. */
    val script: Path by lazy {
        val bytes = IncludedAhub::class.java.getResourceAsStream(RESOURCE)?.use { it.readBytes() }
            ?: throw AhubException("AHUB_UNAVAILABLE", Texts.t("error.includedMissing"))
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(16)
        val dir = PathManager.getSystemDir().resolve("agenteca")
        val target = dir.resolve("ahub-$hash.cjs")
        if (!Files.exists(target)) {
            Files.createDirectories(dir)
            val partial = Files.createTempFile(dir, "ahub-", ".part")
            Files.write(partial, bytes)
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
        target
    }

    /** Node.js of the machine (20 or later), then the one downloaded on request; looked up again until one is found. */
    fun node(): String {
        nodeFound?.let { return it }
        val windows = SystemInfo.isWindows
        val home = System.getProperty("user.home")
        val children = { dir: String -> File(dir).list()?.toList() ?: emptyList() }
        val paths = NodeLocator.inPath(System.getenv("PATH"), windows) + NodeLocator.candidates(home, System.getenv(), windows, children)
        val there = paths.distinct().filter { File(it).canExecute() }
        val found = there.firstOrNull(NodeLocator::runs) ?: NodeDownload.installed()?.takeIf(NodeLocator::runs)
        if (found == null) {
            val first = there.firstOrNull() ?: throw AhubException("AHUB_NODE_MISSING", Texts.t("error.nodeMissing", NodeLocator.MIN_MAJOR))
            throw AhubException("AHUB_NODE_OLD", Texts.t("error.nodeOld", NodeLocator.version(first).ifEmpty { first }, NodeLocator.MIN_MAJOR))
        }
        nodeFound = found
        return found
    }
}
