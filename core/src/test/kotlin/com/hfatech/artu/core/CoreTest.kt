package com.hfatech.artu.core

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JUnit entry point used by Gradle (./gradlew :core:test). Each suite is one JUnit test; a failing case names itself
 * in the message. The same cases also run without JUnit through core/src/localRunner (see scripts/run-core-tests.sh).
 */
class CoreTest {
    private fun run(suite: Suite) {
        val (_, failed, lines) = Runner.run(listOf(suite)) { }
        assertTrue(lines.joinToString("\n"), failed == 0)
    }

    @Test fun json() = run(TextSuites.json)
    @Test fun languages() = run(TextSuites.lang)
    @Test fun instantCommands() = run(TextSuites.intents)
    @Test fun smartRouting() = run(TextSuites.speed)
    @Test fun selfCheck() = run(TextSuites.verify)
    @Test fun tokenMeter() = run(TextSuites.usage)
    @Test fun settingsAndKernel() = run(TextSuites.misc)
    @Test fun officeFiles() = run(FileSuites.office)
    @Test fun pdfText() = run(FileSuites.pdfText)
    @Test fun gifEncoder() = run(FileSuites.gif)
    @Test fun zipAndTidy() = run(FileSuites.zipTidy)
    @Test fun undoTrashAndFileTools() = run(FileSuites.undo)
    @Test fun signaturesAndSkills() = run(AgentSuites.signatures)
    @Test fun brainFormats() = run(AgentSuites.adapters)
    @Test fun agentLoop() = run(AgentSuites.agent)
    @Test fun websiteProtocol() = run(AgentSuites.website)
    @Test fun memoryStores() = run(AgentSuites.stores)
}
