package io.github.hyperisland.compose.backend

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.hyperisland.compose.page.EqState
import io.github.hyperisland.compose.page.TunerState
import io.github.hyperisland.compose.startup.SetupStore

internal class TunerSession(
    context: Context,
    store: SetupStore,
    val tunerState: TunerState,
    val eqState: EqState,
) {
    private val repository = DolbyRepository(context, store)
    private val audioEffectsRepository = AudioEffectsRepository(context)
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
    var capabilities by mutableStateOf(DolbyCapabilities.ALL)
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
            val loaded = repository.load()
            apply(loaded.configuration)
            originalBackupBytes = loaded.originalBackupBytes
            sourceDescription = loaded.sourceDescription
            capabilities = loaded.capabilities
            // 全局杜比是可选功能：探测失败不影响主调音流程。
            runCatching { audioEffectsRepository.load() }.onSuccess { audio ->
                globalDolbySupported = audio.state.supported
                globalDolbyEnabled = audio.state.globalEnabled
                globalDolbyEffectName = audio.state.dapEffectName
                globalDolbyUnsupportedReason = audio.state.unsupportedReason
            }
            initialized = true
        } catch (error: Exception) {
            initialized = false
            initializationError = error.message ?: error.javaClass.simpleName
        } finally {
            initializing = false
        }
    }

    fun snapshot(): TuningConfiguration = TuningConfiguration(
        profiles = tunerState.profileConfigurations(),
        speakerTuning = tunerState.speakerTuningParameters(eqState.speaker.configuration()),
        headphoneTuning = tunerState.headphoneTuningParameters(eqState.headphone.configuration()),
        speakerUnified = tunerState.speakerUnified,
        headphoneUnified = tunerState.headphoneUnified,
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
        val configuration = TuningConfigJson.import(text)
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

    private fun apply(configuration: TuningConfiguration) {
        tunerState.apply(configuration)
        eqState.apply(configuration)
    }
}

internal val LocalTunerSession = staticCompositionLocalOf<TunerSession?> { null }
