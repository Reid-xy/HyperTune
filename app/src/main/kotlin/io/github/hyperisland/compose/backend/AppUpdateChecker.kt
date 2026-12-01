package io.github.hyperisland.compose.backend

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class UpdateCheckResult(
    val message: String,
    val releaseUrl: String? = null,
)

/** 查询真实 GitHub Release；仓库未发布、请求失败和已是最新必须明确区分。 */
internal object AppUpdateChecker {
    suspend fun check(currentVersionName: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MILLIS
            readTimeout = TIMEOUT_MILLIS
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "HyperTune-Android")
        }
        try {
            when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_NOT_FOUND -> UpdateCheckResult(
                    "项目尚未发布 GitHub Release。当前版本为 $currentVersionName，暂无在线更新。",
                )
                HttpURLConnection.HTTP_OK -> interpret(
                    payload = connection.inputStream.readBoundedText(),
                    currentVersionName = currentVersionName,
                )
                else -> throw IOException("GitHub Releases 返回 HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }

    internal fun interpret(payload: String, currentVersionName: String): UpdateCheckResult {
        require(payload.toByteArray(Charsets.UTF_8).size <= MAX_RESPONSE_BYTES) { "更新响应过大" }
        val release = JSONObject(payload)
        val tag = release.optString("tag_name").trim()
        require(tag.isNotEmpty()) { "Release 缺少 tag_name" }
        val releaseUrl = release.optString("html_url").trim().takeIf {
            it.startsWith("https://github.com/hyper-tune/HyperTune/releases/")
        } ?: RELEASES_URL
        val remoteVersion = versionParts(tag)
            ?: versionParts(release.optString("name"))
            ?: return UpdateCheckResult(
                "已获取 Release $tag，但其版本号无法与当前 $currentVersionName 自动比较，请打开发布页确认。",
                releaseUrl,
            )
        val currentVersion = versionParts(currentVersionName)
            ?: return UpdateCheckResult(
                "已获取 Release $tag，但当前版本号 $currentVersionName 无法自动比较，请打开发布页确认。",
                releaseUrl,
            )
        val comparison = compareVersions(remoteVersion, currentVersion)
        return when {
            comparison > 0 -> UpdateCheckResult(
                "发现新版本 $tag（当前 $currentVersionName）。请打开发布页查看更新说明并下载。",
                releaseUrl,
            )
            comparison == 0 -> UpdateCheckResult("当前已是最新 Release（$currentVersionName）。")
            else -> UpdateCheckResult("当前版本 $currentVersionName 高于最新 Release $tag，无需更新。")
        }
    }

    private fun java.io.InputStream.readBoundedText(): String {
        val bytes = use { it.readNBytes(MAX_RESPONSE_BYTES + 1) }
        if (bytes.size > MAX_RESPONSE_BYTES) throw IOException("GitHub 更新响应超过 64 KiB")
        return bytes.toString(Charsets.UTF_8)
    }

    private fun versionParts(version: String): List<Long>? {
        val core = version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        val parts = core.split('.')
        if (parts.isEmpty() || parts.size > 6 || parts.any { part ->
                part.isEmpty() || part.any { character -> !character.isDigit() }
            }
        ) {
            return null
        }
        return parts.map { it.toLongOrNull() ?: return null }
    }

    private fun compareVersions(left: List<Long>, right: List<Long>): Int {
        val size = maxOf(left.size, right.size)
        for (index in 0 until size) {
            val comparison = (left.getOrElse(index) { 0L }).compareTo(right.getOrElse(index) { 0L })
            if (comparison != 0) return comparison
        }
        return 0
    }

    private const val LATEST_RELEASE_API = "https://api.github.com/repos/hyper-tune/HyperTune/releases/latest"
    private const val RELEASES_URL = "https://github.com/hyper-tune/HyperTune/releases"
    private const val TIMEOUT_MILLIS = 10_000
    private const val MAX_RESPONSE_BYTES = 64 * 1024
}
