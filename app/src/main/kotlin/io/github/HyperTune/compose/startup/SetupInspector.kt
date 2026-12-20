package io.github.HyperTune.compose.startup

import android.content.Context
import android.os.Build
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class RootCheckResult(
    val granted: Boolean,
    val detail: String,
)

internal class SetupInspector(
    private val context: Context,
    private val store: SetupStore,
    private val shell: ShellRunner = RootShell,
) {
    suspend fun checkRoot(): RootCheckResult = withContext(Dispatchers.IO) {
        val result = shell.run("id -u", ROOT_TIMEOUT_MILLIS)
        when {
            result.isSuccess && result.stdout.trim() == "0" -> RootCheckResult(
                granted = true,
                detail = "授权成功 · uid 0",
            )
            result.launchFailed -> RootCheckResult(
                granted = false,
                detail = "HyperTune未获取到root权限 请授权root后重试",
            )
            result.timedOut -> RootCheckResult(
                granted = false,
                detail = "等待授权超过 45 秒。请留意管理器弹窗，选择“允许”后重新检查。",
            )
            else -> RootCheckResult(
                granted = false,
                detail = "Root 授权未通过（退出码 ${result.exitCode}）。请在管理器中允许 HyperTune，或撤销“拒绝”后重试。",
            )
        }
    }

    suspend fun inspectDevice(): DeviceIdentity = withContext(Dispatchers.IO) {
        val productManufacturer = readProp("ro.product.manufacturer")
        val productBrand = readProp("ro.product.brand")
        val manufacturer = Build.MANUFACTURER.ifBlank { productManufacturer.orEmpty() }
        val brand = Build.BRAND.ifBlank { productBrand.orEmpty() }
        val marketName = sequenceOf(
            "ro.product.marketname",
            "ro.product.vendor.marketname",
            "ro.product.system.marketname",
            "ro.product.odm.marketname",
        ).firstNotNullOfOrNull(::readProp)?.takeIf(String::isNotBlank) ?: Build.MODEL
        DeviceIdentity(
            manufacturer = manufacturer.ifBlank { "未知" },
            brand = brand.ifBlank { "未知" },
            model = Build.MODEL,
            marketName = marketName,
            buildFingerprint = Build.FINGERPRINT,
            buildDateUtc = readProp("ro.build.date.utc")?.toLongOrNull(),
            // 不再按品牌白名单限制：是否可用由杜比配置检测决定。
            supported = true,
        )
    }

    suspend fun inspectDolbyConfig(): DolbyConfigProbe = withContext(Dispatchers.IO) {
        val result = shell.run(DOLBY_PROBE_COMMAND, COMMAND_TIMEOUT_MILLIS)
        when {
            result.timedOut -> DolbyConfigProbe(
                DolbyProbeState.COMMAND_ERROR,
                errorDetail = "读取杜比配置超时，请重新检查。",
            )
            result.launchFailed -> DolbyConfigProbe(
                DolbyProbeState.COMMAND_ERROR,
                errorDetail = "Root shell 已不可用，请重新授权。",
            )
            !result.isSuccess -> DolbyConfigProbe(
                DolbyProbeState.COMMAND_ERROR,
                errorDetail = "读取配置失败（退出码 ${result.exitCode}）。Root 可能已被撤销。",
            )
            else -> RootProbeParser.parseDolby(result.stdout)
        }
    }

    fun assessConfig(device: DeviceIdentity, snapshot: DolbyConfigSnapshot): ConfigChangeAssessment =
        store.assessAndStore(
            snapshot = snapshot,
            currentFingerprint = device.buildFingerprint,
            buildDateUtc = device.buildDateUtc,
        )

    private fun readProp(key: String): String? = runCatching {
        val process = ProcessBuilder("/system/bin/getprop", key)
            .redirectErrorStream(true)
            .start()
        try {
            val value = process.inputStream.bufferedReader().use { it.readText() }.trim()
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                null
            } else {
                value.ifBlank { null }
            }
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }.getOrNull()

    private companion object {
        const val ROOT_TIMEOUT_MILLIS = 45_000L
        const val COMMAND_TIMEOUT_MILLIS = 12_000L

        val DOLBY_PROBE_COMMAND = """
            # 只读取各已知目录下精确命名为 dax-default.xml 的主配置；
            # vendor / spatializer 等变体一律忽略。若多个目录都存在 dax-default.xml，
            # 全部记录其 bundle 版本与 stat，由应用选出版本号最大的那一份。
            DOLBYDIR=
            IDX=0
            for DIR in /vendor/etc/dolby /odm/etc/dolby /system/vendor/etc/dolby /system/etc/dolby \
                       /system/system/vendor/etc/dolby /system/system/etc/dolby \
                       /oppo_product/vendor_overlay /etc/dolby; do
              [ -d "${'$'}DIR" ] || continue
              F="${'$'}DIR/dax-default.xml"
              [ -f "${'$'}F" ] && [ -r "${'$'}F" ] || continue
              IDX=${'$'}((IDX + 1))
              [ -n "${'$'}DOLBYDIR" ] || DOLBYDIR="${'$'}DIR"
              MTIME=${'$'}(stat -c %Y "${'$'}F" 2>/dev/null)
              SIZE=${'$'}(stat -c %s "${'$'}F" 2>/dev/null)
              SHA256=${'$'}(sha256sum "${'$'}F" 2>/dev/null)
              SHA256=${'$'}{SHA256%% *}
              BUNDLE=${'$'}(grep -o 'bundle="[^"]*"' "${'$'}F" 2>/dev/null | head -n 1 | sed 's/bundle="//;s/"${'$'}//')
              printf 'FILE%d=%s\nBUNDLE%d=%s\nMTIME%d=%s\nSIZE%d=%s\nSHA256%d=%s\n' \
                "${'$'}IDX" "${'$'}F" "${'$'}IDX" "${'$'}BUNDLE" "${'$'}IDX" "${'$'}MTIME" \
                "${'$'}IDX" "${'$'}SIZE" "${'$'}IDX" "${'$'}SHA256"
            done
            if [ "${'$'}IDX" -eq 0 ]; then
              echo STATE=MISSING
              exit 0
            fi
            printf 'STATE=OK\nDOLBYDIR=%s\nCOUNT=%s\n' "${'$'}DOLBYDIR" "${'$'}IDX"
        """.trimIndent()

    }
}
