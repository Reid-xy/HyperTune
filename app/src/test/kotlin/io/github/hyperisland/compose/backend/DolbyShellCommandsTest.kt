package io.github.HyperTune.compose.backend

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
    fun uninstallRemovesBackupAndDoesNotForceReboot() {
        val script = DolbyShellCommands.uninstallEverything("/data/local/HyperTune")
        assertShellSyntax("uninstall", script)
        assertTrue(script.contains("pm uninstall com.hypertune.app"))
        // 彻底删除不再强制重启，是否重启由用户在结果弹窗里自行选择。
        assertFalse(script.contains("/system/bin/reboot"))
        assertTrue(script.contains("UNINSTALL_DONE"))
        // 备份目录从应用私有目录迁出后，删除时一并清理。
        assertTrue(script.contains("rm -rf '/data/local/HyperTune'"))
        assertTrue(script.indexOf("UNINSTALL_STATUS=") < script.indexOf("UNINSTALL_DONE"))
        assertTrue(script.indexOf("pm path com.hypertune.app") < script.indexOf("UNINSTALL_DONE"))
    }

    @Test
    fun writeProtectedFileCreatesDirAndVerifiesByteForByte() {
        val script = DolbyShellCommands.writeProtectedFile(
            sourcePath = "/data/user/0/com.hypertune.app/cache/hypertune-backup-staged.xml",
            targetPath = "/data/local/HyperTune/original-0.xml",
        )
        assertShellSyntax("write protected backup", script)
        assertTrue(script.contains("TARGET='/data/local/HyperTune/original-0.xml'"))
        assertTrue(script.contains("mkdir -p"))
        assertTrue(script.contains("mv -f"))
        assertTrue(script.contains("cmp"))
        assertTrue(script.indexOf("mkdir -p") < script.indexOf("cp "))
        assertTrue(script.indexOf("cp ") < script.indexOf("mv -f"))
        assertTrue(script.indexOf("mv -f") < script.indexOf("cmp"))
    }

    @Test
    fun backupFileCommandsAreValidShell() {
        assertShellSyntax("file exists", DolbyShellCommands.fileExists("/data/local/HyperTune/original-0.xml"))
        assertShellSyntax("file size", DolbyShellCommands.fileSize("/data/local/HyperTune/original-0.xml"))
        assertShellSyntax("delete file", DolbyShellCommands.deleteFile("/data/local/HyperTune/working-0.xml"))
    }

    private fun assertShellSyntax(label: String, script: String) {
        val process = ProcessBuilder("sh", "-n").redirectErrorStream(true).start()
        process.outputStream.use { it.write(script.toByteArray(Charsets.UTF_8)) }
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("$label: shell syntax check timed out", process.waitFor(10, TimeUnit.SECONDS))
        assertEquals("$label: $output", 0, process.exitValue())
    }
}
