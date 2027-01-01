package dev.agenteca

import com.intellij.ide.util.DelegatingProgressIndicator
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.NioFiles
import com.intellij.util.io.Decompressor
import com.intellij.util.io.HttpRequests
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties

/**
 * Node.js for the person who has none and asks for it: one version of nodejs.org, whose files are
 * known here in advance (resource `/node/node.properties`). It stays in the folder shared by the
 * JetBrains IDEs, changes nothing else on the computer, and only Agenteca uses it.
 */
object NodeDownload {
    class Archive(val name: String, val sha256: String)

    private val pinned: Properties by lazy {
        Properties().apply { checkNotNull(NodeDownload::class.java.getResourceAsStream("/node/node.properties")).use(::load) }
    }
    val version: String get() = pinned.getProperty("version")

    /** Size of the largest archive, rounded: what the person is told before the download. */
    val megabytes: String get() = pinned.getProperty("megabytes")

    /** The name nodejs.org gives to a computer, or null when it has nothing for it. */
    fun platform(os: String, arch: String): String? {
        val system = when {
            os.startsWith("Windows", ignoreCase = true) -> "win"
            os.startsWith("Mac", ignoreCase = true) -> "darwin"
            os.startsWith("Linux", ignoreCase = true) -> "linux"
            else -> return null
        }
        val cpu = when (arch.lowercase()) {
            "amd64", "x86_64", "x64" -> "x64"
            "aarch64", "arm64" -> "arm64"
            else -> return null
        }
        return "$system-$cpu"
    }

    fun archive(platform: String?): Archive? =
        platform?.let(pinned::getProperty)?.split(' ')?.let { (name, sha256) -> Archive(name, sha256) }

    /** What this computer can download. */
    val available: Archive? by lazy { archive(platform(System.getProperty("os.name"), System.getProperty("os.arch"))) }

    private fun folder(): Path = PathManager.getCommonDataPath().resolve("agenteca").resolve("node")

    /** The most recent Node.js downloaded before, if any. */
    fun installed(root: Path = folder()): String? {
        if (!Files.isDirectory(root)) return null
        val versions = Files.list(root).use { all -> all.filter { it.fileName.toString().startsWith("v") }.toList() }
        return versions.sortedByDescending { NodeLocator.versionKey(it.fileName.toString()) }
            .flatMap { listOf(it.resolve("node"), it.resolve("node.exe")) }
            .firstOrNull(Files::isExecutable)?.toString()
    }

    private fun failure(reason: String) = AhubException("AHUB_NODE_DOWNLOAD", Texts.t("error.nodeDownload", reason))

    /** Downloads, checks, then keeps the program and its licence only. Nothing is left behind when it fails. */
    fun fetch(archive: Archive, root: Path = folder(), indicator: ProgressIndicator? = null, base: String = pinned.getProperty("base")): String {
        Files.createDirectories(root)
        val work = Files.createTempDirectory(root, ".part-")
        try {
            val file = work.resolve(archive.name)
            try {
                HttpRequests.request(base + archive.name).connect { it.saveToFile(file, indicator) }
            } catch (e: IOException) {
                throw failure(Texts.t("error.nodeNetwork"))
            }
            if (sha256(file) != archive.sha256) throw failure(Texts.t("error.nodeChecksum"))
            val windows = archive.name.endsWith(".zip")
            val inside = archive.name.removeSuffix(".zip").removeSuffix(".tar.gz")
            val program = if (windows) "$inside/node.exe" else "$inside/bin/node"
            val licence = "$inside/LICENSE"
            val out = work.resolve("out")
            val target = root.resolve("v$version")
            val node = target.resolve(if (windows) "node.exe" else "node")
            try {
                (if (windows) Decompressor.Zip(file) else Decompressor.Tar(file)).filter { it == program || it == licence }.extract(out)
                Files.createDirectories(target)
                Files.move(out.resolve(licence), target.resolve("LICENSE"), StandardCopyOption.REPLACE_EXISTING)
                if (!windows) NioFiles.setExecutable(out.resolve(program))
                Files.move(out.resolve(program), node, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: IOException) {
                throw failure(Texts.t("error.nodeWrite"))
            }
            if (!NodeLocator.runs(node.toString())) {
                NioFiles.deleteRecursively(target)
                throw failure(Texts.t("error.nodeRun"))
            }
            return node.toString()
        } finally {
            runCatching { NioFiles.deleteRecursively(work) }
        }
    }

    private fun sha256(file: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** With the progress of the IDE, where it can be stopped. [progress] gets a percentage, [done] the failure, if any. */
    fun inBackground(project: Project, progress: (Int) -> Unit, done: (Throwable?) -> Unit) {
        val archive = available ?: return
        ProgressManager.getInstance().run(object : Task.Backgroundable(project, Texts.t("node.task"), true) {
            override fun run(indicator: ProgressIndicator) {
                indicator.isIndeterminate = false
                var last = -1
                fetch(archive, indicator = object : DelegatingProgressIndicator(indicator) {
                    override fun setFraction(fraction: Double) {
                        super.setFraction(fraction)
                        val percent = (fraction * 100).toInt()
                        if (percent != last) {
                            last = percent
                            progress(percent)
                        }
                    }
                })
            }

            override fun onSuccess() = end(null)
            override fun onCancel() = end(null)
            override fun onThrowable(error: Throwable) = end(error)

            private fun end(failure: Throwable?) {
                if (!project.isDisposed) done(failure)
            }
        })
    }
}
