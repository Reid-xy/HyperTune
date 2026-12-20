package io.github.HyperTune.compose.backend

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.HyperTune.compose.page.TunerState
import io.github.HyperTune.compose.startup.RootShell
import io.github.HyperTune.compose.startup.SetupStore
import io.github.HyperTune.compose.startup.ShellRunner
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
    private val shell: ShellRunner = RootShell
    private val repository = DolbyRepository(context, store, shell)
    private val audioEffectsRepository = AudioEffectsRepository(context, shell)
    /** UI 参数草稿：单一数据源是 tunerState，本层只做全量快照的防抖落盘与启动恢复。 */
    private val stateStore = TunerStateStore(context)
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var persistJob: Job? = null
    /** 探测到的 audio_effects 配置真实路径，卸载时用于 umount。 */
    private var audioEffectsPath: String? = null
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
                apply(draft)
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
                val loaded = repository.load()
                capabilities = loaded.capabilities
                capabilitySnapshot = loaded.capabilitySnapshot
                originalBackupBytes = loaded.originalBackupBytes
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

            // 全局杜比是可选功能：这里只探测 audio_effects 的全局开关。
            runCatching { audioEffectsRepository.load() }.onSuccess { audio ->
                globalDolbySupported = audio.state.supported
                globalDolbyEnabled = audio.state.globalEnabled
                globalDolbyEffectName = audio.state.dapEffectName
                globalDolbyUnsupportedReason = audio.state.unsupportedReason
                if (audio.state.supported) audioEffectsPath = audio.path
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
        speakerUnifiedScene = tunerState.speakerUnifiedParameters(),
        headphoneUnifiedScene = tunerState.headphoneUnifiedParameters(),
    )

    /** 生效：写入 bind 挂载源并重启杜比服务，调音参数立即应用，无需重启设备。 */
    suspend fun applyNow() {
        check(initialized) { "配置尚未加载，不能生效" }
        val written = repository.write(snapshot())
        apply(written)
        restartDolby()
        sourceDescription = "HyperTune 工作配置（已实时生效）"
    }

    suspend fun restoreOriginal() {
        val restored = repository.restoreOriginal()
        apply(restored)
        restartDolby()
        sourceDescription = "原厂备份（已实时恢复）"
    }

    suspend fun createPresetXml(): String = repository.createPresetXml(snapshot())

    suspend fun applyPresetXml(xml: String) {
        check(initialized) { "配置尚未加载" }
        val applied = repository.applyPresetXml(xml)
        apply(applied)
        restartDolby()
        sourceDescription = "已应用预设配置（已实时生效）"
    }

    /** 开启/关闭全局杜比；写入后立即重启杜比生效。 */
    suspend fun setGlobalDolby(enabled: Boolean) {
        check(initialized) { "配置尚未加载" }
        if (enabled) check(globalDolbySupported) { "此设备未检测到 DAP effect" }
        val state = audioEffectsRepository.write(audioEffectsPath ?: error("未找到 audio_effects.xml"), enabled)
        globalDolbyEnabled = state.globalEnabled
        restartDolby()
    }

    /** 重启杜比：杀 vendor.dolby 与 audioserver，由系统自动拉起重读挂载后的配置。 */
    private suspend fun restartDolby() = withContext(Dispatchers.IO) {
        val result = shell.run(DolbyShellCommands.restartDolby(), 20_000L)
        if (!result.isSuccess) {
            throw IllegalStateException("重启杜比服务失败：${result.stderr.ifBlank { result.stdout }.takeLast(300)}")
        }
    }

    suspend fun uninstallEverything() {
        val targets = repository.dolbyTargetPaths() + listOfNotNull(audioEffectsPath)
        repository.uninstallEverything(targets)
    }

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
