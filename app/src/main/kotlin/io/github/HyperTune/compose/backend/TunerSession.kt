package io.github.HyperTune.compose.backend

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.HyperTune.compose.page.TunerState
import io.github.HyperTune.compose.startup.SetupStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class TunerSession(
    context: Context,
    store: SetupStore,
    val tunerState: TunerState,
) {
    private val repository = DolbyRepository(context, store)
    private val audioEffectsRepository = AudioEffectsRepository(context)
    /** UI 参数草稿：单一数据源是 tunerState，本层只做全量快照的防抖落盘与启动恢复。 */
    private val stateStore = TunerStateStore(context)
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var persistJob: Job? = null
    var initialized by mutableStateOf(false)
        private set
    var initializing by mutableStateOf(false)
        private set
    var initializationError by mutableStateOf<String?>(null)
        private set
    var originalBackupBytes by mutableLongStateOf(0L)
        private set
    var sourceDescription by mutableStateOf("")
        private set
    /** 设备实际支持的调音项；UI 据此隐藏不支持的滑块。加载完成前先全展示，避免闪空。 */
    var capabilities by mutableStateOf(DolbyCapabilities())
        private set
    /** 原始设备能力证据；旧 UI 仍通过 capabilities 兼容投影运行。 */
    var capabilitySnapshot by mutableStateOf<CapabilitySnapshot?>(null)
        private set
    var globalDolbySupported by mutableStateOf(false)
        private set
    var globalDolbyEnabled by mutableStateOf(false)
        private set
    var globalDolbyEffectName by mutableStateOf<String?>(null)
        private set
    var globalDolbyUnsupportedReason by mutableStateOf<String?>(null)
        private set

    suspend fun initialize() {
        if (initializing) return
        initializing = true
        initializationError = null
        try {
            val draft = stateStore.load()
            val meta = stateStore.loadMeta()

            if (draft != null && meta != null) {
                // 非首次：只读本地草稿 + 缓存元数据，绝不触碰系统/原厂 DAX 配置。
                // 用户上次调好的 UI 参数原样恢复，不会被重读的原厂配置覆盖。
                // 设备能力、备份信息等一次性数据全部来自首次读取时缓存的元数据。
                apply(draft)
                // 老版本没有 MBDRC 精确能力位；schema v3 修复了检测器在 Android 上解析失败导致空快照的问题。
                // 版本 <3 的缓存快照可能为空，需从 HyperTune 原厂备份重新扫描（不碰系统当前配置）。
                val needsCapabilityRefresh = meta.capabilitySchemaVersion < 3
                val restoredCapabilities = if (needsCapabilityRefresh) {
                    repository.refreshCapabilitiesFromOriginalBackup() ?: meta.capabilities
                } else meta.capabilities
                val restoredSnapshot = if (needsCapabilityRefresh || meta.capabilitySnapshot == null) {
                    repository.refreshCapabilitySnapshotFromOriginalBackup() ?: meta.capabilitySnapshot
                } else meta.capabilitySnapshot
                capabilities = restoredCapabilities
                capabilitySnapshot = restoredSnapshot
                if (needsCapabilityRefresh || restoredSnapshot != meta.capabilitySnapshot) {
                    stateStore.saveMeta(TunerSessionMeta(restoredCapabilities, meta.originalBackupBytes, capabilitySchemaVersion = 3, capabilitySnapshot = restoredSnapshot))
                }
                originalBackupBytes = meta.originalBackupBytes
                sourceDescription = "已恢复上次调音配置"
            } else {
                // 首次使用（或旧版本升级上来、尚无元数据）：唯一允许读取原厂配置的时机。
                // 只读取这一次：拿到设备能力与备份信息后写入元数据，之后不再读取。
                val loaded = repository.load()
                capabilities = loaded.capabilities
                capabilitySnapshot = loaded.capabilitySnapshot
                originalBackupBytes = loaded.originalBackupBytes
                // 旧版本升级：草稿已在但无元数据时保留草稿调音值，不被原厂配置覆盖。
                val effective = if (draft != null) {
                    sourceDescription = "已恢复上次调音配置"
                    draft
                } else {
                    sourceDescription = loaded.sourceDescription
                    loaded.configuration
                }
                apply(effective)
                stateStore.saveMeta(TunerSessionMeta(loaded.capabilities, loaded.originalBackupBytes, capabilitySnapshot = loaded.capabilitySnapshot))
            }

            // 全局杜比是可选功能：这里只探测 audio_effects 的全局开关，不读取原厂调音配置，
            // 也不改动任何 UI 参数，探测失败不影响主调音流程。
            runCatching { audioEffectsRepository.load() }.onSuccess { audio ->
                globalDolbySupported = audio.state.supported
                globalDolbyEnabled = audio.state.globalEnabled
                globalDolbyEffectName = audio.state.dapEffectName
                globalDolbyUnsupportedReason = audio.state.unsupportedReason
            }
            initialized = true
            startAutoPersist()
        } catch (error: Exception) {
            initialized = false
            initializationError = error.message ?: error.javaClass.simpleName
        } finally {
            initializing = false
        }
    }

    fun snapshot(): TuningConfiguration = TuningConfiguration(
        profiles = tunerState.profileConfigurations(),
        speakerTuning = tunerState.speakerTuningParameters(),
        headphoneTuning = tunerState.headphoneTuningParameters(),
        speakerUnified = tunerState.speakerUnified,
        headphoneUnified = tunerState.headphoneUnified,
        ieqPresets = tunerState.ieqPresets,
        ieqNumericIds = tunerState.ieqNumericIds,
        geqPresets = tunerState.geqPresets,
        speakerUnifiedScene = tunerState.speakerUnifiedParameters(),
        headphoneUnifiedScene = tunerState.headphoneUnifiedParameters(),
    )

    suspend fun write(rebootAfter: Boolean = false) {
        check(initialized) { "配置尚未加载，不能写入" }
        val written = repository.write(snapshot())
        apply(written)
        sourceDescription = "HyperTune 工作配置（重启后生效）"
        if (rebootAfter) repository.reboot()
    }

    suspend fun restoreOriginal() {
        val restored = repository.restoreOriginal()
        apply(restored)
        sourceDescription = "原厂备份（重启后恢复）"
    }

    suspend fun export(includeDevice: Boolean): String = repository.export(snapshot(), includeDevice)

    suspend fun import(text: String) {
        val configuration = TuningConfigJson.import(
            text,
            fallbackIeqPresets = tunerState.ieqPresets,
            fallbackIeqNumericIds = tunerState.ieqNumericIds,
            fallbackGeqPresets = tunerState.geqPresets,
        )
        apply(configuration)
        sourceDescription = "已导入分享配置，尚未写入"
    }

    /** 开启/关闭全局杜比；写入后需重启生效。 */
    suspend fun setGlobalDolby(enabled: Boolean) {
        check(initialized) { "配置尚未加载" }
        if (enabled) check(globalDolbySupported) { "此设备未检测到 DAP effect" }
        val path = audioEffectsRepository.load().path
            ?: error("未找到 audio_effects.xml")
        val state = audioEffectsRepository.write(path, enabled)
        globalDolbyEnabled = state.globalEnabled
    }

    suspend fun reboot() = repository.reboot()
    suspend fun uninstallEverything() = repository.uninstallEverything()

    /** 观察 tunerState 变化，防抖落盘草稿；单一出口 snapshot()，与写入/导出共用同一份数据。 */
    private fun startAutoPersist() {
        persistJob?.cancel()
        persistJob = persistScope.launch {
            snapshotFlow { snapshot() }.collectLatest { _ ->
                stateStore.schedulePersist { snapshot() }
            }
        }
    }

    /** 退出兜底：立即同步落盘当前快照，不等待防抖。 */
    fun flushNow() {
        if (initialized) stateStore.flushNow { snapshot() }
    }

    private fun apply(configuration: TuningConfiguration) {
        tunerState.apply(configuration)
    }
}

internal val LocalTunerSession = staticCompositionLocalOf<TunerSession?> { null }
