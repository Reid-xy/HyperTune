package io.github.hyperisland.compose.page

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hyperisland.compose.backend.DolbyCapabilities
import io.github.hyperisland.compose.backend.EqBandConfiguration
import io.github.hyperisland.compose.backend.LocalTunerSession
import io.github.hyperisland.compose.backend.ProfileConfiguration
import io.github.hyperisland.compose.backend.SceneParameters
import io.github.hyperisland.compose.backend.TuningConfiguration
import io.github.hyperisland.compose.backend.TuningParameters
import io.github.hyperisland.compose.component.AppActionButton
import io.github.hyperisland.compose.component.GlassOptionPopup
import io.github.hyperisland.compose.component.PageTabRow
import io.github.hyperisland.compose.component.PreferenceSwitch
import io.github.hyperisland.compose.component.SettingsItemMargin
import io.github.hyperisland.compose.component.SliderResetAction
import io.github.hyperisland.compose.component.SliderValueInputDialog
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val DEFAULT_VOCAL_ENHANCEMENT = 8f
private const val ALPHA_EPSILON = 0.01f

/** 低音增强的两个分频点：20 - 800 Hz，共 20 档。 */
private val CUTOFF_FREQS = listOf(
    20, 30, 40, 50, 60, 70, 80, 90, 100, 120,
    140, 160, 200, 250, 300, 400, 500, 600, 700, 800,
)

/** 虚拟低音的源 / 混合频段：20 - 300 Hz，共 20 档。 */
private val BAND_FREQS = listOf(
    20, 25, 30, 35, 40, 45, 50, 60, 70, 80,
    90, 100, 120, 140, 160, 180, 200, 230, 260, 300,
)

/**
 * 音效页的可调参数；由 TunerSession 与真实 DAX XML 双向同步，写入后重启生效。
 *
 * 所有带输入法的参数：滑动条固定在一个物理范围内，输入法可写入超出该范围的值，
 * 写入后原样保留，直到用户再次拖动滑动条才被滑动条位置覆盖。
 */
/** 场景级参数：随当前 Profile 切换；外放 / 耳机各一套。 */
internal class SceneTunerState {
    var dialogueEnhancement by mutableStateOf(false)
    var vocalEnhancement by mutableFloatStateOf(DEFAULT_VOCAL_ENHANCEMENT)
    var dialogueDucking by mutableFloatStateOf(0f)
    var bassEnhancement by mutableStateOf(false)
    var virtualBass by mutableStateOf(false)
    var surroundEnhancement by mutableStateOf(false)
    var surroundStrength by mutableFloatStateOf(0f)
    var virtualSurround by mutableStateOf(false)
    var volumeBoost by mutableStateOf(false)
    var maxLoudness by mutableFloatStateOf(0f)

    fun load(scene: SceneParameters) {
        dialogueEnhancement = scene.dialogueEnhancement
        vocalEnhancement = scene.vocalEnhancement.toFloat()
        dialogueDucking = scene.dialogueDucking.toFloat()
        bassEnhancement = scene.bassEnhancement
        virtualBass = scene.virtualBass
        surroundEnhancement = scene.surroundEnhancement
        surroundStrength = scene.surroundStrength.toFloat()
        virtualSurround = scene.virtualSurround
        volumeBoost = scene.volumeBoost
        maxLoudness = scene.maxLoudness.toFloat()
    }

    fun toParameters() = SceneParameters(
        dialogueEnhancement = dialogueEnhancement,
        vocalEnhancement = vocalEnhancement.toDouble(),
        dialogueDucking = dialogueDucking.toDouble(),
        bassEnhancement = bassEnhancement,
        virtualBass = virtualBass,
        surroundEnhancement = surroundEnhancement,
        surroundStrength = surroundStrength.toDouble(),
        virtualSurround = virtualSurround,
        volumeBoost = volumeBoost,
        maxLoudness = maxLoudness.toDouble(),
    )

    fun reset() = load(SceneParameters())
}

