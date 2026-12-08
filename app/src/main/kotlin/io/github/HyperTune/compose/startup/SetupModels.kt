package io.github.HyperTune.compose.startup

internal const val DOLBY_CONFIG_PATH = "/vendor/etc/dolby/dax-default.xml"
internal const val MODULE_CONFIG_PATH =
    "/data/adb/modules/hypertune/system/vendor/etc/dolby/dax-default.xml"

/**
 * 已知存在杜比全景声配置的完整目录（按出现频率降序）。
 * 任意一个目录存在即代表设备内置杜比全景声。设备可能在同一目录下放置多个不同命名的
 * .xml（default 主音色 / spatializer 环绕声场 / moto_1~6 听感方案 / 地区机型专属），
 * 也可能由 odm 与 vendor 分区各放一套——因此检测后需把目录内全部 .xml 一并收录。
 */
internal val DOLBY_CONFIG_DIRS = listOf(
    "/vendor/etc/dolby",
    "/odm/etc/dolby",
    "/system/vendor/etc/dolby",
    "/system/etc/dolby",
    "/system/system/vendor/etc/dolby",
    "/system/system/etc/dolby",
    "/oppo_product/vendor_overlay",
    "/etc/dolby",
)

internal enum class SetupCheck(
    val title: String,
    val waitingDetail: String,
    val visible: Boolean = true,
) {
    ROOT("Root 权限", "需要 root 支持"),
    DEVICE("检测设备是否拥有杜比", "检测设备是否拥有杜比"),
    // 以下检查仍在后台执行，但不作为卡片展示给用户。
    CONFIG("检测杜比配置", "定位并校验杜比全景声配置文件", visible = false),
    TIMESTAMP("检测模块冲突", "检测是否存在其他第三方调音", visible = false),
    MANAGER("检测管理器", "检测设备使用的管理器", visible = false),
    MOUNT("挂载兼容", "确认可用的配置挂载方案", visible = false),
}

internal enum class RootManager(
    val id: String,
    val displayName: String,
    val packageName: String?,
    val strategy: MountStrategy?,
) {
    MAGISK("magisk", "Magisk", "com.topjohnwu.magisk", MountStrategy.MAGISK_MAGIC_MOUNT),
    KERNEL_SU("kernelsu", "KernelSU", "me.weishu.kernelsu", MountStrategy.KERNEL_SU_METAMODULE),
    KERNEL_SU_NEXT(
        "kernelsu_next",
        "KernelSU Next",
        "com.rifsxd.ksunext",
        MountStrategy.KERNEL_SU_METAMODULE,
    ),
    APATCH("apatch", "APatch", "me.bmax.apatch", MountStrategy.APATCH_SYSTEMLESS),
    UNKNOWN("unknown", "未知管理器", null, null),
    ;

    companion object {
        fun fromId(id: String?): RootManager {
            val normalized = id?.trim()?.lowercase() ?: return UNKNOWN
            return entries.firstOrNull { manager ->
                manager.id == normalized || manager.name.equals(id, ignoreCase = true)
            } ?: UNKNOWN
        }
    }
}

internal enum class MountStrategy(val id: String, val displayName: String) {
    MAGISK_MAGIC_MOUNT("magisk_magic_mount", "Magisk Magic Mount · system/vendor"),
    KERNEL_SU_METAMODULE("kernelsu_metamodule", "KernelSU 元模块 · system/vendor"),
    APATCH_SYSTEMLESS("apatch_systemless", "APatch systemless · 挂载元模块"),
    ;

    val moduleTargetPath: String
        get() = MODULE_CONFIG_PATH

    companion object {
        fun fromId(id: String?): MountStrategy? = entries.firstOrNull { it.id == id }
    }
}

internal enum class MountReadiness {
    READY,
    NEEDS_METAMODULE,
    UNAVAILABLE,
    UNKNOWN_MANAGER,
}

internal data class RootManagerProbe(
    val manager: RootManager,
    val version: String?,
)

internal data class MountProbe(
    val readiness: MountReadiness,
    val strategy: MountStrategy?,
    val metaModuleId: String? = null,
)

internal enum class DolbyProbeState {
    OK,
    MISSING,
    NOT_FILE,
    UNREADABLE,
    EMPTY,
    STAT_ERROR,
    COMMAND_ERROR,
}

