package io.github.HyperTune.compose.backend

import io.github.HyperTune.compose.startup.ShellResult
import io.github.HyperTune.compose.startup.ShellRunner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityRepositoryTest {
    @Test
    fun scansRootReadableConfigAndProducesFingerprint() = runBlocking {
        val xml = """<?xml version="1.0"?><device_data><virtual-bass-mode value="4"/></device_data>"""
        val shell = FakeShell(mapOf("/vendor/etc/dax-default.xml" to xml))
        val result = CapabilityRepository(shell).scan(listOf("/vendor/etc/dax-default.xml"))

        assertTrue(result.snapshot.rootAvailable)
        assertTrue(result.snapshot.dolbyEnvironmentFound)
        assertEquals(CapabilityStatus.AVAILABLE, result.snapshot.parameters.getValue("virtual-bass-mode").status)
        assertNotNull(result.snapshot.configFiles.single().fingerprint)
        assertEquals(xml, result.xmlByPath["/vendor/etc/dax-default.xml"])
    }

    @Test
    fun rootUnavailableDoesNotAttemptConfigReads() = runBlocking {
        val shell = FakeShell(emptyMap(), root = false)
        val result = CapabilityRepository(shell).scan(listOf("/vendor/etc/dax-default.xml"))

        assertFalse(result.snapshot.rootAvailable)
        assertEquals(CapabilityStatus.UNKNOWN, result.snapshot.parameters.getValue("virtual-bass-mode").status)
        assertTrue(result.xmlByPath.isEmpty())
        assertEquals(1, shell.calls)
    }

    @Test
    fun unreadableFileIsNotMisreportedAsUnsupported() = runBlocking {
        val shell = FakeShell(emptyMap())
        val result = CapabilityRepository(shell).scan(listOf("/vendor/etc/missing.xml"))

        assertEquals(CapabilityStatus.READ_FAILED, result.snapshot.parameters.getValue("virtual-bass-mode").status)
        assertTrue(result.snapshot.diagnostics.any { it.code == "READ_FAILED" })
    }

    private class FakeShell(
        private val files: Map<String, String>,
        private val root: Boolean = true,
    ) : ShellRunner {
        var calls: Int = 0
            private set

        override fun run(command: String, timeoutMillis: Long): ShellResult {
            calls++
            if (command == "id -u") return if (root) ShellResult(stdout = "0\n", exitCode = 0) else ShellResult(stdout = "2000\n", exitCode = 0)
            val path = files.keys.firstOrNull { command.contains("'${it}'") }
                ?: return ShellResult(stderr = "not found", exitCode = 1)
            return ShellResult(stdout = files.getValue(path), exitCode = 0)
        }
    }
}