/** Tuning 级参数：一套写所有 tuning，不随场景切换。 */
internal class TuningTunerState {
    var bassBoost by mutableFloatStateOf(0f)
    var bassWidth by mutableFloatStateOf(0f)
    var bassEnhancerCutoff by mutableFloatStateOf(100f)
    var bassExtractionCutoff by mutableFloatStateOf(120f)
    var virtualBassGain by mutableFloatStateOf(0f)
    var harmonic2 by mutableFloatStateOf(0f)
    var harmonic3 by mutableFloatStateOf(0f)
    var harmonic4 by mutableFloatStateOf(0f)
    var harmgainBase by mutableFloatStateOf(0f)
    var harmgain2 by mutableFloatStateOf(0f)
    var harmgain3 by mutableFloatStateOf(0f)
    var harmgain4 by mutableFloatStateOf(0f)
    var rolloffGain by mutableFloatStateOf(0f)
    var blendLinearGain by mutableFloatStateOf(0f)
    var mixFrequencyLow by mutableFloatStateOf(20f)
    var mixFrequencyHigh by mutableFloatStateOf(680f)
    var srcBandLow by mutableFloatStateOf(20f)
    var srcBandHigh by mutableFloatStateOf(120f)
    var mixBandLow by mutableFloatStateOf(20f)
    var mixBandHigh by mutableFloatStateOf(120f)
    var virtualBassMode by mutableIntStateOf(3)
    var frontAngle by mutableFloatStateOf(0f)
    var heightAngle by mutableFloatStateOf(0f)
    var surroundAngle by mutableFloatStateOf(0f)

    fun load(tuning: TuningParameters) {
        bassBoost = tuning.bassBoost.toFloat()
        bassWidth = tuning.bassWidth.toFloat()
        bassEnhancerCutoff = tuning.bassEnhancerCutoff.toFloat()
        bassExtractionCutoff = tuning.bassExtractionCutoff.toFloat()
        virtualBassGain = tuning.virtualBassGain.toFloat()
        harmonic2 = tuning.harmonic2.toFloat()
        harmonic3 = tuning.harmonic3.toFloat()
        harmonic4 = tuning.harmonic4.toFloat()
        harmgainBase = tuning.harmgainBase.toFloat()
        harmgain2 = tuning.harmgain2.toFloat()
        harmgain3 = tuning.harmgain3.toFloat()
        harmgain4 = tuning.harmgain4.toFloat()
        rolloffGain = tuning.rolloffGain.toFloat()
        blendLinearGain = tuning.blendLinearGain.toFloat()
        mixFrequencyLow = tuning.mixFrequencyLow.toFloat()
        mixFrequencyHigh = tuning.mixFrequencyHigh.toFloat()
        srcBandLow = tuning.sourceBandLow.toFloat()
        srcBandHigh = tuning.sourceBandHigh.toFloat()
        mixBandLow = tuning.mixBandLow.toFloat()
        mixBandHigh = tuning.mixBandHigh.toFloat()
        virtualBassMode = tuning.virtualBassMode
        frontAngle = tuning.frontAngle.toFloat()
        heightAngle = tuning.heightAngle.toFloat()
        surroundAngle = tuning.surroundAngle.toFloat()
    }

    fun toParameters(eqBands: List<EqBandConfiguration>) = TuningParameters(
        bassBoost = bassBoost.toDouble(),
        bassWidth = bassWidth.toDouble(),
        bassEnhancerCutoff = bassEnhancerCutoff.toDouble(),
        bassExtractionCutoff = bassExtractionCutoff.toDouble(),
        virtualBassGain = virtualBassGain.toDouble(),
        harmonic2 = harmonic2.toDouble(),
        harmonic3 = harmonic3.toDouble(),
        harmonic4 = harmonic4.toDouble(),
        harmgainBase = harmgainBase.toDouble(),
        harmgain2 = harmgain2.toDouble(),
        harmgain3 = harmgain3.toDouble(),
        harmgain4 = harmgain4.toDouble(),
        rolloffGain = rolloffGain.toDouble(),
        blendLinearGain = blendLinearGain.toDouble(),
        mixFrequencyLow = mixFrequencyLow.toDouble(),
        mixFrequencyHigh = mixFrequencyHigh.toDouble(),
        sourceBandLow = srcBandLow.toDouble(),
        sourceBandHigh = srcBandHigh.toDouble(),
        mixBandLow = mixBandLow.toDouble(),
        mixBandHigh = mixBandHigh.toDouble(),
        virtualBassMode = virtualBassMode,
        frontAngle = frontAngle.toDouble(),
        heightAngle = heightAngle.toDouble(),
        surroundAngle = surroundAngle.toDouble(),
        eqBands = eqBands,
    )
}

internal data class ProfileMeta(val id: String, val name: String, val group: String)

internal class TunerState {
    var outputMode by mutableIntStateOf(0)         // 0 外放，1 耳机
    var profileIndex by mutableIntStateOf(0)       // 当前场景
    var speakerUnified by mutableStateOf(false)    // 外放全局统一：外放所有场景共用一套
    var headphoneUnified by mutableStateOf(false)  // 耳机全局统一：耳机所有场景共用一套
    var profiles by mutableStateOf<List<ProfileMeta>>(emptyList())
        private set

