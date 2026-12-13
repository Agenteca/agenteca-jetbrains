package dev.agenteca

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncludedAhubTest {
    @Test
    fun `runs the included ahub with Node unless a command is set`() {
        assertEquals(listOf("/usr/bin/node", "/sys/ahub.cjs"), ahubCommand("", { "/usr/bin/node" }) { "/sys/ahub.cjs" })
        assertEquals(listOf("/opt/ahub"), ahubCommand("  /opt/ahub ", { error("Node is not needed") }) { error("nor the script") })
    }

    @Test
    fun `looks for Node where it is usually installed`() {
        val home = "/home/ana"
        val dirs = mapOf("$home/.nvm/versions/node" to listOf("v18.20.4", "v22.11.0", "v20.18.1"))
        val unix = NodeLocator.candidates(home, emptyMap(), windows = false) { dirs[it] ?: emptyList() }
        assertTrue("/opt/homebrew/bin/node" in unix)
        assertTrue("$home/.volta/bin/node" in unix)
        // The most recent version of nvm comes first.
        assertEquals(
            listOf("v22.11.0", "v20.18.1", "v18.20.4").map { "$home/.nvm/versions/node/$it/bin/node" },
            unix.filter { "/.nvm/" in it },
        )
        val windows = NodeLocator.candidates("C:\\Users\\ana", mapOf("ProgramFiles" to "C:\\Program Files"), windows = true) { emptyList() }
        assertTrue("C:\\Program Files\\nodejs\\node.exe" in windows)
    }

    @Test
    fun `reads the major version of Node`() {
        assertEquals(22, NodeLocator.major("v22.11.0\n"))
        assertEquals(20, NodeLocator.major("20.1.0"))
        assertNull(NodeLocator.major("node: command not found"))
    }

    @Test
    fun `looks for Node in each folder of the PATH`() {
        assertEquals(listOf("/usr/local/bin/node", "/home/ana/bin/node"), NodeLocator.inPath("/usr/local/bin::/home/ana/bin", windows = false))
        val windows = NodeLocator.inPath("C:\\nodejs;C:\\tools", windows = true)
        assertEquals(2, windows.size)
        assertTrue(windows.all { it.endsWith("node.exe") })
        assertEquals(emptyList<String>(), NodeLocator.inPath(null, windows = false))
    }
}
