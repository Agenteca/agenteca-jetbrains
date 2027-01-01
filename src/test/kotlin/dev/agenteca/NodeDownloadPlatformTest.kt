package dev.agenteca

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.openapi.util.SystemInfo
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/** The download of Node.js, from a small server of this test; from nodejs.org itself with AGENTECA_REAL_NODE=1 (workflow node.yml). */
class NodeDownloadPlatformTest : BasePlatformTestCase() {
    private val name = "node-v${NodeDownload.version}-linux-x64"
    private lateinit var work: Path
    private lateinit var root: Path

    override fun setUp() {
        super.setUp()
        work = Files.createTempDirectory("agenteca-node-work")
        root = Files.createTempDirectory("agenteca-node-root")
    }

    /** An archive made like the one of nodejs.org, whose program is a short script. */
    private fun archive(script: String): ByteArray {
        val bin = Files.createDirectories(work.resolve(name).resolve("bin"))
        Files.writeString(bin.resolve("node"), script).toFile().setExecutable(true)
        Files.writeString(bin.resolve("npm"), "not kept")
        Files.writeString(work.resolve(name).resolve("LICENSE"), "MIT")
        val out = work.resolve("$name.tar.gz")
        val tar = CapturingProcessHandler(GeneralCommandLine("tar", "-czf", out.toString(), "-C", work.toString(), name)).runProcess(30_000)
        assertEquals(tar.stderr, 0, tar.exitCode)
        return Files.readAllBytes(out)
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun fetch(body: ByteArray, sha256: String = sha256(body), status: Int = 200): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { it.sendResponseHeaders(status, body.size.toLong()); it.responseBody.use { out -> out.write(body) } }
        server.start()
        try {
            return NodeDownload.fetch(NodeDownload.Archive("$name.tar.gz", sha256), root, base = "http://127.0.0.1:${server.address.port}/")
        } finally {
            server.stop(0)
        }
    }

    private fun kept() = Files.walk(root).use { all -> all.filter { it != root }.map { root.relativize(it).toString().replace('\\', '/') }.sorted().toList() }

    private fun refused(says: String, run: () -> Unit) {
        try {
            run()
        } catch (e: AhubException) {
            assertEquals("AHUB_NODE_DOWNLOAD", e.code)
            assertTrue(e.message, e.message!!.contains(says))
            assertEquals(emptyList<String>(), kept())
            return
        }
        fail("not refused: $says")
    }

    fun testKeepsTheProgramAndItsLicenceOnly() {
        if (SystemInfo.isWindows) return
        val node = fetch(archive("#!/bin/sh\necho v${NodeDownload.version}\n"))
        assertEquals(listOf("v${NodeDownload.version}", "v${NodeDownload.version}/LICENSE", "v${NodeDownload.version}/node"), kept())
        assertEquals(node, NodeDownload.installed(root))
        assertEquals("v${NodeDownload.version}", NodeLocator.version(node))
    }

    fun testRefusesWhatIsNotTheOfficialFile() {
        if (SystemInfo.isWindows) return
        val body = archive("#!/bin/sh\necho v${NodeDownload.version}\n")
        refused("not the official one") { fetch(body, NodeDownload.archive("linux-x64")!!.sha256) }
        refused("did not answer") { fetch(body, status = 404) }
        refused("does not start") { fetch(archive("#!/bin/sh\nexit 1\n")) }
    }

    fun testTheRealOneRunsTheIncludedAhub() {
        if (System.getenv("AGENTECA_REAL_NODE") != "1") return
        val node = NodeDownload.fetch(NodeDownload.available!!, root)
        assertEquals("v${NodeDownload.version}", NodeLocator.version(node))
        val line = GeneralCommandLine(node, IncludedAhub.script.toString(), "version", "--json").withEnvironment("AHUB_HOME", work.toString())
        val output = CapturingProcessHandler(line).runProcess(60_000)
        assertEquals(output.stderr, 0, output.exitCode)
        assertTrue(output.stdout, output.stdout.contains("\"ok\":true") || output.stdout.contains("\"ok\": true"))
        println("REAL NODE ${SystemInfo.OS_NAME} ${SystemInfo.OS_ARCH}: ${NodeLocator.version(node)}, ahub answers")
    }
}