    private val speakerScenes = mutableListOf<SceneTunerState>()
    private val headphoneScenes = mutableListOf<SceneTunerState>()
    // 各自输出模式下的统一场景：开启统一后所有场景共用它
    private val speakerUnifiedScene = SceneTunerState()
    private val headphoneUnifiedScene = SceneTunerState()

    val speakerTuning = TuningTunerState()
    val headphoneTuning = TuningTunerState()

    /** 当前输出模式是否处于全局统一。 */
    private val unified: Boolean
        get() = if (outputMode == 0) speakerUnified else headphoneUnified

    private val unifiedScene: SceneTunerState
        get() = if (outputMode == 0) speakerUnifiedScene else headphoneUnifiedScene

    private val currentScene: SceneTunerState
        get() {
            if (unified) return unifiedScene
            val list = if (outputMode == 0) speakerScenes else headphoneScenes
            if (list.isEmpty()) return unifiedScene
            return list[profileIndex.coerceIn(0, list.lastIndex)]
        }

    private val currentTuning: TuningTunerState
        get() = if (outputMode == 0) speakerTuning else headphoneTuning

    // 场景级参数：随 Profile 切换
    var dialogueEnhancement: Boolean get() = currentScene.dialogueEnhancement; set(v) { currentScene.dialogueEnhancement = v }
    var vocalEnhancement: Float get() = currentScene.vocalEnhancement; set(v) { currentScene.vocalEnhancement = v }
    var dialogueDucking: Float get() = currentScene.dialogueDucking; set(v) { currentScene.dialogueDucking = v }
    var bassEnhancement: Boolean get() = currentScene.bassEnhancement; set(v) { currentScene.bassEnhancement = v }
    var virtualBass: Boolean get() = currentScene.virtualBass; set(v) { currentScene.virtualBass = v }
    var surroundEnhancement: Boolean get() = currentScene.surroundEnhancement; set(v) { currentScene.surroundEnhancement = v }
    var surroundStrength: Float get() = currentScene.surroundStrength; set(v) { currentScene.surroundStrength = v }
    var virtualSurround: Boolean get() = currentScene.virtualSurround; set(v) { currentScene.virtualSurround = v }
    var volumeBoost: Boolean get() = currentScene.volumeBoost; set(v) { currentScene.volumeBoost = v }
    var maxLoudness: Float get() = currentScene.maxLoudness; set(v) { currentScene.maxLoudness = v }

    // Tuning 级参数：不随 Profile 切换
    var bassBoost: Float get() = currentTuning.bassBoost; set(v) { currentTuning.bassBoost = v }
    var bassWidth: Float get() = currentTuning.bassWidth; set(v) { currentTuning.bassWidth = v }
    var bassEnhancerCutoff: Float get() = currentTuning.bassEnhancerCutoff; set(v) { currentTuning.bassEnhancerCutoff = v }
    var bassExtractionCutoff: Float get() = currentTuning.bassExtractionCutoff; set(v) { currentTuning.bassExtractionCutoff = v }
    var virtualBassGain: Float get() = currentTuning.virtualBassGain; set(v) { currentTuning.virtualBassGain = v }
    var harmonic2: Float get() = currentTuning.harmonic2; set(v) { currentTuning.harmonic2 = v }
    var harmonic3: Float get() = currentTuning.harmonic3; set(v) { currentTuning.harmonic3 = v }
    var harmonic4: Float get() = currentTuning.harmonic4; set(v) { currentTuning.harmonic4 = v }
    var harmgainBase: Float get() = currentTuning.harmgainBase; set(v) { currentTuning.harmgainBase = v }
    var harmgain2: Float get() = currentTuning.harmgain2; set(v) { currentTuning.harmgain2 = v }
    var harmgain3: Float get() = currentTuning.harmgain3; set(v) { currentTuning.harmgain3 = v }
    var harmgain4: Float get() = currentTuning.harmgain4; set(v) { currentTuning.harmgain4 = v }
    var rolloffGain: Float get() = currentTuning.rolloffGain; set(v) { currentTuning.rolloffGain = v }
    var blendLinearGain: Float get() = currentTuning.blendLinearGain; set(v) { currentTuning.blendLinearGain = v }
    var mixFrequencyLow: Float get() = currentTuning.mixFrequencyLow; set(v) { currentTuning.mixFrequencyLow = v }
    var mixFrequencyHigh: Float get() = currentTuning.mixFrequencyHigh; set(v) { currentTuning.mixFrequencyHigh = v }
    var srcBandLow: Float get() = currentTuning.srcBandLow; set(v) { currentTuning.srcBandLow = v }
    var srcBandHigh: Float get() = currentTuning.srcBandHigh; set(v) { currentTuning.srcBandHigh = v }
    var mixBandLow: Float get() = currentTuning.mixBandLow; set(v) { currentTuning.mixBandLow = v }
    var mixBandHigh: Float get() = currentTuning.mixBandHigh; set(v) { currentTuning.mixBandHigh = v }
    var virtualBassMode: Int get() = currentTuning.virtualBassMode; set(v) { currentTuning.virtualBassMode = v }
    var frontAngle: Float get() = currentTuning.frontAngle; set(v) { currentTuning.frontAngle = v }
    var heightAngle: Float get() = currentTuning.heightAngle; set(v) { currentTuning.heightAngle = v }
    var surroundAngle: Float get() = currentTuning.surroundAngle; set(v) { currentTuning.surroundAngle = v }