internal data class DolbyConfigSnapshot(
    val modifiedEpochSeconds: Long,
    val sizeBytes: Long,
    val sha256: String?,
)

internal data class DolbyConfigProbe(
    val state: DolbyProbeState,
    val snapshot: DolbyConfigSnapshot? = null,
    val errorDetail: String? = null,
    val path: String? = null,
    /** 目录内全部 .xml 配置（按文件名排序）；单文件设备此列表只含一项。 */
    val configFiles: List<String> = emptyList(),
)

internal data class DeviceIdentity(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val marketName: String,
    val buildFingerprint: String,
    val buildDateUtc: Long?,
    val supported: Boolean,
)

internal data class DolbyBaseline(
    val modifiedEpochSeconds: Long,
    val sizeBytes: Long,
    val sha256: String?,
    val buildFingerprint: String,
) {
    companion object {
        fun from(snapshot: DolbyConfigSnapshot, fingerprint: String) = DolbyBaseline(
            modifiedEpochSeconds = snapshot.modifiedEpochSeconds,
            sizeBytes = snapshot.sizeBytes,
            sha256 = snapshot.sha256,
            buildFingerprint = fingerprint,
        )
    }
}

internal enum class ConfigChangeKind {
    BASELINE_CREATED,
    BASELINE_CREATED_AFTER_BUILD,
    SYSTEM_UPDATED,
    UNCHANGED,
    CONTENT_CHANGED,
    TIMESTAMP_CHANGED,
    CHANGED_WITHOUT_HASH,
}

internal data class ConfigChangeAssessment(
    val kind: ConfigChangeKind,
    val baselineToSave: DolbyBaseline? = null,
)

internal object DolbyChangeDetector {
    private const val BUILD_TIME_TOLERANCE_SECONDS = 24L * 60L * 60L

    fun assess(
        previous: DolbyBaseline?,
        current: DolbyConfigSnapshot,
        currentFingerprint: String,
        buildDateUtc: Long?,
    ): ConfigChangeAssessment {
        if (previous == null) {
            val kind = if (
                buildDateUtc != null &&
                current.modifiedEpochSeconds > buildDateUtc + BUILD_TIME_TOLERANCE_SECONDS
            ) {
                ConfigChangeKind.BASELINE_CREATED_AFTER_BUILD
            } else {
                ConfigChangeKind.BASELINE_CREATED
            }
            return ConfigChangeAssessment(
                kind = kind,
                baselineToSave = DolbyBaseline.from(current, currentFingerprint),
            )
        }
        if (previous.buildFingerprint != currentFingerprint) {
            return ConfigChangeAssessment(
                kind = ConfigChangeKind.SYSTEM_UPDATED,
                baselineToSave = DolbyBaseline.from(current, currentFingerprint),
            )
        }

        val bothHashesAvailable = previous.sha256 != null && current.sha256 != null
        val hashesMatch = bothHashesAvailable && previous.sha256 == current.sha256
        val hashesDiffer = bothHashesAvailable && previous.sha256 != current.sha256
        val metadataMatches = previous.modifiedEpochSeconds == current.modifiedEpochSeconds &&
            previous.sizeBytes == current.sizeBytes

        val kind = when {
            hashesDiffer -> ConfigChangeKind.CONTENT_CHANGED
            hashesMatch && !metadataMatches -> ConfigChangeKind.TIMESTAMP_CHANGED
            metadataMatches -> ConfigChangeKind.UNCHANGED
            hashesMatch -> ConfigChangeKind.UNCHANGED
            else -> ConfigChangeKind.CHANGED_WITHOUT_HASH
        }
        return ConfigChangeAssessment(kind)
    }
}

internal object RootProbeParser {
    /** 单份候选配置：路径 + bundle 版本 + 该份自己的 stat。 */
    private data class ConfigCandidate(
        val path: String,
        val bundle: String,
        val modified: Long?,
        val size: Long?,
        val sha256: String?,
    )

