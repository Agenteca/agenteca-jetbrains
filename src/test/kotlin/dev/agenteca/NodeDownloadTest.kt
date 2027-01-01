package dev.agenteca

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class NodeDownloadTest {
    @Test
    fun `names the computer as nodejs org does`() {
        assertEquals("win-x64", NodeDownload.platform("Windows 11", "amd64"))
        assertEquals("darwin-arm64", NodeDownload.platform("Mac OS X", "aarch64"))
        assertEquals("darwin-x64", NodeDownload.platform("Mac OS X", "x86_64"))
        assertEquals("linux-x64", NodeDownload.platform("Linux", "amd64"))
        assertNull(NodeDownload.platform("FreeBSD", "amd64"))
        assertNull(NodeDownload.platform("Linux", "riscv64"))
        assertNull(NodeDownload.archive(null))
    }

    @Test
    fun `knows one exact file for each computer`() {
        assertTrue(NodeLocator.major(NodeDownload.version)!! >= NodeLocator.MIN_MAJOR)
        for (platform in listOf("linux-x64", "linux-arm64", "darwin-x64", "darwin-arm64", "win-x64", "win-arm64")) {
            val archive = NodeDownload.archive(platform)!!
            assertEquals("node-v${NodeDownload.version}-$platform" + if (platform.startsWith("win")) ".zip" else ".tar.gz", archive.name)
            assertTrue(Regex("[0-9a-f]{64}").matches(archive.sha256))
        }
    }

    @Test
    fun `uses the most recent Node downloaded before`() {
        val root = Files.createTempDirectory("agenteca-node")
        assertNull(NodeDownload.installed(root))
        assertNull(NodeDownload.installed(root.resolve("absent")))
        for (version in listOf("v24.9.0", "v24.24.0", "v25.0.0")) Files.createDirectories(root.resolve(version))
        // v25 was not finished: there is no program in it.
        for (version in listOf("v24.9.0", "v24.24.0")) Files.writeString(root.resolve(version).resolve("node"), "").toFile().setExecutable(true)
        assertEquals(root.resolve("v24.24.0").resolve("node").toString(), NodeDownload.installed(root))
    }
}