    var resetSignal by mutableIntStateOf(0)

    /** 选择场景：只关闭当前输出模式的统一开关，另一个输出模式不受影响。 */
    fun selectProfile(index: Int) {
        if (outputMode == 0) speakerUnified = false else headphoneUnified = false
        profileIndex = index
    }

    /** 切换当前输出模式的全局统一：以当前场景为蓝本，让该模式所有场景共用一套。 */
    fun toggleGlobalUnified() {
        val enabled = unified
        if (enabled) {
            // 关闭统一：把统一的那套值写回当前模式的所有场景
            val scene = unifiedScene.toParameters()
            val list = if (outputMode == 0) speakerScenes else headphoneScenes
            list.forEach { it.load(scene) }
        } else {
            // 开启统一：以当前场景为蓝本
            unifiedScene.load(currentScene.toParameters())
        }
        if (outputMode == 0) speakerUnified = !enabled else headphoneUnified = !enabled
    }

    fun profileConfigurations(): List<ProfileConfiguration> {
        if (profiles.isEmpty()) {
            return listOf(ProfileConfiguration("0", "Dynamic", "default", SceneParameters(), SceneParameters()))
        }
        val speakerScene = if (speakerUnified) speakerUnifiedScene.toParameters() else null
        val headphoneScene = if (headphoneUnified) headphoneUnifiedScene.toParameters() else null
        return profiles.mapIndexed { index, meta ->
            val speaker = speakerScene
                ?: speakerScenes.getOrNull(index)?.toParameters() ?: SceneParameters()
            val headphone = headphoneScene
                ?: headphoneScenes.getOrNull(index)?.toParameters() ?: SceneParameters()
            ProfileConfiguration(meta.id, meta.name, meta.group, speaker, headphone)
        }
    }

    fun speakerTuningParameters(eqBands: List<EqBandConfiguration>) =
        speakerTuning.toParameters(eqBands)

    fun headphoneTuningParameters(eqBands: List<EqBandConfiguration>): TuningParameters =
        headphoneTuning.toParameters(eqBands)

    fun apply(configuration: TuningConfiguration) {
        profiles = configuration.profiles.map { ProfileMeta(it.id, it.name, it.group) }
        speakerScenes.clear()
        headphoneScenes.clear()
        configuration.profiles.forEach { profile ->
            speakerScenes += SceneTunerState().also { it.load(profile.speaker) }
            headphoneScenes += SceneTunerState().also { it.load(profile.headphone) }
        }
        speakerUnified = configuration.speakerUnified
        headphoneUnified = configuration.headphoneUnified
        if (configuration.profiles.isNotEmpty()) {
            speakerUnifiedScene.load(configuration.profiles.first().speaker)
            headphoneUnifiedScene.load(configuration.profiles.first().headphone)
        }
        speakerTuning.load(configuration.speakerTuning)
        headphoneTuning.load(configuration.headphoneTuning)
        if (profileIndex !in profiles.indices) profileIndex = 0
        resetSignal++
    }

    fun reset() {
        if (unified) unifiedScene.reset() else currentScene.reset()
        resetSignal++
    }
}

