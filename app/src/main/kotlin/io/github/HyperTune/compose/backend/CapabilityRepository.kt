package io.github.HyperTune.compose.backend

import io.github.HyperTune.compose.startup.ShellRunner
import java.security.MessageDigest

/** Root-backed, read-only boundary for Dolby configuration discovery and capability scans. */
internal class CapabilityRepository(
    private val shell: ShellRunner,
) {
    internal data class ScanResult(
        val snapshot: CapabilitySnapshot,
        val xmlByPath: Map<String, String>,
    )

    suspend fun scan(paths: List<String>): ScanResult {
        require(paths.isNotEmpty()) { "没有待检测的 Dolby 配置路径" }
        val rootCheck = shell.run("id -u", ROOT_CHECK_TIMEOUT_MILLIS)
        val rootAvailable = rootCheck.isSuccess && rootCheck.stdout.trim() == "0"
        if (!rootAvailable) {
            val snapshot = DolbyCapabilityDetector.detect(
                inputs = emptyList(),
                rootAvailable = false,
            )
            return ScanResult(snapshot, emptyMap())
        }

        val contents = linkedMapOf<String, String>()
        val inputs = paths.distinct().mapIndexed { index, path ->
            val configId = "config-$index"
            val role = roleFor(path)
            val result = shell.run(DolbyShellCommands.readBounded(path), READ_TIMEOUT_MILLIS)
            if (!result.isSuccess) {
                CapabilityXmlInput(
                    configId = configId,
                    role = role,
                    xml = null,
                    readError = buildString {
                        append("读取失败: ")
                        append(result.stderr.ifBlank { "exit=${result.exitCode}" })
                        if (result.timedOut) append(" (timeout)")
                    },
                )
            } else {
                val xml = result.stdout
                contents[path] = xml
                CapabilityXmlInput(
                    configId = configId,
                    role = role,
                    xml = xml,
                    fingerprint = sha256(xml),
                )
            }
        }
        return ScanResult(
            snapshot = DolbyCapabilityDetector.detect(inputs, rootAvailable = true),
            xmlByPath = contents,
        )
    }

    private fun roleFor(path: String): ConfigFileRole {
        val name = path.substringAfterLast('/').lowercase()
        return when {
            "tuning" in name -> ConfigFileRole.TUNING
            "preset" in name -> ConfigFileRole.PRESET
            "profile" in name || "dax" in name || "device" in name -> ConfigFileRole.PROFILE
            else -> ConfigFileRole.UNKNOWN
        }
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }

    private companion object {
        const val ROOT_CHECK_TIMEOUT_MILLIS = 5_000L
        const val READ_TIMEOUT_MILLIS = 10_000L
    }
}
