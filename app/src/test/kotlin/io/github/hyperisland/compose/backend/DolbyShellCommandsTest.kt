package io.github.hyperisland.compose.backend

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyShellCommandsTest {
    @Test
    fun mountOverlayBindsSourceToTargetAndVerifiesByteForByte() {
        val script = DolbyShellCommands.mountOverlay(
            sourcePath = "/data/user/0/com.hypertune.app/files/dolby/working-dax-default.xml",
            targetPath = "/vendor/etc/dolby/dax-default-spatializer.xml",
        )
        assertShellSyntax("bind mount", script)
        assertTrue(script.contains("mount --bind"))
        assertTrue(script.contains("TARGET='/vendor/etc/dolby/dax-default-spatializer.xml'"))
        assertTrue(script.contains("cmp \"$" + "TARGET\""))
        // 免模块：不创建 Magisk / KSU 模块，不写 module.prop
        assertFalse(script.contains("module.prop"))
        assertFalse(script.contains("/data/adb/modules"))
        assertTrue(script.indexOf("umount") < script.indexOf("mount --bind"))
        assertTrue(script.indexOf("mount --bind") < script.indexOf("cmp"))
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
        val script = DolbyShellCommands.uninstallEverything("/vendor/etc/dolby/dax-default.xml")
        assertShellSyntax("uninstall", script)
        assertTrue(script.contains("pm uninstall com.hypertune.app"))
        assertTrue(script.contains("reboot cancelled"))
        assertTrue(script.indexOf("UNINSTALL_STATUS=") < script.indexOf("/system/bin/reboot"))
        assertTrue(script.indexOf("pm path com.hypertune.app") < script.indexOf("/system/bin/reboot"))
    }

    @Test
    fun isMountedChecksProcMountsInsteadOfManagerModules() {
        val script = DolbyShellCommands.isMounted("/vendor/etc/dolby/dax-default.xml")
        assertShellSyntax("mount detection", script)
        assertTrue(script.contains("/proc/mounts"))
        assertFalse(script.contains("/data/adb/modules"))
    }

    @Test
    fun unmountOnlyTouchesTarget() {
        val script = DolbyShellCommands.unmount("/vendor/etc/dolby/dax-default.xml")
        assertShellSyntax("unmount", script)
        assertTrue(script.contains("umount"))
        assertTrue(script.contains("/proc/mounts"))
        assertFalse(script.contains("rm -rf"))
    }

    private fun assertShellSyntax(label: String, script: String) {
        val process = ProcessBuilder("sh", "-n").redirectErrorStream(true).start()
        process.outputStream.use { it.write(script.toByteArray(Charsets.UTF_8)) }
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("$label: shell syntax check timed out", process.waitFor(10, TimeUnit.SECONDS))
        assertEquals("$label: $output", 0, process.exitValue())
    }
}