@Composable
internal fun TunerPage(state: TunerState) {
    // 能力未知时回退到"全部展示"，保持旧设备/旧安装的行为不变。
    val caps = LocalTunerSession.current?.capabilities ?: DolbyCapabilities.ALL
    PageScaffold(
        title = "音效调音",
        largeTitle = "音效调音",
        bottomContent = {
            // HyperIsland 的「通知 / Toast」分段控件：这里承载「外放 / 耳机」。
            PageTabRow(
                tabs = listOf("外放", "耳机"),
                selectedIndex = state.outputMode,
                onSelect = { state.outputMode = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        },
    ) {
        item { ProfileSelectorRow(state = state) }

        item { DialogueSection(state = state, caps = caps) }

        if (caps.bassEnhancer) item {
            TunerGroup(
                title = "低音增强",
                summary = "提升低频能量与下潜",
                checked = state.bassEnhancement,
                onCheckedChange = { state.bassEnhancement = it },
            ) {
                TunerSlider(
                    title = "低频强度",
                    value = state.bassBoost,
                    defaultValue = 0f,
                    range = 0f..100f,
                    onValueChange = { state.bassBoost = it },
                )
                TunerSlider(
                    title = "增强宽度",
                    value = state.bassWidth,
                    defaultValue = 0f,
                    range = 0f..30f,
                    onValueChange = { state.bassWidth = it },
                )
                TunerFrequencyRow(
                    title = "增强分频点",
                    options = CUTOFF_FREQS,
                    value = state.bassEnhancerCutoff,
                    allowInput = true,
                    onValueChange = { state.bassEnhancerCutoff = it },
                )
                TunerFrequencyRow(
                    title = "提取分频点",
                    options = CUTOFF_FREQS,
                    value = state.bassExtractionCutoff,
                    allowInput = true,
                    onValueChange = { state.bassExtractionCutoff = it },
                )
            }
        }

        if (caps.virtualBass) item {
            TunerGroup(
                title = "虚拟低音",
                summary = "用谐波补出听感上的超低频",
                checked = state.virtualBass,
                onCheckedChange = { state.virtualBass = it },
            ) {
                TunerSlider(
                    title = "总强度",
                    value = state.virtualBassGain,
                    defaultValue = 0f,
                    range = 0f..100f,
                    onValueChange = { state.virtualBassGain = it },
                )
                if (caps.virtualBassSubgains) {
                    TunerSlider(
                        title = "二次谐波（分量）",
                        value = state.harmonic2,
                        defaultValue = 0f,
                        range = -50f..50f,
                        onValueChange = { state.harmonic2 = it },
                    )
                    TunerSlider(
                        title = "三次谐波（分量）",
                        value = state.harmonic3,
                        defaultValue = 0f,
                        range = -50f..50f,
                        onValueChange = { state.harmonic3 = it },
                    )
                    TunerSlider(
                        title = "四次谐波（分量）",
                        value = state.harmonic4,
                        defaultValue = 0f,
                        range = -50f..50f,
                        onValueChange = { state.harmonic4 = it },
                    )
                }
                // harmgains / 谐波增益
                if (caps.virtualBassHarmgains) TunerSlider(
                    title = "基频分量",
                    value = state.harmgainBase,
                    defaultValue = 0f,
                    range = -50f..50f,
                    onValueChange = { state.harmgainBase = it },
                )
                if (caps.virtualBassHarmgains) TunerSlider(
                    title = "二次谐波",
                    value = state.harmgain2,
                    defaultValue = 0f,
                    range = -50f..50f,
                    onValueChange = { state.harmgain2 = it },
                )
                if (caps.virtualBassHarmgains) TunerSlider(
                    title = "三次谐波",
                    value = state.harmgain3,
                    defaultValue = 0f,
                    range = -50f..50f,
                    onValueChange = { state.harmgain3 = it },
                )
                if (caps.virtualBassHarmgains) TunerSlider(
                    title = "四次谐波",
                    value = state.harmgain4,
                    defaultValue = 0f,
                    range = -50f..50f,
                    onValueChange = { state.harmgain4 = it },
                )
                if (caps.virtualBassRolloff) TunerSlider(
                    title = "滚降增益",
                    value = state.rolloffGain,
                    defaultValue = 0f,
                    range = -50f..50f,
                    onValueChange = { state.rolloffGain = it },
                )
                if (caps.virtualBassBlendLinear) TunerSlider(
                    title = "混合线性增益",
                    value = state.blendLinearGain,
                    defaultValue = 0f,
                    range = 0f..100f,
                    showInput = false,
                    onValueChange = { state.blendLinearGain = it },
                )
                TunerFrequencyRow(
                    title = "初始叠加频段",
                    options = CUTOFF_FREQS,
                    value = state.mixFrequencyLow,
                    allowInput = true,
                    onValueChange = { state.mixFrequencyLow = it },
                )
                TunerFrequencyRow(
                    title = "末端叠加频段",
                    options = CUTOFF_FREQS,
                    value = state.mixFrequencyHigh,
                    allowInput = true,
                    onValueChange = { state.mixFrequencyHigh = it },
                )
                TunerFrequencyRow(
                    title = "源频段下限",
                    options = BAND_FREQS,
                    value = state.srcBandLow,
                    allowInput = true,
                    onValueChange = { state.srcBandLow = it },
                )
                TunerFrequencyRow(
                    title = "源频段上限",
                    options = BAND_FREQS,
                    value = state.srcBandHigh,
                    allowInput = true,
                    onValueChange = { state.srcBandHigh = it },
                )
                TunerFrequencyRow(
                    title = "混合频段下限",
                    options = BAND_FREQS,
                    value = state.mixBandLow,
                    allowInput = true,
                    onValueChange = { state.mixBandLow = it },
                )
                TunerFrequencyRow(
                    title = "混合频段上限",
                    options = BAND_FREQS,
                    value = state.mixBandHigh,
                    allowInput = true,
                    onValueChange = { state.mixBandHigh = it },
                )
                if (caps.virtualBassMode && state.outputMode == 1) {
                    TunerChoiceRow(
                        title = "虚拟低音模式",
                        value = state.virtualBassMode,
                        options = listOf(0, 1, 2, 3),
                        onValueChange = { state.virtualBassMode = it },
                    )
                }
            }
        }

        if (caps.surround) item {
            TunerGroup(
                title = "环绕增强",
                summary = "强化侧后方声像的包围感",
                checked = state.surroundEnhancement,
                onCheckedChange = { state.surroundEnhancement = it },
            ) {
                TunerSlider(
                    title = "环绕强度",
                    value = state.surroundStrength,
                    defaultValue = 0f,
                    range = 0f..100f,
                    onValueChange = { state.surroundStrength = it },
                )
            }
        }

        if (caps.virtualizerAngles) item {
            TunerGroup(
                title = "虚拟环绕",
                summary = "把双声道撑成环绕声场",
                checked = state.virtualSurround,
                onCheckedChange = { state.virtualSurround = it },
            ) {
                TunerSlider(
                    title = "前置角度",
                    value = state.frontAngle,
                    defaultValue = 0f,
                    range = 0f..100f,
                    onValueChange = { state.frontAngle = it },
                )
                TunerSlider(
                    title = "高度角度",
                    value = state.heightAngle,
                    defaultValue = 0f,
                    range = 0f..100f,
                    onValueChange = { state.heightAngle = it },
                )
                TunerSlider(
                    title = "环绕角度",
                    value = state.surroundAngle,
                    defaultValue = 0f,
                    range = 0f..100f,
                    onValueChange = { state.surroundAngle = it },
                )
            }
        }

        if (caps.volumeBoost) item {
            TunerGroup(
                title = "音量增强",
                summary = "抬高整体响度上限",
                checked = state.volumeBoost,
                onCheckedChange = { state.volumeBoost = it },
            ) {
                TunerSlider(
                    title = "最大响度",
                    value = state.maxLoudness,
                    defaultValue = 0f,
                    range = 0f..100f,
                    onValueChange = { state.maxLoudness = it },
                )
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

/** 场景选择层：位于「外放 / 耳机」之下；显示设备真实存在的 Profile，并提供「全局统一」。 */
@Composable
private fun ProfileSelectorRow(state: TunerState) {
    // 只作用于当前输出模式的统一开关
    val unified = if (state.outputMode == 0) state.speakerUnified else state.headphoneUnified
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        ProfileChip(
            text = if (unified) "全局统一 · 开" else "全局统一",
            selected = unified,
            onClick = { state.toggleGlobalUnified() },
        )
        Spacer(Modifier.width(8.dp))
        state.profiles.forEachIndexed { index, meta ->
            ProfileChip(
                text = displayProfileName(meta.name),
                selected = !unified && state.profileIndex == index,
                onClick = { state.selectProfile(index) },
            )
            Spacer(Modifier.width(8.dp))
        }
    }
}

/** 场景 chip：使用项目已移植的 Miuix Button，不自绘组件。 */
@Composable
private fun ProfileChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = if (selected) {
        ButtonDefaults.buttonColorsPrimary()
    } else {
        ButtonDefaults.buttonColors()
    }
    AppActionButton(
        onClick = onClick,
        colors = colors,
        minWidth = null,
        minHeight = null,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(text = text, fontSize = 14.sp)
    }
}

/** 把原厂英文场景名映射为中文；未在映射表内的名字保留原样。 */
private val PROFILE_NAME_ZH = mapOf(
    "dynamic" to "动态",
    "movie" to "电影",
    "music" to "音乐",
    "cinema" to "影院",
    "game" to "游戏",
    "game1" to "游戏 1",
    "game2" to "游戏 2",
    "voice" to "人声",
    "mobility" to "移动",
    "custom" to "自定义",
    "default" to "默认",
    "balanced" to "均衡",
    "detailed" to "细节",
    "spatializer" to "空间音频",
)

private fun displayProfileName(name: String): String {
    val raw = name.replace('_', ' ').trim()
    if (raw.isEmpty()) return "默认场景"
    // 整名命中优先，其次逐段翻译（如 "Game 1"）
    PROFILE_NAME_ZH[raw.lowercase()]?.let { return it }
    return raw.split(Regex("\\s+")).joinToString(" ") { part ->
        PROFILE_NAME_ZH[part.lowercase()] ?: part
    }
}

/**
 * 一个开关 + 一张子卡片：开关打开时子卡片从开关卡片正下方整张长出来，
 * 关闭时缩回开关卡片内部，逻辑与「对白增强 / 人声增强」一致。
 */
@Composable
private fun TunerGroup(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String? = title,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        PageCard(label = null) {
            PreferenceSwitch(
                title = title,
                summary = null,
                icon = null,
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
        VocalReveal(visible = checked) { progress ->
            PageCard(
                label = label,
                cornerRadius = 18.dp + 8.dp * (1f - progress),
                content = content,
            )
        }
    }
}

/**
 * 对白增强：开关打开后，人声增强 / 压背景 从开关卡片正下方整张长出来。
 */
@Composable
private fun DialogueSection(state: TunerState, caps: DolbyCapabilities) {
    if (!caps.dialogue) return
    TunerGroup(
        title = "对白增强",
        summary = "开启提高人声存在感",
        checked = state.dialogueEnhancement,
        onCheckedChange = { state.dialogueEnhancement = it },
        label = "对白",
    ) {
        TunerSlider(
            title = "人声增强",
            value = state.vocalEnhancement,
            defaultValue = DEFAULT_VOCAL_ENHANCEMENT,
            range = 0f..12f,
            onValueChange = { state.vocalEnhancement = it },
        )
        TunerSlider(
            title = "压背景",
            value = state.dialogueDucking,
            defaultValue = 0f,
            range = 0f..12f,
            onValueChange = { state.dialogueDucking = it },
        )
    }
}

/**
 * 通用参数行：滑动条固定在 [range]（决定中间 / 两端的滑动手感），
 * 行尾「数值 + 恢复 + 箭头」；[showInput] 打开时点行呼出数值窗口。
 *
 * 输入法范围：非负参数 0..999，负区间参数 -999..999，写入值原样保留；
 * 用户一拖滑动条，值就被滑动条位置覆盖回 [range] 内。
 */
@Composable
private fun TunerSlider(
    title: String,
    value: Float,
    defaultValue: Float,
    range: ClosedFloatingPointRange<Float>,
    showInput: Boolean = true,
    onValueChange: (Float) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    val sliderValue = value.coerceIn(range)
    val inputRange = if (range.start < 0f) -999f..999f else 0f..999f

    SliderPreference(
        title = title,
        value = sliderValue,
        valueText = null,
        valueRange = range,
        steps = (range.endInclusive - range.start).roundToInt() - 1,
        endActions = {
            SliderResetAction(
                valueText = value.roundToInt().toString(),
                visible = abs(value - defaultValue) > ALPHA_EPSILON,
                onClick = { onValueChange(defaultValue) },
            )
        },
        hapticEffect = SliderDefaults.SliderHapticEffect.None,
        insideMargin = SettingsItemMargin,
        onClick = if (showInput) ({ showDialog = true }) else null,
        onValueChange = { onValueChange(it.coerceIn(range)) },
        onValueChangeFinished = {},
    )

    if (showInput) {
        TunerValueDialog(
            show = showDialog,
            title = title,
            value = value,
            inputRange = inputRange,
            onDismiss = { showDialog = false },
            onSave = {
                onValueChange(it)
                showDialog = false
            },
        )
    }
}

/** 仅提供固定选项，不弹键盘；当前用于耳机 virtual-bass-mode。 */
@Composable
private fun TunerChoiceRow(
    title: String,
    value: Int,
    options: List<Int>,
    onValueChange: (Int) -> Unit,
) {
    val expanded = remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = rememberGlassPopupAnchor()
    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() },
        title = title,
        endActions = {
            Row(
                modifier = Modifier.glassPopupAnchorValue(anchor),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = value.toString(),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = MiuixIcons.Basic.ArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(width = 10.dp, height = 16.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        },
        insideMargin = SettingsItemMargin,
        onClick = { expanded.value = true },
    )
    GlassOptionPopup(expanded, bounds, anchor) {
        options.forEach { option ->
            GlassPopupItem(
                text = option.toString(),
                selected = value == option,
                onClick = {
                    expanded.value = false
                    onValueChange(option)
                },
            )
        }
    }
}

/** 频率档位行：点行展开 20 档低频浮层；[allowInput] 时浮层末尾再给一个「手动输入…」。 */
@Composable
private fun TunerFrequencyRow(
    title: String,
    options: List<Int>,
    value: Float,
    allowInput: Boolean,
    onValueChange: (Float) -> Unit,
) {
    val expanded = remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = rememberGlassPopupAnchor()
    var showDialog by remember { mutableStateOf(false) }

    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() },
        title = title,
        endActions = {
            Row(
                modifier = Modifier.glassPopupAnchorValue(anchor),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${value.roundToInt()} Hz",
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = MiuixIcons.Basic.ArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(width = 10.dp, height = 16.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        },
        insideMargin = SettingsItemMargin,
        onClick = { expanded.value = true },
    )

    GlassOptionPopup(expanded, bounds, anchor) {
        options.forEach { hz ->
            GlassPopupItem(
                text = "$hz Hz",
                selected = abs(value - hz) < 0.5f,
                onClick = {
                    expanded.value = false
                    onValueChange(hz.toFloat())
                },
            )
        }
        if (allowInput) {
            GlassPopupItem(
                text = "手动输入…",
                selected = false,
                onClick = {
                    expanded.value = false
                    showDialog = true
                },
            )
        }
    }

    if (allowInput) {
        TunerValueDialog(
            show = showDialog,
            title = title,
            value = value,
            inputRange = 0f..1200f,
            onDismiss = { showDialog = false },
            onSave = {
                onValueChange(it)
                showDialog = false
            },
        )
    }
}

/** 整数数值窗口：开放 [inputRange]，保存时按 1 步进吸附。 */
@Composable
private fun TunerValueDialog(
    show: Boolean,
    title: String,
    value: Float,
    inputRange: ClosedFloatingPointRange<Float>,
    onDismiss: () -> Unit,
    onSave: (Float) -> Unit,
) {
    SliderValueInputDialog(
        show = show,
        title = title,
        value = value,
        valueRange = inputRange,
        steps = (inputRange.endInclusive - inputRange.start).roundToInt() - 1,
        onDismiss = onDismiss,
        onSave = onSave,
    )
}

/**
 * 灵动岛式展开：从父卡片正中间的正下方生长。
 *
 * 缩放原点固定在子卡片顶边中点，配合上浮位移、由模糊到清晰与大弹簧回弹，
 * 收起时按相反顺序缩回父卡片内部。
 */
@Composable
private fun VocalReveal(visible: Boolean, content: @Composable (Float) -> Unit) {
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    LaunchedEffect(visible) {
        progress.animateTo(
            targetValue = if (visible) 1f else 0f,
            animationSpec = if (visible) {
                spring(dampingRatio = 0.62f, stiffness = 380f)
            } else {
                spring(dampingRatio = 1f, stiffness = 560f)
            },
        )
    }
    val value = progress.value

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 340f),
            expandFrom = Alignment.Top,
        ),
        exit = shrinkVertically(
            animationSpec = spring(dampingRatio = 1f, stiffness = 560f),
            shrinkTowards = Alignment.Top,
        ),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 16.dp)
                .graphicsLayer {
                    val scale = 0.52f + 0.48f * value
                    scaleX = scale
                    scaleY = scale
                    translationY = -22.dp.toPx() * (1f - value)
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    alpha = value.coerceIn(0f, 1f)
                }
                .blur((24.dp * (1f - value)).coerceAtLeast(0.dp))
                .drawBehind {
                    if (value in 0.01f..0.99f) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF8AB6FF).copy(alpha = 0.14f * (1f - value)),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width / 2f, 0f),
                                radius = size.width * (0.25f + value * 0.75f),
                            ),
                        )
                    }
                },
        ) {
            content(value)
        }
    }
}