    /**
     * 把 bundle 版本字符串（如 "DAP MOBILE v4.1.0" / "DAPv2 2.7.x" / "v2.2"）
     * 拆成数字段逐段比较：v4.1.0 > v2.7.x > v2.2。非数字段（v / x / 空格）忽略。
     */
    fun compareBundleVersion(a: String, b: String): Int {
        val sa = Regex("\\d+").findAll(a).map { it.value.toIntOrNull() ?: 0 }.toList()
        val sb = Regex("\\d+").findAll(b).map { it.value.toIntOrNull() ?: 0 }.toList()
        for (i in 0 until maxOf(sa.size, sb.size)) {
            val x = sa.getOrElse(i) { 0 }
            val y = sb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    fun parseDolby(output: String): DolbyConfigProbe {
        val values = keyValues(output)
        val state = runCatching { DolbyProbeState.valueOf(values["STATE"].orEmpty()) }
            .getOrDefault(DolbyProbeState.COMMAND_ERROR)
        if (state != DolbyProbeState.OK) return DolbyConfigProbe(state)

        // 新格式：FILEi + BUNDLEi + MTIMEi + SIZEi + SHA256i（每份独立 stat）。
        // 只认 dax-default.xml，多个目录都有的话按 bundle 版本选最大的那一份。
        val count = values["COUNT"]?.toIntOrNull() ?: 0
        val candidates = (1..count).mapNotNull { index ->
            val path = values["FILE$index"]?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            ConfigCandidate(
                path = path,
                bundle = values["BUNDLE$index"].orEmpty(),
                modified = values["MTIME$index"]?.toLongOrNull(),
                size = values["SIZE$index"]?.toLongOrNull(),
                sha256 = values["SHA256$index"]?.takeIf { value ->
                    value.length == 64 && value.all { it.isHexDigit() }
                },
            )
        }
        if (candidates.isNotEmpty()) {
            val selected = candidates.maxWith { a, b -> compareBundleVersion(a.bundle, b.bundle) }
            if (selected.modified == null || selected.modified < 0L ||
                selected.size == null || selected.size <= 0L
            ) {
                return DolbyConfigProbe(DolbyProbeState.STAT_ERROR)
            }
            return DolbyConfigProbe(
                state = DolbyProbeState.OK,
                snapshot = DolbyConfigSnapshot(
                    modifiedEpochSeconds = selected.modified,
                    sizeBytes = selected.size,
                    sha256 = selected.sha256,
                ),
                path = selected.path,
                // 只读一份 dax-default.xml，不再合并多份配置。
                configFiles = listOf(selected.path),
            )
        }

        // 旧格式回退：单一 PATH + 全局 MTIME/SIZE/SHA256。
        val modified = values["MTIME"]?.toLongOrNull()
        val size = values["SIZE"]?.toLongOrNull()
        if (modified == null || modified < 0L || size == null || size <= 0L) {
            return DolbyConfigProbe(DolbyProbeState.STAT_ERROR)
        }
        val primary = values["PATH"]?.takeIf(String::isNotBlank)
        return DolbyConfigProbe(
            state = DolbyProbeState.OK,
            snapshot = DolbyConfigSnapshot(
                modifiedEpochSeconds = modified,
                sizeBytes = size,
                sha256 = values["SHA256"]?.takeIf { value ->
                    value.length == 64 && value.all { it.isHexDigit() }
                },
            ),
            path = primary,
            configFiles = primary?.let(::listOf).orEmpty(),
        )
    }

    fun parseManager(output: String): Pair<RootManagerProbe, MountProbe> {
        val values = keyValues(output)
        val manager = RootManager.fromId(values["MANAGER"])
        val managerProbe = RootManagerProbe(
            manager = manager,
            version = values["VERSION"]?.take(100)?.takeIf(String::isNotBlank),
        )
        val readiness = runCatching { MountReadiness.valueOf(values["MOUNT"].orEmpty()) }
            .getOrDefault(MountReadiness.UNAVAILABLE)
        val metaModuleId = values["META"]?.substringAfterLast('/')?.takeIf(String::isNotBlank)
        return managerProbe to MountProbe(
            readiness = readiness,
            strategy = manager.strategy,
            metaModuleId = metaModuleId,
        )
    }

    private fun keyValues(output: String): Map<String, String> = buildMap {
        output.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            val separator = line.indexOf('=')
            if (separator > 0) {
                put(line.substring(0, separator), line.substring(separator + 1).trim())
            }
        }
    }
}

private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

internal data class SetupReport(
    val device: DeviceIdentity,
    val config: DolbyConfigSnapshot,
    val change: ConfigChangeAssessment,
    val manager: RootManagerProbe,
    val mount: MountProbe,
    val configPath: String,
    /** 目录内全部 .xml 配置（含主配置）；写入时逐个处理。 */
    val configFiles: List<String> = listOf(configPath),
)
