package io.github.hyperisland.compose.startup

import android.content.Context
import android.content.SharedPreferences

/** 保存“已通过”的适配结果与配置基线；不会把单次 Root 成功永久当作授权证明。 */
internal class SetupStore(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    val isSetupComplete: Boolean
        get() = prefs.getInt(KEY_SCHEMA, 0) == SCHEMA_VERSION &&
            prefs.getBoolean(KEY_COMPLETED, false) &&
            selectedRootManager() != RootManager.UNKNOWN &&
            selectedMountStrategy() != null

    fun assessAndStore(
        snapshot: DolbyConfigSnapshot,
        currentFingerprint: String,
        buildDateUtc: Long?,
    ): ConfigChangeAssessment {
        val assessment = DolbyChangeDetector.assess(
            previous = readBaseline(),
            current = snapshot,
            currentFingerprint = currentFingerprint,
            buildDateUtc = buildDateUtc,
        )
        assessment.baselineToSave?.let(::writeBaseline)
        return assessment
    }

    fun markCompleted(report: SetupReport) {
        val strategy = requireNotNull(report.mount.strategy)
        require(report.mount.readiness == MountReadiness.READY)
        require(report.manager.manager != RootManager.UNKNOWN)
        prefs.edit()
            .putInt(KEY_SCHEMA, SCHEMA_VERSION)
            .putBoolean(KEY_COMPLETED, true)
            .putString(KEY_MANAGER, report.manager.manager.id)
            .putString(KEY_MANAGER_VERSION, report.manager.version.orEmpty())
            .putString(KEY_MOUNT_STRATEGY, strategy.id)
            .putString(KEY_CONFIG_PATH, report.configPath)
            .apply()
    }

    /** 设置阶段发现的真实杜比配置路径；缺失时回退到默认路径。 */
    fun dolbyConfigPath(): String? = prefs.getString(KEY_CONFIG_PATH, null)
        ?.takeIf(String::isNotBlank)

    fun selectedRootManager(): RootManager = RootManager.fromId(prefs.getString(KEY_MANAGER, null))

    fun selectedManagerVersion(): String? = prefs.getString(KEY_MANAGER_VERSION, null)
        ?.takeIf(String::isNotBlank)

    fun selectedMountStrategy(): MountStrategy? = MountStrategy.fromId(
        prefs.getString(KEY_MOUNT_STRATEGY, null),
    )

    private fun readBaseline(): DolbyBaseline? {
        val modified = prefs.getLong(KEY_BASELINE_MTIME, -1L)
        val size = prefs.getLong(KEY_BASELINE_SIZE, -1L)
        if (modified < 0L || size <= 0L) return null
        return DolbyBaseline(
            modifiedEpochSeconds = modified,
            sizeBytes = size,
            sha256 = prefs.getString(KEY_BASELINE_SHA256, null)?.takeIf(String::isNotBlank),
            buildFingerprint = prefs.getString(KEY_BASELINE_FINGERPRINT, "").orEmpty(),
        )
    }

    private fun writeBaseline(baseline: DolbyBaseline) {
        prefs.edit()
            .putLong(KEY_BASELINE_MTIME, baseline.modifiedEpochSeconds)
            .putLong(KEY_BASELINE_SIZE, baseline.sizeBytes)
            .putString(KEY_BASELINE_SHA256, baseline.sha256.orEmpty())
            .putString(KEY_BASELINE_FINGERPRINT, baseline.buildFingerprint)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "hypertune_setup"
        const val SCHEMA_VERSION = 1
        const val KEY_SCHEMA = "schema"
        const val KEY_COMPLETED = "completed"
        const val KEY_MANAGER = "manager"
        const val KEY_MANAGER_VERSION = "manager_version"
        const val KEY_MOUNT_STRATEGY = "mount_strategy"
        const val KEY_CONFIG_PATH = "config_path"
        const val KEY_BASELINE_MTIME = "baseline_mtime"
        const val KEY_BASELINE_SIZE = "baseline_size"
        const val KEY_BASELINE_SHA256 = "baseline_sha256"
        const val KEY_BASELINE_FINGERPRINT = "baseline_fingerprint"
    }
}
