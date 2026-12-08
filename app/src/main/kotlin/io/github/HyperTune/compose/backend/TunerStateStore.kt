package io.github.HyperTune.compose.backend

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * 会话元数据：缓存「读原厂配置」才能得到的设备信息。
 *
 * 读取原厂配置被严格限制在「首次使用」与「用户点恢复原厂」两个时机，
 * 其余启动只读本地 SQLite 数据库 + 本元数据即可完整恢复 UI，绝不再触碰系统/原厂 DAX 配置。
 */
internal data class TunerSessionMeta(
    val capabilities: DolbyCapabilities,
    val originalBackupBytes: Long,
    val capabilitySchemaVersion: Int = 3,
    val capabilitySnapshot: CapabilitySnapshot? = null,
)

/**
 * UI 参数持久化层（本地 SQLite 数据库）。
 *
 * 定位：Android 上对「退出前同步落盘 + 防抖持久化 + 事务原子写 + 启动先加载」的等价实现。
 * - 唯一数据源是内存中的 TunerState；本层只负责把它的全量快照写进 / 读出本地数据库，
 *   不持有、也不替代任何参数副本。
 * - 数据落在应用私有 SQLite 文件（hypertune_tuning.db，filesDir/databases 下），
 *   与系统 DAX 配置、工作配置完全解耦：用户改了 UI 但还没点「写入配置」时，
 *   重开 App 也能从数据库恢复，不会被 XML 重读冲掉。
 * - 整份配置写入包在一个数据库事务里：要么全成、要么全回滚，不会写一半。
 * - 老版本残留的 draft.json（JSON 草稿）在首次启动时自动一次性迁移进数据库，升级不丢数据。
 */
internal class TunerStateStore(context: Context) {
    private val db = TunerDatabase(context)
    private val legacyDraft = File(context.applicationContext.filesDir, "hypertune_state/draft.json")
    private val legacyBackup = File(context.applicationContext.filesDir, "hypertune_state/draft.json.bak")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var debounceJob: Job? = null

    /** 有数据表示上次会话留下过未写入 XML 的 UI 状态。 */
    fun hasDraft(): Boolean = db.hasConfiguration()

    @Synchronized
    fun loadMeta(): TunerSessionMeta? = db.loadMeta()

    /** 首次读原厂配置成功后写入元数据，供后续启动免读恢复。 */
    @Synchronized
    fun saveMeta(value: TunerSessionMeta) = db.saveMeta(value)

    /**
     * 启动时加载配置。优先读数据库；库为空但旧 draft.json 存在时，
     * 把 JSON 草稿一次性迁移进数据库再返回（老用户升级不丢数据）。
     * 全部失败返回 null，交给上层回退到首次读原厂配置。
     */
    @Synchronized
    fun load(): TuningConfiguration? {
        db.loadConfiguration()?.let { return it }
        return migrateLegacyDraft()
    }

    /** 状态变化后调用：取消上一次未落盘的防抖，400ms 后全量落库。 */
    fun schedulePersist(serializer: () -> TuningConfiguration) {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(DEBOUNCE_MILLIS)
            persistNow(serializer())
        }
    }

    /** 退出兜底：取消防抖，立即同步落库当前快照。 */
    fun flushNow(serializer: () -> TuningConfiguration) {
        debounceJob?.cancel()
        persistNow(serializer())
    }

    /** 清空全部本地数据（恢复原厂/导入覆盖等场景），让下次启动回到首次读取原厂配置路径。 */
    @Synchronized
    fun clear() {
        debounceJob?.cancel()
        db.clearAll()
    }

    @Synchronized
    private fun persistNow(configuration: TuningConfiguration) {
        try {
            db.saveConfiguration(configuration)
        } catch (_: Exception) {
            // 落库失败不影响内存状态与 XML 写入；下次状态变化会重试。
        }
    }

    /** 把旧 JSON 草稿迁移进数据库；旧文件保留作兜底，不删除，避免任何数据丢失风险。 */
    private fun migrateLegacyDraft(): TuningConfiguration? {
        for (file in listOf(legacyDraft, legacyBackup)) {
            if (!file.exists()) continue
            val text = try {
                file.readText(Charsets.UTF_8)
            } catch (_: Exception) {
                continue
            }
            if (text.isBlank()) continue
            val parsed = try {
                TuningConfigJson.import(text)
            } catch (_: Exception) {
                continue
            }
            return try {
                db.saveConfiguration(parsed)
                parsed
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private companion object {
        const val DEBOUNCE_MILLIS = 400L
    }
}
