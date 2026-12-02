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
        assertShellSyntax("direct module install", script)
        assertTrue(script.contains("mkdir -p \"$" + "TARGET_DIR\""))
        assertTrue(script.contains("MODULE=/data/adb/modules/hypertune"))
        assertTrue(script.contains("TARGET='/data/adb/modules/hypertune/system/vendor/etc/dolby/dax-default-spatializer.xml'"))
        assertTrue(script.contains("module.prop"))
        assertTrue(script.contains("cmp \"$" + "TARGET\""))
        // 不再依赖任何管理器的安装命令，也不再使用 /data/local/tmp 暂存。
        assertFalse(script.contains("--install-module"))
        assertFalse(script.contains("module install"))
        assertFalse(script.contains("/data/local/tmp"))
        assertTrue(script.indexOf("mkdir -p") < script.indexOf("cmp"))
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
    fun uninstallFailureStopsBeforeReboot() {
        val script = DolbyShellCommands.uninstallEverything()
        assertShellSyntax("uninstall", script)
        assertTrue(script.contains("pm uninstall com.hypertune.app"))
        assertTrue(script.contains("reboot cancelled"))
        assertTrue(script.indexOf("UNINSTALL_STATUS=") < script.indexOf("/system/bin/reboot"))
        assertTrue(script.indexOf("pm path com.hypertune.app") < script.indexOf("/system/bin/reboot"))
    }

    @Test
    fun disabledOrRemovedModuleIsNotTreatedAsActive() {
        val script = DolbyShellCommands.moduleInstalled()
        assertShellSyntax("module detection", script)
        assertTrue(script.contains("/disable"))
        assertTrue(script.contains("/remove"))
    }

    private fun assertShellSyntax(label: String, script: String) {
        val process = ProcessBuilder("sh", "-n").redirectErrorStream(true).start()
        process.outputStream.use { it.write(script.toByteArray(Charsets.UTF_8)) }
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("$label: shell syntax check timed out", process.waitFor(10, TimeUnit.SECONDS))
        assertEquals("$label: $output", 0, process.exitValue())
    }
}
