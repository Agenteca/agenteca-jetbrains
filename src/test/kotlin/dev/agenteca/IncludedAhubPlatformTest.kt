package dev.agenteca

import com.google.gson.JsonParser
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessHandler
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Files

/** The ahub included in the plugin, run as the tool window runs it: Node.js of the machine, copy in the IDE's system folder. */
class IncludedAhubPlatformTest : BasePlatformTestCase() {
    fun testIncludedAhubAnswersWithTheNodeOfTheMachine() {
        val command = ahubCommand("", IncludedAhub::node) { IncludedAhub.script.toString() }
        assertTrue(Files.exists(IncludedAhub.script))
        val home = Files.createTempDirectory("agenteca-jetbrains-home")
        val line = GeneralCommandLine(command + listOf("version", "--json"))
            .withEnvironment("AHUB_HOME", home.toString())
            .withEnvironment("AHUB_DEFAULT_REGISTRY", "")
        val output = CapturingProcessHandler(line).runProcess(60_000)
        assertEquals(output.stderr, 0, output.exitCode)
        val envelope = JsonParser.parseString(output.stdout).asJsonObject
        assertTrue(envelope.get("ok").asBoolean)
        assertEquals("version", envelope.get("command").asString)
    }
}
