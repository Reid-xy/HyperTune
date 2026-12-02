package io.github.hyperisland.compose.backend

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyShellCommandsTest {
    @Test
    fun installScriptCreatesModuleDirectoryAndVerifiesByteForByte() {
        val script = DolbyShellCommands.installModule(
            sourcePath = "/data/user/0/com.hypertune.app/cache/hypertune-dax-default.xml",
            propPath = "/data/user/0/com.hypertune.app/cache/hypertune-module.prop",
            targetRelative = "system/vendor/etc/dolby/dax-default-spatializer.xml",
        )
        assertShellSyntax("module install", script)
        assertTrue(script.contains("TARGET='/data/adb/modules/hypertune/system/vendor/etc/dolby/dax-default-spatializer.xml'"))
        assertTrue(script.contains("mkdir -p"))
        assertTrue(script.contains("module.prop"))
        assertTrue(script.contains("cmp"))
        // 标准模块方案：不出现 bind mount / umount
        assertFalse(script.contains("mount --bind"))
        assertFalse(script.contains("umount"))
        assertTrue(script.indexOf("mkdir -p") < script.indexOf("cp "))
        assertTrue(script.indexOf("cp ") < script.indexOf("cmp"))
    }

    @Test
    fun moduleInstalledChecksModuleDirectories() {
        val script = DolbyShellCommands.moduleInstalled()
        assertShellSyntax("module detection", script)
        assertTrue(script.contains("/data/adb/modules/hypertune"))
        assertTrue(script.contains("disable"))
        assertTrue(script.contains("remove"))
        assertFalse(script.contains("/proc/mounts"))
    }

    @Test
    fun rootReadChecksSizeBeforeReadingAndCapsOutput() {
        val script = DolbyShellCommands.readBounded("/vendor/etc/dolby/dax-default.xml")
        assertShellSyntax("bounded read", script)
        assertTrue(script.contains("stat -c %s"))
        assertTrue(script.contains("dd if="))
        assertTrue(script.contains("count=1024"))
        assertFalse(script.contains("cat "))
        assertTrue(script.indexOf("SIZE=") < script.indexOf("dd if="))
    }

    @Test
    fun locateAudioEffectsScriptIsValidAndChecksSize() {
        val script = DolbyShellCommands.locateAudioEffects()
        assertShellSyntax("audio effects locate", script)
        assertTrue(script.contains("/vendor/etc/audio_effects.xml"))
        assertTrue(script.contains("libswdap"))
        assertTrue(script.contains("stat -c %s"))
        assertFalse(script.contains("cat "))
    }

    @Test
    fun uninstallFailureStopsBeforeReboot() {
        val script = DolbyShellCommands.uninstallEverything()
        assertShellSyntax("uninstall", script)
        assertTrue(script.contains("pm uninstall com.hypertune.app"))
        assertTrue(script.contains("reboot cancelled"))
        assertTrue(script.indexOf("UNINSTALL_STATUS=") < script.indexOf("/system/bin/reboot"))
        assertTrue(script.indexOf("pm path com.hypertune.app") < script.indexOf("/system/bin/reboot"))
    }

    private fun assertShellSyntax(label: String, script: String) {
        val process = ProcessBuilder("sh", "-n").redirectErrorStream(true).start()
        process.outputStream.use { it.write(script.toByteArray(Charsets.UTF_8)) }
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("$label: shell syntax check timed out", process.waitFor(10, TimeUnit.SECONDS))
        assertEquals("$label: $output", 0, process.exitValue())
    }
}
