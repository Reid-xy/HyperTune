package io.github.hyperisland.compose.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {
    @Test
    fun reportsNewerReleaseAndOfficialUrl() {
        val result = AppUpdateChecker.interpret(release("v3.1.0"), "3.0.0")
        assertTrue(result.message.contains("发现新版本 v3.1.0"))
        assertEquals(
            "https://github.com/hyper-tune/HyperTune/releases/tag/v3.1.0",
            result.releaseUrl,
        )
    }

    @Test
    fun normalizesVPrefixAndZeroPadding() {
        val result = AppUpdateChecker.interpret(release("v3.0.0"), "3.0.0.0")
        assertTrue(result.message.contains("当前已是最新"))
        assertNull(result.releaseUrl)
    }

    @Test
    fun doesNotDowngradeNewerInstalledBuild() {
        val result = AppUpdateChecker.interpret(release("v2.9.9"), "3.0.0")
        assertTrue(result.message.contains("无需更新"))
        assertNull(result.releaseUrl)
    }

    @Test
    fun unknownVersionNeverPretendsToBeLatest() {
        val result = AppUpdateChecker.interpret(release("weekly-build"), "3.0.0")
        assertTrue(result.message.contains("无法与当前"))
        assertTrue(result.releaseUrl.orEmpty().startsWith("https://github.com/hyper-tune/HyperTune/"))
    }

    @Test
    fun rejectsMissingReleaseTag() {
        assertThrows(IllegalArgumentException::class.java) {
            AppUpdateChecker.interpret("{\"html_url\":\"https://example.com\"}", "3.0.0")
        }
    }

    private fun release(tag: String): String = """
        {
          "tag_name": "$tag",
          "name": "$tag",
          "html_url": "https://github.com/hyper-tune/HyperTune/releases/tag/$tag"
        }
    """.trimIndent()
}
