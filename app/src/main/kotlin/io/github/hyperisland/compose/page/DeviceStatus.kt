package io.github.hyperisland.compose.page

import android.content.Context
import android.os.Build
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 首页展示的设备 / Root / 杜比状态。全部只读探测，不做任何写入。 */
internal data class DeviceStatus(
    val model: String = "—",
    val brand: String = "—",
    val androidVersion: String = "—",
    val osVersion: String = "—",
    val rootGranted: Boolean = false,
    val rootManager: String = "—",
    val dolbyConfigFound: Boolean = false,
    val dolbyMounted: Boolean = false,
    val isXiaomi: Boolean = false,
)

/** 读系统属性：直接调 getprop，避免反射隐藏 API 在 Android 12+ 被拦。 */
private fun prop(key: String): String? = runCatching {
    val process = ProcessBuilder("/system/bin/getprop", key)
        .redirectErrorStream(true)
        .start()
    val text = process.inputStream.bufferedReader().use { it.readText() }.trim()
    process.waitFor()
    text.ifBlank { null }
}.getOrNull()

private val ROOT_MANAGERS = listOf(
    "com.topjohnwu.magisk" to "Magisk",
    "me.weishu.kernelsu" to "KernelSU",
    "com.rifsxd.ksunext" to "KernelSU Next",
    "me.bmax.apatch" to "APatch",
)

private val SU_PATHS = listOf(
    "/system/bin/su",
    "/system/xbin/su",
    "/sbin/su",
    "/su/bin/su",
    "/debug_ramdisk/su",
)

/** 杜比配置文件常见落点（不同机型 / 不同 ROM 版本位置不一样）。 */
private val DOLBY_PATHS = listOf(
    "/system/etc/dolby/dax-default.xml",
    "/system_ext/etc/dolby/dax-default.xml",
    "/system/etc/dolby_vision/dax-default.xml",
    "/vendor/etc/dolby/dax-default.xml",
    "/odm/etc/dolby/dax-default.xml",
    "/vendor/etc/dolby/dax-default.xml",
    "/data/vendor/dolby/dax-default.xml",
)

internal suspend fun loadDeviceStatus(context: Context): DeviceStatus = withContext(Dispatchers.IO) {
    val manufacturer = Build.MANUFACTURER.lowercase()
    val brand = Build.BRAND.lowercase()
    val isXiaomi = manufacturer.contains("xiaomi") || brand.contains("xiaomi") ||
        brand.contains("redmi") || brand.contains("poco")

    val osIncremental = prop("ro.mi.os.version.incremental")
        ?: prop("ro.build.version.incremental")
        ?: prop("ro.build.display.id")
        ?: "未知"
    val osMajor = prop("ro.mi.os.version.name")
    val osVersion = if (osMajor != null && !osIncremental.startsWith(osMajor)) {
        "$osMajor · $osIncremental"
    } else {
        osIncremental
    }

    val suFound = ROOT_MANAGERS.any { (pkg, _) -> isInstalled(context, pkg) } ||
        SU_PATHS.any { File(it).exists() } ||
        runCatching { File("/system/bin/which").exists() && File("/system/xbin/daemonsu").exists() }
            .getOrDefault(false)

    val manager = ROOT_MANAGERS.firstNotNullOfOrNull { (pkg, name) ->
        val version = versionName(context, pkg)
        if (version != null) "$name $version" else null
    } ?: if (suFound) "未知管理器" else "未检测到"

    val dolbyConfigFound = DOLBY_PATHS.any { File(it).exists() }
    val dolbyMounted = dolbyConfigFound ||
        File("/system/etc/dolby").exists() ||
        File("/system_ext/etc/dolby").exists() ||
        prop("ro.vendor.dolby.dax.version") != null ||
        prop("persist.vendor.dolby.dax.version") != null

    val marketName = prop("ro.product.marketname")
        ?: prop("ro.product.system.marketname")
        ?: prop("ro.product.vendor.marketname")
        ?: prop("ro.product.odm.marketname")
        ?: Build.MODEL

    DeviceStatus(
        model = marketName,
        brand = Build.BRAND.replaceFirstChar { it.uppercase() },
        androidVersion = Build.VERSION.RELEASE,
        osVersion = osVersion,
        rootGranted = suFound,
        rootManager = manager,
        dolbyConfigFound = dolbyConfigFound,
        dolbyMounted = dolbyMounted,
        isXiaomi = isXiaomi,
    )
}

private fun isInstalled(context: Context, pkg: String): Boolean = runCatching {
    context.packageManager.getPackageInfo(pkg, 0)
    true
}.getOrDefault(false)

private fun versionName(context: Context, pkg: String): String? = runCatching {
    context.packageManager.getPackageInfo(pkg, 0).versionName
}.getOrNull()
