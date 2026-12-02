package io.github.hyperisland.compose.startup

import android.content.Context
import android.content.Intent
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

    suspend fun inspectRootEnvironment(): Pair<RootManagerProbe, MountProbe> = withContext(Dispatchers.IO) {
        val result = shell.run(MANAGER_PROBE_COMMAND, COMMAND_TIMEOUT_MILLIS)
        if (!result.isSuccess) {
            return@withContext RootManagerProbe(RootManager.UNKNOWN, null) to MountProbe(
                readiness = MountReadiness.UNAVAILABLE,
                strategy = null,
            )
        }
        RootProbeParser.parseManager(result.stdout)
    }

    fun assessConfig(device: DeviceIdentity, snapshot: DolbyConfigSnapshot): ConfigChangeAssessment =
        store.assessAndStore(
            snapshot = snapshot,
            currentFingerprint = device.buildFingerprint,
            buildDateUtc = device.buildDateUtc,
        )

    fun rootManagerLaunchIntent(): Intent? = RootManager.entries.firstNotNullOfOrNull { manager ->
        val packageName = manager.packageName ?: return@firstNotNullOfOrNull null
        runCatching { context.packageManager.getLaunchIntentForPackage(packageName) }.getOrNull()
    }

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
            # 两个独立条件同时检测：
            #   1) 常见系统根目录下是否存在 dolby 文件夹（DOLBYDIR）
            #   2) 任意 .xml 是否含 device_data + format_version + tool_version + preset name="detailed"
            # 命中结构正确的 xml 即作为可用配置；不限定文件名、不限定具体目录。
            FOUND=
            DOLBYDIR=
            for ROOT in /vendor /system/vendor /odm /system/odm /system/etc /vendor/etc /product /system/product; do
              [ -d "${'$'}ROOT" ] || continue
              if [ -z "${'$'}DOLBYDIR" ]; then
                DOLBYDIR=${'$'}(find "${'$'}ROOT" -maxdepth 6 -type d -iname 'dolby' 2>/dev/null | head -n 1)
              fi
            done
            # 先扫 dolby 目录，再扫这些根目录下全部 xml
            for FILE in ${'$'}(
              { [ -n "${'$'}DOLBYDIR" ] && find "${'$'}DOLBYDIR" -type f -iname '*.xml' 2>/dev/null; } || true
              for ROOT in /vendor/etc /system/vendor/etc /odm/etc /vendor /system/vendor /odm /system/etc /product/etc; do
                [ -d "${'$'}ROOT" ] || continue
                find "${'$'}ROOT" -maxdepth 6 -type f -iname '*.xml' 2>/dev/null
              done
            ); do
              [ -f "${'$'}FILE" ] || continue
              grep -q '<device_data' "${'$'}FILE" 2>/dev/null || continue
              grep -q '<format_version' "${'$'}FILE" 2>/dev/null || continue
              grep -q '<tool_version' "${'$'}FILE" 2>/dev/null || continue
              grep -q 'name="detailed"' "${'$'}FILE" 2>/dev/null || continue
              FOUND="${'$'}FILE"
              break
            done
            if [ -z "${'$'}FOUND" ]; then
              echo STATE=MISSING
              echo DOLBYDIR=${'$'}DOLBYDIR
              exit 0
            fi
            if [ ! -r "${'$'}FOUND" ]; then
              echo STATE=UNREADABLE
              exit 0
            fi
            MTIME=${'$'}(stat -c %Y "${'$'}FOUND" 2>/dev/null)
            SIZE=${'$'}(stat -c %s "${'$'}FOUND" 2>/dev/null)
            if [ -z "${'$'}MTIME" ] || [ -z "${'$'}SIZE" ]; then
              echo STATE=STAT_ERROR
              exit 0
            fi
            if [ "${'$'}SIZE" -le 0 ]; then
              echo STATE=EMPTY
              exit 0
            fi
            SHA256=${'$'}(sha256sum "${'$'}FOUND" 2>/dev/null)
            SHA256=${'$'}{SHA256%% *}
            printf 'STATE=OK\nPATH=%s\nDOLBYDIR=%s\nMTIME=%s\nSIZE=%s\nSHA256=%s\n' "${'$'}FOUND" "${'$'}DOLBYDIR" "${'$'}MTIME" "${'$'}SIZE" "${'$'}SHA256"
        """.trimIndent()

        val MANAGER_PROBE_COMMAND = """
            MANAGER=UNKNOWN
            VERSION=
            if [ -d /data/adb/ap ] || command -v apd >/dev/null 2>&1; then
              MANAGER=APATCH
              VERSION=$(apd --version 2>/dev/null | head -n 1)
            elif [ -d /data/adb/ksu ] || command -v ksud >/dev/null 2>&1; then
              MANAGER=KERNEL_SU
              if pm path com.rifsxd.ksunext >/dev/null 2>&1; then
                MANAGER=KERNEL_SU_NEXT
              fi
              VERSION=$(ksud --version 2>/dev/null | head -n 1)
            elif [ -d /data/adb/magisk ] || command -v magisk >/dev/null 2>&1; then
              MANAGER=MAGISK
              VERSION=$(magisk -v 2>/dev/null | head -n 1)
            fi
            MOUNT=UNAVAILABLE
            META=
            if [ "${'$'}MANAGER" = MAGISK ]; then
              if [ -d /data/adb/modules ] && [ -d /data/adb/magisk ]; then
                MOUNT=READY
              fi
            elif [ "${'$'}MANAGER" = KERNEL_SU ] || [ "${'$'}MANAGER" = KERNEL_SU_NEXT ] || [ "${'$'}MANAGER" = APATCH ]; then
              MOUNT=NEEDS_METAMODULE
              for PROP in /data/adb/modules/*/module.prop; do
                [ -f "${'$'}PROP" ] || continue
                DIR=${'$'}{PROP%/module.prop}
                [ ! -f "${'$'}DIR/disable" ] || continue
                [ ! -f "${'$'}DIR/remove" ] || continue
                if grep -Eq '^metamodule=(1|true)[[:space:]]*${'$'}' "${'$'}PROP"; then
                  META="${'$'}DIR"
                  MOUNT=READY
                  break
                fi
              done
            elif [ "${'$'}MANAGER" = UNKNOWN ]; then
              MOUNT=UNKNOWN_MANAGER
            fi
            printf 'MANAGER=%s\nVERSION=%s\nMOUNT=%s\nMETA=%s\n' "${'$'}MANAGER" "${'$'}VERSION" "${'$'}MOUNT" "${'$'}META"
        """.trimIndent()
    }
}
