package io.github.HyperTune.compose.page

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.HyperTune.compose.backend.DolbyCapabilities
import io.github.HyperTune.R
import io.github.HyperTune.compose.backend.EqBandConfiguration
import io.github.HyperTune.compose.backend.IeqBandConfiguration
import io.github.HyperTune.compose.backend.IeqPresetConfiguration
import io.github.HyperTune.compose.backend.isHiddenProfile
import io.github.HyperTune.compose.backend.LocalTunerSession
import io.github.HyperTune.compose.backend.ProfileConfiguration
import io.github.HyperTune.compose.backend.RegulatorParameters
import io.github.HyperTune.compose.backend.SibilanceAmounts
import io.github.HyperTune.compose.backend.SIBILANCE_BAND_COUNT
import io.github.HyperTune.compose.backend.SIBILANCE_AMOUNT_TAGS
import io.github.HyperTune.compose.backend.SIBILANCE_CHANNEL_LABELS
import io.github.HyperTune.compose.backend.PORTABLE_DEFAULT_FREQUENCIES
import io.github.HyperTune.compose.backend.SceneParameters
import io.github.HyperTune.compose.backend.TuningConfiguration
import io.github.HyperTune.compose.backend.TuningParameters
import io.github.HyperTune.compose.backend.VIRTUALIZER_BAND_FREQUENCIES
import io.github.HyperTune.compose.component.AppActionButton
import io.github.HyperTune.compose.component.AppCard
import io.github.HyperTune.compose.component.DetailPage
import io.github.HyperTune.compose.component.PageDropdownPreference
import io.github.HyperTune.compose.component.SectionTitle
import io.github.HyperTune.compose.component.ImpactBus
import io.github.HyperTune.compose.component.ImpactCard
import io.github.HyperTune.compose.component.rememberImpactBus
import io.github.HyperTune.compose.component.GlassOptionPopup
import io.github.HyperTune.compose.component.PageTabRow
import io.github.HyperTune.compose.component.ParamHelpButton
import io.github.HyperTune.compose.component.ParamHelpInfo
import io.github.HyperTune.compose.component.ParamHelps
import io.github.HyperTune.compose.component.PreferenceSwitch
import io.github.HyperTune.compose.component.SettingsItemMargin
import io.github.HyperTune.compose.component.SliderResetAction
import io.github.HyperTune.compose.component.SliderValueInputDialog
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import io.github.HyperTune.compose.component.bouncy.SliderDefaults
import io.github.HyperTune.compose.component.bouncy.BouncySliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val DEFAULT_VOCAL_ENHANCEMENT = 8f
private const val ALPHA_EPSILON = 0.01f

/** 虚拟器起始频段/Bin 的 30 个候选频率（ISO 1/3 倍频程，20 - 16000 Hz）。 */
private val VIRTUALIZER_FREQS: List<Int> = VIRTUALIZER_BAND_FREQUENCIES.map { it.toInt() }

/** 详情页起始频段的 10 个候选项（取 EQ 10 段参考频率）。 */
private val VIRTUALIZER_BAND_10: List<Int> = PORTABLE_DEFAULT_FREQUENCIES.map { it.toInt() }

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
 * 音效页的可调参数；由 TunerSession 与真实 DAX XML 双向同步，生效后立即实时应用。
 *
 * 所有带输入法的参数：滑动条固定在一个物理范围内，输入法可写入超出该范围的值，
 * 写入后原样保留，直到用户再次拖动滑动条才被滑动条位置覆盖。
 */
/** 场景级参数：随当前 Profile 切换；外放 / 耳机各一套。 */
internal class SceneTunerState {
    // IEQ（场景级）
    var ieqEnable by mutableStateOf(false)
    var ieqAmount by mutableFloatStateOf(0f)
    var ieqPreset by mutableStateOf("ieq_balanced")
    var dialogueEnhancement by mutableStateOf(false)
    var vocalEnhancement by mutableFloatStateOf(DEFAULT_VOCAL_ENHANCEMENT)
    var dialogueDucking by mutableFloatStateOf(0f)
    var bassEnhancement by mutableStateOf(false)
    var virtualBass by mutableStateOf(false)
    var surroundEnhancement by mutableStateOf(false)
    var surroundStrength by mutableFloatStateOf(0f)
    var virtualSurround by mutableStateOf(false)
    // 音量增强：纯 0-100 滑条，无独立开关
    var maxLoudness by mutableFloatStateOf(0f)
    // 音量均衡器（场景级）
    var volumeLevelerEnabled by mutableStateOf(false)
    var volumeLevelerAmount by mutableFloatStateOf(0f)
    var volumeLevelerInTarget by mutableFloatStateOf(-256f)
    var volumeLevelerOutTarget by mutableFloatStateOf(-256f)
    // 听力保护（场景级）
    var hearingProtectionEnable by mutableStateOf(false)
    var hearingProtectionRmsAveraging by mutableFloatStateOf(6f)
    var hearingProtectionRmsAttenuation by mutableFloatStateOf(-256f)
    var hearingProtectionAttack by mutableFloatStateOf(900f)
    var hearingProtectionRelease by mutableFloatStateOf(1600f)
    // 耳机虚拟器（场景级）
    var headphoneVirtualizer by mutableStateOf(false)
    var headtrackingEnabled by mutableStateOf(false)
    var sourceDistance by mutableFloatStateOf(4f)
    var lrAngle by mutableFloatStateOf(45f)
    // 扬声器虚拟器起始频段 / 起始 Bin（场景级，直接写 Hz）
    var virtualizerStartBand by mutableFloatStateOf(0f)
    var virtualizerStartBin by mutableFloatStateOf(0f)

    fun load(scene: SceneParameters) {
        ieqEnable = scene.ieqEnable
        ieqAmount = scene.ieqAmount.toFloat()
        ieqPreset = scene.ieqPreset
        dialogueEnhancement = scene.dialogueEnhancement
        vocalEnhancement = scene.vocalEnhancement.toFloat()
        dialogueDucking = scene.dialogueDucking.toFloat()
        bassEnhancement = scene.bassEnhancement
        virtualBass = scene.virtualBass
        surroundEnhancement = scene.surroundEnhancement
        surroundStrength = scene.surroundStrength.toFloat()
        virtualSurround = scene.virtualSurround
        maxLoudness = scene.maxLoudness.toFloat()
        volumeLevelerEnabled = scene.volumeLevelerEnabled
        volumeLevelerAmount = scene.volumeLevelerAmount.toFloat()
        volumeLevelerInTarget = scene.volumeLevelerInTarget.toFloat()
        volumeLevelerOutTarget = scene.volumeLevelerOutTarget.toFloat()
        hearingProtectionEnable = scene.hearingProtectionEnable
        hearingProtectionRmsAveraging = scene.hearingProtectionRmsAveraging.toFloat()
        hearingProtectionRmsAttenuation = scene.hearingProtectionRmsAttenuation.toFloat()
        hearingProtectionAttack = scene.hearingProtectionAttack.toFloat()
        hearingProtectionRelease = scene.hearingProtectionRelease.toFloat()
        headphoneVirtualizer = scene.headphoneVirtualizer
        headtrackingEnabled = scene.headtrackingEnabled
        sourceDistance = scene.sourceDistance.toFloat()
        lrAngle = scene.lrAngle.toFloat()
        virtualizerStartBand = scene.virtualizerStartBand.toFloat()
        virtualizerStartBin = scene.virtualizerStartBin.toFloat()
    }

    fun toParameters() = SceneParameters(
        ieqEnable = ieqEnable,
        ieqAmount = ieqAmount.toDouble(),
        ieqPreset = ieqPreset,
        dialogueEnhancement = dialogueEnhancement,
        vocalEnhancement = vocalEnhancement.toDouble(),
        dialogueDucking = dialogueDucking.toDouble(),
        bassEnhancement = bassEnhancement,
        virtualBass = virtualBass,
        surroundEnhancement = surroundEnhancement,
        surroundStrength = surroundStrength.toDouble(),
        virtualSurround = virtualSurround,
        maxLoudness = maxLoudness.toDouble(),
        volumeLevelerEnabled = volumeLevelerEnabled,
        volumeLevelerAmount = volumeLevelerAmount.toDouble(),
        volumeLevelerInTarget = volumeLevelerInTarget.toDouble(),
        volumeLevelerOutTarget = volumeLevelerOutTarget.toDouble(),
        hearingProtectionEnable = hearingProtectionEnable,
        hearingProtectionRmsAveraging = hearingProtectionRmsAveraging.toDouble(),
        hearingProtectionRmsAttenuation = hearingProtectionRmsAttenuation.toDouble(),
        hearingProtectionAttack = hearingProtectionAttack.toDouble(),
        hearingProtectionRelease = hearingProtectionRelease.toDouble(),
        headphoneVirtualizer = headphoneVirtualizer,
        headtrackingEnabled = headtrackingEnabled,
        sourceDistance = sourceDistance.toDouble(),
        lrAngle = lrAngle.toDouble(),
        virtualizerStartBand = virtualizerStartBand.toDouble(),
        virtualizerStartBin = virtualizerStartBin.toDouble(),
    )

    fun reset() = load(SceneParameters())
}

/** Tuning 级参数：一套写所有 tuning，不随场景切换。 */
internal class TuningTunerState {
    // 调节器：总开关开启时强制三个子项全开（单一联动入口，load 与 UI 都走这里）。
    private var _regulatorEnable by mutableStateOf(false)
    var regulatorEnable: Boolean
        get() = _regulatorEnable
        set(value) {
            _regulatorEnable = value
            if (value) {
                speakerDistEnable = true
                sibilanceSuppressEnable = true
                aerophoneSuppressEnable = true
            }
        }
    var speakerDistEnable by mutableStateOf(false)
    var sibilanceSuppressEnable by mutableStateOf(false)
    var aerophoneSuppressEnable by mutableStateOf(false)
    // 齿音抑制四声道六段量（tuning 级，随外放/耳机切换）。
    var sibilanceAmounts by mutableStateOf(SibilanceAmounts())
    // 调节器新增参数：音色保留 / 压力量（可变长声道）/ 失真斜率 / 管乐器抑制量（可变长声道）。
    var timbrePreservation by mutableFloatStateOf(0f)
    var stressAmounts by mutableStateOf<List<Double>>(emptyList())
    var distortionSlope by mutableFloatStateOf(0f)
    var aerophoneAmounts by mutableStateOf<List<Double>>(emptyList())
    // 扬声器距离页：动态优化量 / 扬声器间隔（左/右）。
    var dynamicSpeakerOptimizationAmount by mutableFloatStateOf(0f)
    var speakerIntervals by mutableStateOf<List<Double>>(emptyList())
    // 多频段动态范围控制（MBDrc）：全频段分组 / 低音开关+调谐 / 中高频开关+调谐。
    var fullMbdrcBandGroup by mutableStateOf<List<Double>>(emptyList())
    var bassMbdrcEnable by mutableStateOf(false)
    var bassMbdrcTuning by mutableStateOf<List<Double>>(emptyList())
    var midTrebleMbdrcEnable by mutableStateOf(false)
    var midTrebleMbdrcTuning by mutableStateOf<List<Double>>(emptyList())

    var eqBands by mutableStateOf<List<EqBandConfiguration>>(emptyList())
    var bassExtractionEnable by mutableStateOf(false)
    var bassBoost by mutableFloatStateOf(0f)
    var bassWidth by mutableFloatStateOf(0f)
    var bassEnhancerCutoff by mutableFloatStateOf(100f)
    var bassExtractionCutoff by mutableFloatStateOf(120f)
    var virtualBassGain by mutableFloatStateOf(0f)
    var slopeGain by mutableFloatStateOf(0f)
    var harmonic2 by mutableFloatStateOf(0f)
    var harmonic3 by mutableFloatStateOf(0f)
    var harmonic4 by mutableFloatStateOf(0f)
    // 低音可变长数组（段数由原厂配置/用户添加决定）。
    var harmgains by mutableStateOf<List<Double>>(emptyList())
    var compressorTuning by mutableStateOf<List<Double>>(emptyList())
    var hybgains by mutableStateOf<List<Double>>(emptyList())
    var mixFrequencies by mutableStateOf<List<Double>>(emptyList())
    var blendLinearSeparated by mutableStateOf<List<Double>>(emptyList())
    var rolloffGain by mutableFloatStateOf(0f)
    var blendLinearGain by mutableFloatStateOf(0f)
    var srcBandLow by mutableFloatStateOf(20f)
    var srcBandHigh by mutableFloatStateOf(120f)
    var mixBandLow by mutableFloatStateOf(20f)
    var mixBandHigh by mutableFloatStateOf(120f)
    var virtualBassMode by mutableIntStateOf(3)
    // 虚拟器模式（speaker-virtualizer-mode，tuning 级，0-4）。
    var speakerVirtualizerMode by mutableIntStateOf(3)
    var frontAngle by mutableFloatStateOf(0f)
    var heightAngle by mutableFloatStateOf(0f)
    var surroundAngle by mutableFloatStateOf(0f)
    // 扬声器虚拟器角度（tuning 级）
    var speakerBaseAngle by mutableFloatStateOf(0f)
    var rearHeightAngle by mutableFloatStateOf(0f)
    var rearSurroundAngle by mutableFloatStateOf(0f)

    fun load(tuning: TuningParameters) {
        // 子项先按配置还原，再赋值总开关：总开时 setter 会把三个子项强制置 true。
        speakerDistEnable = tuning.regulator.speakerDistEnable
        sibilanceSuppressEnable = tuning.regulator.sibilanceSuppressEnable
        aerophoneSuppressEnable = tuning.regulator.aerophoneSuppressEnable
        sibilanceAmounts = tuning.regulator.sibilanceAmounts.normalized()
        timbrePreservation = tuning.regulator.timbrePreservation.toFloat()
        stressAmounts = tuning.regulator.stressAmounts
        distortionSlope = tuning.regulator.distortionSlope.toFloat()
        aerophoneAmounts = tuning.regulator.aerophoneAmounts
        dynamicSpeakerOptimizationAmount = tuning.dynamicSpeakerOptimizationAmount.toFloat()
        speakerIntervals = tuning.speakerIntervals
        fullMbdrcBandGroup = tuning.fullMbdrcBandGroup
        bassMbdrcEnable = tuning.bassMbdrcEnable
        bassMbdrcTuning = tuning.bassMbdrcTuning
        midTrebleMbdrcEnable = tuning.midTrebleMbdrcEnable
        midTrebleMbdrcTuning = tuning.midTrebleMbdrcTuning
        regulatorEnable = tuning.regulator.regulatorEnable
        eqBands = tuning.eqBands
        bassExtractionEnable = tuning.bassExtractionEnable
        bassBoost = tuning.bassBoost.toFloat()
        bassWidth = tuning.bassWidth.toFloat()
        bassEnhancerCutoff = tuning.bassEnhancerCutoff.toFloat()
        bassExtractionCutoff = tuning.bassExtractionCutoff.toFloat()
        virtualBassGain = tuning.virtualBassGain.toFloat()
        slopeGain = tuning.slopeGain.toFloat()
        harmonic2 = tuning.harmonic2.toFloat()
        harmonic3 = tuning.harmonic3.toFloat()
        harmonic4 = tuning.harmonic4.toFloat()
        harmgains = tuning.harmgains
        compressorTuning = tuning.compressorTuning
        hybgains = tuning.hybgains
        mixFrequencies = tuning.mixFrequencies
        blendLinearSeparated = tuning.blendLinearSeparated
        rolloffGain = tuning.rolloffGain.toFloat()
        blendLinearGain = tuning.blendLinearGain.toFloat()
        srcBandLow = tuning.sourceBandLow.toFloat()
        srcBandHigh = tuning.sourceBandHigh.toFloat()
        mixBandLow = tuning.mixBandLow.toFloat()
        mixBandHigh = tuning.mixBandHigh.toFloat()
        virtualBassMode = tuning.virtualBassMode
        speakerVirtualizerMode = tuning.speakerVirtualizerMode
        frontAngle = tuning.frontAngle.toFloat()
        heightAngle = tuning.heightAngle.toFloat()
        surroundAngle = tuning.surroundAngle.toFloat()
        speakerBaseAngle = tuning.speakerBaseAngle.toFloat()
        rearHeightAngle = tuning.rearHeightAngle.toFloat()
        rearSurroundAngle = tuning.rearSurroundAngle.toFloat()
    }

    fun toParameters(eqBands: List<EqBandConfiguration> = this.eqBands) = TuningParameters(
        regulator = RegulatorParameters(
            regulatorEnable = regulatorEnable,
            speakerDistEnable = if (regulatorEnable) true else speakerDistEnable,
            sibilanceSuppressEnable = if (regulatorEnable) true else sibilanceSuppressEnable,
            aerophoneSuppressEnable = if (regulatorEnable) true else aerophoneSuppressEnable,
            sibilanceAmounts = sibilanceAmounts,
            timbrePreservation = timbrePreservation.toDouble(),
            stressAmounts = stressAmounts,
            distortionSlope = distortionSlope.toDouble(),
            aerophoneAmounts = aerophoneAmounts,
        ),
        dynamicSpeakerOptimizationAmount = dynamicSpeakerOptimizationAmount.toDouble(),
        speakerIntervals = speakerIntervals,
        fullMbdrcBandGroup = fullMbdrcBandGroup,
        bassMbdrcEnable = bassMbdrcEnable,
        bassMbdrcTuning = bassMbdrcTuning,
        midTrebleMbdrcEnable = midTrebleMbdrcEnable,
        midTrebleMbdrcTuning = midTrebleMbdrcTuning,
        bassExtractionEnable = bassExtractionEnable,
        bassBoost = bassBoost.toDouble(),
        bassWidth = bassWidth.toDouble(),
        bassEnhancerCutoff = bassEnhancerCutoff.toDouble(),
        bassExtractionCutoff = bassExtractionCutoff.toDouble(),
        virtualBassGain = virtualBassGain.toDouble(),
        slopeGain = slopeGain.toDouble(),
        harmonic2 = harmonic2.toDouble(),
        harmonic3 = harmonic3.toDouble(),
        harmonic4 = harmonic4.toDouble(),
        harmgains = harmgains,
        compressorTuning = compressorTuning,
        hybgains = hybgains,
        mixFrequencies = mixFrequencies,
        blendLinearSeparated = blendLinearSeparated,
        rolloffGain = rolloffGain.toDouble(),
        blendLinearGain = blendLinearGain.toDouble(),
        sourceBandLow = srcBandLow.toDouble(),
        sourceBandHigh = srcBandHigh.toDouble(),
        mixBandLow = mixBandLow.toDouble(),
        mixBandHigh = mixBandHigh.toDouble(),
        virtualBassMode = virtualBassMode,
        speakerVirtualizerMode = speakerVirtualizerMode,
        frontAngle = frontAngle.toDouble(),
        heightAngle = heightAngle.toDouble(),
        surroundAngle = surroundAngle.toDouble(),
        speakerBaseAngle = speakerBaseAngle.toDouble(),
        rearHeightAngle = rearHeightAngle.toDouble(),
        rearSurroundAngle = rearSurroundAngle.toDouble(),
        eqBands = eqBands,
    )
}

internal data class ProfileMeta(
    val id: String,
    val name: String,
    val group: String,
    /** 该 Profile 在配置里真实存在的 endpoint id；列表页据此判断外放/耳机 tab 是否需要隐藏。 */
    val endpoints: List<String> = listOf("speaker", "headphone"),
)

/** Profile 级参数：不分外放/耳机，按 Profile 独立存储。 */
internal class ProfileExtraState {
    var reverbSuppression by mutableStateOf(false)
    var reverbSuppressionAmount by mutableFloatStateOf(0f)
    var headphoneReverbGain by mutableFloatStateOf(0f)

    fun load(profile: ProfileConfiguration) {
        reverbSuppression = profile.reverbSuppression
        reverbSuppressionAmount = profile.reverbSuppressionAmount.toFloat()
        headphoneReverbGain = profile.headphoneReverbGain.toFloat()
    }

    fun reset() {
        reverbSuppression = false
        reverbSuppressionAmount = 0f
        headphoneReverbGain = 0f
    }
}

internal class TunerState {
    var outputMode by mutableIntStateOf(0)         // 0 外放，1 耳机
    var profileIndex by mutableIntStateOf(0)       // 当前场景
    var speakerUnified by mutableStateOf(false)    // 外放全局统一：外放所有场景共用一套
    var headphoneUnified by mutableStateOf(false)  // 耳机全局统一：耳机所有场景共用一套
    var profiles by mutableStateOf<List<ProfileMeta>>(emptyList())
        private set
    /** 配置中的 IEQ 预设定义，实时状态；每个预设保留自己的真实频段数量。 */
    var ieqPresets by mutableStateOf<List<IeqPresetConfiguration>>(emptyList())
        private set
    var ieqNumericIds by mutableStateOf(false)
        private set

    private val speakerScenes = mutableListOf<SceneTunerState>()
    private val headphoneScenes = mutableListOf<SceneTunerState>()
    // Profile 级参数：与 profiles 一一对应
    private val profileExtras = mutableListOf<ProfileExtraState>()
    // 各自输出模式下的统一场景：开启统一后所有场景共用它
    private val speakerUnifiedScene = SceneTunerState()
    private val headphoneUnifiedScene = SceneTunerState()

    val speakerTuning = TuningTunerState()
    val headphoneTuning = TuningTunerState()

    /**
     * 写入策略开关：当前输出模式写入配置时是否走全局统一。
     * 它只代表「写配置时是否用统一那套覆盖所有场景」，由用户点开关唯一控制。
     * 与「详情页能进哪个、看哪套数据」完全无关。
     */
    private val unified: Boolean
        get() = if (outputMode == 0) speakerUnified else headphoneUnified

    /**
     * 详情页编辑目标：true=正在编辑「全局统一」那套，false=正在编辑某个场景。
     * 它只决定详情页读写哪套数据，绝不改动上面的写入开关。
     * 由进入详情页的入口设置；关闭详情页时复位。
     */
    var detailUnified by mutableStateOf(false)
        private set

    /** 进入「全局统一」详情页：锁定编辑目标到统一那套，不碰写入开关。 */
    fun openUnifiedDetail() { detailUnified = true }

    /** 进入场景详情页：锁定编辑目标到该场景，不碰写入开关。 */
    fun openSceneDetail(index: Int) {
        detailUnified = false
        profileIndex = index.coerceAtLeast(0)
    }

    /** 关闭详情页：复位编辑目标，不影响写入开关。 */
    fun closeDetail() { detailUnified = false }

    /** 详情页标题用：当前编辑的是不是全局统一那套。 */
    val isUnifiedDetail: Boolean get() = detailUnified

    private val unifiedScene: SceneTunerState
        get() = if (outputMode == 0) speakerUnifiedScene else headphoneUnifiedScene

    private val currentScene: SceneTunerState
        get() {
            if (detailUnified) return unifiedScene
            val list = if (outputMode == 0) speakerScenes else headphoneScenes
            if (list.isEmpty()) return unifiedScene
            return list[profileIndex.coerceIn(0, list.lastIndex)]
        }

    private val currentTuning: TuningTunerState
        get() = if (outputMode == 0) speakerTuning else headphoneTuning

    /** 当前输出端的 audio-optimizer 原始 20 段；与 IEQ 预设完全独立。 */
    var optimizerBands: List<EqBandConfiguration>
        get() = currentTuning.eqBands
        set(value) { currentTuning.eqBands = value }

    fun updateOptimizerBand(
        index: Int,
        frequency: Double? = null,
        gainLeft: Double? = null,
        gainRight: Double? = null,
    ) {
        val bands = currentTuning.eqBands.toMutableList()
        if (index !in bands.indices) return
        val old = bands[index]
        bands[index] = old.copy(
            frequency = frequency?.takeIf { it.isFinite() && it > 0.0 } ?: old.frequency,
            gainLeft = gainLeft ?: old.gainLeft,
            gainRight = gainRight ?: old.gainRight,
        )
        currentTuning.eqBands = bands
    }

    fun resetOptimizerBands() {
        currentTuning.eqBands = currentTuning.eqBands.map { it.copy(gainLeft = 0.0, gainRight = 0.0) }
    }

    // 调节器四开关（tuning 级，随外放/耳机切换）。总开关的联动封装在 TuningTunerState.setter。
    var regulatorEnable: Boolean
        get() = currentTuning.regulatorEnable
        set(v) { currentTuning.regulatorEnable = v }
    var speakerDistEnable: Boolean
        get() = currentTuning.speakerDistEnable
        set(v) { currentTuning.speakerDistEnable = v }
    var sibilanceSuppressEnable: Boolean
        get() = currentTuning.sibilanceSuppressEnable
        set(v) { currentTuning.sibilanceSuppressEnable = v }
    var aerophoneSuppressEnable: Boolean
        get() = currentTuning.aerophoneSuppressEnable
        set(v) { currentTuning.aerophoneSuppressEnable = v }

    // 齿音抑制四声道六段量（tuning 级，随外放/耳机切换）+ 详情页当前选中的输出端（纯 UI 状态）。
    var sibilanceAmounts: SibilanceAmounts
        get() = currentTuning.sibilanceAmounts
        set(v) { currentTuning.sibilanceAmounts = v }
    var sibilanceChannel by mutableIntStateOf(0)   // 0 左 1 右 2 左环绕 3 右环绕

    // 调节器新增参数（tuning 级，随外放/耳机切换）。
    var timbrePreservation: Float
        get() = currentTuning.timbrePreservation
        set(v) { currentTuning.timbrePreservation = v }
    var distortionSlope: Float
        get() = currentTuning.distortionSlope
        set(v) { currentTuning.distortionSlope = v }
    var dynamicSpeakerOptimizationAmount: Float
        get() = currentTuning.dynamicSpeakerOptimizationAmount
        set(v) { currentTuning.dynamicSpeakerOptimizationAmount = v }

    /**
     * 调节器/扬声器页可变长声道数组访问器。
     * tag: stress_amounts（压力量）/ aerophone_amounts（管乐器抑制量）/ speaker_intervals（扬声器间隔）。
     */
    fun regulatorArray(tag: String, index: Int): Float = when (tag) {
        "stress_amounts" -> currentTuning.stressAmounts.getOrNull(index)
        "aerophone_amounts" -> currentTuning.aerophoneAmounts.getOrNull(index)
        "speaker_intervals" -> currentTuning.speakerIntervals.getOrNull(index)
        else -> null
    }?.toFloat() ?: 0f

    fun setRegulatorArray(tag: String, index: Int, value: Float) {
        fun updated(source: List<Double>): List<Double> {
            val mutable = source.toMutableList()
            while (mutable.size <= index) mutable += 0.0
            mutable[index] = value.toDouble()
            return mutable
        }
        when (tag) {
            "stress_amounts" -> currentTuning.stressAmounts = updated(currentTuning.stressAmounts)
            "aerophone_amounts" -> currentTuning.aerophoneAmounts = updated(currentTuning.aerophoneAmounts)
            "speaker_intervals" -> currentTuning.speakerIntervals = updated(currentTuning.speakerIntervals)
        }
    }

    fun appendRegulatorArray(tag: String) {
        when (tag) {
            "stress_amounts" -> currentTuning.stressAmounts = currentTuning.stressAmounts + 0.0
            "aerophone_amounts" -> currentTuning.aerophoneAmounts = currentTuning.aerophoneAmounts + 0.0
            "speaker_intervals" -> currentTuning.speakerIntervals = currentTuning.speakerIntervals + 0.0
        }
    }

    fun regulatorArraySize(tag: String): Int = when (tag) {
        "stress_amounts" -> currentTuning.stressAmounts.size
        "aerophone_amounts" -> currentTuning.aerophoneAmounts.size
        "speaker_intervals" -> currentTuning.speakerIntervals.size
        else -> 0
    }

    /** 从可变长参数组中独立移除指定值，允许数组清空。 */
    fun removeRegulatorArray(tag: String, index: Int) {
        fun removed(source: List<Double>): List<Double> = source.filterIndexed { i, _ -> i != index }
        when (tag) {
            "stress_amounts" -> currentTuning.stressAmounts = removed(currentTuning.stressAmounts)
            "aerophone_amounts" -> currentTuning.aerophoneAmounts = removed(currentTuning.aerophoneAmounts)
            "speaker_intervals" -> currentTuning.speakerIntervals = removed(currentTuning.speakerIntervals)
        }
    }

    // 多频段动态范围控制（MBDrc）开关（tuning 级，随外放/耳机切换）。
    var bassMbdrcEnable: Boolean
        get() = currentTuning.bassMbdrcEnable
        set(v) { currentTuning.bassMbdrcEnable = v }
    var midTrebleMbdrcEnable: Boolean
        get() = currentTuning.midTrebleMbdrcEnable
        set(v) { currentTuning.midTrebleMbdrcEnable = v }

    /**
     * MBDrc 可变长调谐数组访问器。
     * tag: full_band_group（全频段动态范围控制）/ bass_tuning（低音）/ mid_treble_tuning（中高频）。
     */
    fun mbdrcArray(tag: String, index: Int): Float = when (tag) {
        "full_band_group" -> currentTuning.fullMbdrcBandGroup.getOrNull(index)
        "bass_tuning" -> currentTuning.bassMbdrcTuning.getOrNull(index)
        "mid_treble_tuning" -> currentTuning.midTrebleMbdrcTuning.getOrNull(index)
        else -> null
    }?.toFloat() ?: 0f

    fun setMbdrcArray(tag: String, index: Int, value: Float) {
        fun updated(source: List<Double>): List<Double> {
            val mutable = source.toMutableList()
            while (mutable.size <= index) mutable += 0.0
            mutable[index] = value.toDouble()
            return mutable
        }
        when (tag) {
            "full_band_group" -> currentTuning.fullMbdrcBandGroup = updated(currentTuning.fullMbdrcBandGroup)
            "bass_tuning" -> currentTuning.bassMbdrcTuning = updated(currentTuning.bassMbdrcTuning)
            "mid_treble_tuning" -> currentTuning.midTrebleMbdrcTuning = updated(currentTuning.midTrebleMbdrcTuning)
        }
    }

    fun appendMbdrcArray(tag: String) {
        when (tag) {
            "full_band_group" -> currentTuning.fullMbdrcBandGroup = currentTuning.fullMbdrcBandGroup + 0.0
            "bass_tuning" -> currentTuning.bassMbdrcTuning = currentTuning.bassMbdrcTuning + 0.0
            "mid_treble_tuning" -> currentTuning.midTrebleMbdrcTuning = currentTuning.midTrebleMbdrcTuning + 0.0
        }
    }

    fun mbdrcArraySize(tag: String): Int = when (tag) {
        "full_band_group" -> currentTuning.fullMbdrcBandGroup.size
        "bass_tuning" -> currentTuning.bassMbdrcTuning.size
        "mid_treble_tuning" -> currentTuning.midTrebleMbdrcTuning.size
        else -> 0
    }

    /** 从 MBDRC 可变长参数组中独立移除指定值，允许数组清空。 */
    fun removeMbdrcArray(tag: String, index: Int) {
        fun removed(source: List<Double>): List<Double> = source.filterIndexed { i, _ -> i != index }
        when (tag) {
            "full_band_group" -> currentTuning.fullMbdrcBandGroup = removed(currentTuning.fullMbdrcBandGroup)
            "bass_tuning" -> currentTuning.bassMbdrcTuning = removed(currentTuning.bassMbdrcTuning)
            "mid_treble_tuning" -> currentTuning.midTrebleMbdrcTuning = removed(currentTuning.midTrebleMbdrcTuning)
        }
    }

    private val currentProfileExtra: ProfileExtraState
        get() = profileExtras.getOrNull(profileIndex) ?: fallbackProfileExtra

    private val fallbackProfileExtra = ProfileExtraState()

    // 场景级参数：随 Profile 切换
    var ieqEnable: Boolean get() = currentScene.ieqEnable; set(v) { currentScene.ieqEnable = v }
    var ieqAmount: Float get() = currentScene.ieqAmount; set(v) { currentScene.ieqAmount = v }
    var ieqPreset: String get() = currentScene.ieqPreset; set(v) { currentScene.ieqPreset = v }
    val currentProfileName: String get() = profiles.getOrNull(profileIndex)?.name?.let(::displayProfileName) ?: "当前场景"
    val currentOutputName: String get() = if (outputMode == 0) "外放" else "耳机"
    fun selectedIeqPreset(): IeqPresetConfiguration? = ieqPresets.firstOrNull { it.id == ieqPreset }

    fun updateIeqPreset(id: String, bands: List<IeqBandConfiguration>) {
        ieqPresets = ieqPresets.map { preset ->
            if (preset.id == id) preset.copy(bands = bands) else preset
        }
    }

    fun createIeqPreset(name: String, bands: List<IeqBandConfiguration>): String {
        val cleanName = name.trim().ifBlank { "自定义预设" }.take(40)
        // 预设 id 直接用名字（ieq_ 前缀），与杜比原厂 ieq_balanced 等命名风格一致；
        // 不再写 name 属性，UI 显示名由 id 去掉 ieq_ 前缀得到。
        // 清洗 XML 属性非法字符及空格，避免破坏文件或杜比无法识别。
        val safeName = cleanName.replace(Regex("""[<>&"'\r\n\t ]"""), "_").trim('_').ifBlank { "自定义预设" }
        var candidate = "ieq_$safeName"
        var index = 2
        while (ieqPresets.any { it.id == candidate }) {
            candidate = "ieq_${safeName}_$index"
            index++
        }
        ieqPresets = ieqPresets + IeqPresetConfiguration(id = candidate, name = cleanName, bands = bands)
        ieqPreset = candidate
        return candidate
    }
    var dialogueEnhancement: Boolean get() = currentScene.dialogueEnhancement; set(v) { currentScene.dialogueEnhancement = v }
    var vocalEnhancement: Float get() = currentScene.vocalEnhancement; set(v) { currentScene.vocalEnhancement = v }
    var dialogueDucking: Float get() = currentScene.dialogueDucking; set(v) { currentScene.dialogueDucking = v }
    var bassEnhancement: Boolean get() = currentScene.bassEnhancement; set(v) { currentScene.bassEnhancement = v }
    var virtualBass: Boolean get() = currentScene.virtualBass; set(v) { currentScene.virtualBass = v }
    var surroundEnhancement: Boolean get() = currentScene.surroundEnhancement; set(v) { currentScene.surroundEnhancement = v }
    var surroundStrength: Float get() = currentScene.surroundStrength; set(v) { currentScene.surroundStrength = v }
    var virtualSurround: Boolean get() = currentScene.virtualSurround; set(v) { currentScene.virtualSurround = v }
    var maxLoudness: Float get() = currentScene.maxLoudness; set(v) { currentScene.maxLoudness = v }
    var volumeLevelerEnabled: Boolean get() = currentScene.volumeLevelerEnabled; set(v) { currentScene.volumeLevelerEnabled = v }
    var volumeLevelerAmount: Float get() = currentScene.volumeLevelerAmount; set(v) { currentScene.volumeLevelerAmount = v }
    var volumeLevelerInTarget: Float get() = currentScene.volumeLevelerInTarget; set(v) { currentScene.volumeLevelerInTarget = v }
    var volumeLevelerOutTarget: Float get() = currentScene.volumeLevelerOutTarget; set(v) { currentScene.volumeLevelerOutTarget = v }
    var hearingProtectionEnable: Boolean get() = currentScene.hearingProtectionEnable; set(v) { currentScene.hearingProtectionEnable = v }
    var hearingProtectionRmsAveraging: Float get() = currentScene.hearingProtectionRmsAveraging; set(v) { currentScene.hearingProtectionRmsAveraging = v }
    var hearingProtectionRmsAttenuation: Float get() = currentScene.hearingProtectionRmsAttenuation; set(v) { currentScene.hearingProtectionRmsAttenuation = v }
    var hearingProtectionAttack: Float get() = currentScene.hearingProtectionAttack; set(v) { currentScene.hearingProtectionAttack = v }
    var hearingProtectionRelease: Float get() = currentScene.hearingProtectionRelease; set(v) { currentScene.hearingProtectionRelease = v }
    var headphoneVirtualizer: Boolean get() = currentScene.headphoneVirtualizer; set(v) { currentScene.headphoneVirtualizer = v }
    var headtrackingEnabled: Boolean get() = currentScene.headtrackingEnabled; set(v) { currentScene.headtrackingEnabled = v }
    var sourceDistance: Float get() = currentScene.sourceDistance; set(v) { currentScene.sourceDistance = v }
    var lrAngle: Float get() = currentScene.lrAngle; set(v) { currentScene.lrAngle = v }
    var virtualizerStartBand: Float get() = currentScene.virtualizerStartBand; set(v) { currentScene.virtualizerStartBand = v }
    var virtualizerStartBin: Float get() = currentScene.virtualizerStartBin; set(v) { currentScene.virtualizerStartBin = v }

    // Tuning 级参数：不随 Profile 切换
    var bassExtractionEnable: Boolean get() = currentTuning.bassExtractionEnable; set(v) { currentTuning.bassExtractionEnable = v }
    var bassBoost: Float get() = currentTuning.bassBoost; set(v) { currentTuning.bassBoost = v }
    var bassWidth: Float get() = currentTuning.bassWidth; set(v) { currentTuning.bassWidth = v }
    var bassEnhancerCutoff: Float get() = currentTuning.bassEnhancerCutoff; set(v) { currentTuning.bassEnhancerCutoff = v }
    var bassExtractionCutoff: Float get() = currentTuning.bassExtractionCutoff; set(v) { currentTuning.bassExtractionCutoff = v }
    var virtualBassGain: Float get() = currentTuning.virtualBassGain; set(v) { currentTuning.virtualBassGain = v }
    var slopeGain: Float get() = currentTuning.slopeGain; set(v) { currentTuning.slopeGain = v }
    var harmonic2: Float get() = currentTuning.harmonic2; set(v) { currentTuning.harmonic2 = v }
    var harmonic3: Float get() = currentTuning.harmonic3; set(v) { currentTuning.harmonic3 = v }
    var harmonic4: Float get() = currentTuning.harmonic4; set(v) { currentTuning.harmonic4 = v }
    var harmgains: List<Double> get() = currentTuning.harmgains; set(v) { currentTuning.harmgains = v }
    var compressorTuning: List<Double> get() = currentTuning.compressorTuning; set(v) { currentTuning.compressorTuning = v }
    var hybgains: List<Double> get() = currentTuning.hybgains; set(v) { currentTuning.hybgains = v }
    var mixFrequencies: List<Double> get() = currentTuning.mixFrequencies; set(v) { currentTuning.mixFrequencies = v }
    var blendLinearSeparated: List<Double> get() = currentTuning.blendLinearSeparated; set(v) { currentTuning.blendLinearSeparated = v }
    var rolloffGain: Float get() = currentTuning.rolloffGain; set(v) { currentTuning.rolloffGain = v }
    var blendLinearGain: Float get() = currentTuning.blendLinearGain; set(v) { currentTuning.blendLinearGain = v }
    var srcBandLow: Float get() = currentTuning.srcBandLow; set(v) { currentTuning.srcBandLow = v }
    var srcBandHigh: Float get() = currentTuning.srcBandHigh; set(v) { currentTuning.srcBandHigh = v }
    var mixBandLow: Float get() = currentTuning.mixBandLow; set(v) { currentTuning.mixBandLow = v }
    var mixBandHigh: Float get() = currentTuning.mixBandHigh; set(v) { currentTuning.mixBandHigh = v }
    var virtualBassMode: Int get() = currentTuning.virtualBassMode; set(v) { currentTuning.virtualBassMode = v }
    // 虚拟器模式（tuning 级，随外放/耳机切换）。
    var speakerVirtualizerMode: Int
        get() = currentTuning.speakerVirtualizerMode
        set(v) { currentTuning.speakerVirtualizerMode = v }

    /** 低音可变长数组第 [index] 段；tag: harmgains/compressor_tuning/hybgains/mix_frequencies/blend_linear_separated。 */
    fun bassArray(tag: String, index: Int): Float = when (tag) {
        "harmgains" -> currentTuning.harmgains.getOrNull(index)
        "compressor_tuning" -> currentTuning.compressorTuning.getOrNull(index)
        "hybgains" -> currentTuning.hybgains.getOrNull(index)
        "mix_frequencies" -> currentTuning.mixFrequencies.getOrNull(index)
        "blend_linear_separated" -> currentTuning.blendLinearSeparated.getOrNull(index)
        else -> null
    }?.toFloat() ?: 0f

    fun setBassArray(tag: String, index: Int, value: Float) {
        fun updated(source: List<Double>): List<Double> {
            val mutable = source.toMutableList()
            while (mutable.size <= index) mutable += 0.0
            mutable[index] = value.toDouble()
            return mutable
        }
        when (tag) {
            "harmgains" -> currentTuning.harmgains = updated(currentTuning.harmgains)
            "compressor_tuning" -> currentTuning.compressorTuning = updated(currentTuning.compressorTuning)
            "hybgains" -> currentTuning.hybgains = updated(currentTuning.hybgains)
            "mix_frequencies" -> currentTuning.mixFrequencies = updated(currentTuning.mixFrequencies)
            "blend_linear_separated" -> currentTuning.blendLinearSeparated = updated(currentTuning.blendLinearSeparated)
        }
    }

    fun appendBassArray(tag: String) {
        when (tag) {
            "harmgains" -> currentTuning.harmgains = currentTuning.harmgains + 0.0
            "compressor_tuning" -> currentTuning.compressorTuning = currentTuning.compressorTuning + 0.0
            "hybgains" -> currentTuning.hybgains = currentTuning.hybgains + 0.0
            "mix_frequencies" -> currentTuning.mixFrequencies = currentTuning.mixFrequencies + 0.0
            "blend_linear_separated" -> currentTuning.blendLinearSeparated = currentTuning.blendLinearSeparated + 0.0
        }
    }

    fun bassArraySize(tag: String): Int = when (tag) {
        "harmgains" -> currentTuning.harmgains.size
        "compressor_tuning" -> currentTuning.compressorTuning.size
        "hybgains" -> currentTuning.hybgains.size
        "mix_frequencies" -> currentTuning.mixFrequencies.size
        "blend_linear_separated" -> currentTuning.blendLinearSeparated.size
        else -> 0
    }

    /** 从低音可变长参数组中独立移除指定值，允许数组清空。 */
    fun removeBassArray(tag: String, index: Int) {
        fun removed(source: List<Double>): List<Double> = source.filterIndexed { i, _ -> i != index }
        when (tag) {
            "harmgains" -> currentTuning.harmgains = removed(currentTuning.harmgains)
            "compressor_tuning" -> currentTuning.compressorTuning = removed(currentTuning.compressorTuning)
            "hybgains" -> currentTuning.hybgains = removed(currentTuning.hybgains)
            "mix_frequencies" -> currentTuning.mixFrequencies = removed(currentTuning.mixFrequencies)
            "blend_linear_separated" -> currentTuning.blendLinearSeparated = removed(currentTuning.blendLinearSeparated)
        }
    }
    var frontAngle: Float get() = currentTuning.frontAngle; set(v) { currentTuning.frontAngle = v }
    var heightAngle: Float get() = currentTuning.heightAngle; set(v) { currentTuning.heightAngle = v }
    var surroundAngle: Float get() = currentTuning.surroundAngle; set(v) { currentTuning.surroundAngle = v }
    var speakerBaseAngle: Float get() = currentTuning.speakerBaseAngle; set(v) { currentTuning.speakerBaseAngle = v }
    var rearHeightAngle: Float get() = currentTuning.rearHeightAngle; set(v) { currentTuning.rearHeightAngle = v }
    var rearSurroundAngle: Float get() = currentTuning.rearSurroundAngle; set(v) { currentTuning.rearSurroundAngle = v }

    // Profile 级参数（不分外放/耳机，按当前 Profile 取）
    var reverbSuppression: Boolean get() = currentProfileExtra.reverbSuppression; set(v) { currentProfileExtra.reverbSuppression = v }
    var reverbSuppressionAmount: Float get() = currentProfileExtra.reverbSuppressionAmount; set(v) { currentProfileExtra.reverbSuppressionAmount = v }
    var headphoneReverbGain: Float get() = currentProfileExtra.headphoneReverbGain; set(v) { currentProfileExtra.headphoneReverbGain = v }

    var resetSignal by mutableIntStateOf(0)

    /** 配置里是否真实存在某类 endpoint（决定外放/耳机 tab 是否显示）。 */
    fun hasEndpoint(endpointId: String): Boolean =
        profiles.any { endpointId in it.endpoints }

    /** 某个 Profile 是否含指定 endpoint（列表页据此过滤该 tab 下显示的卡片）。 */
    fun profileHasEndpoint(index: Int, endpointId: String): Boolean =
        profiles.getOrNull(index)?.endpoints?.contains(endpointId) == true

    /** 选择场景：只切当前场景下标，绝不改动写入开关（开关只由用户点开/关）。 */
    fun selectProfile(index: Int) {
        profileIndex = index
    }

    /**
     * 仅定位到某场景、不改动全局统一开关。
     * 全局统一开启时，详情页读写会自动落到 unifiedScene，写回时覆盖所有场景。
     */
    fun locateProfile(index: Int) {
        profileIndex = index
    }

    /**
     * 切换当前输出模式的全局统一：纯粹切换开关，不拷贝、不覆盖。
     * 每个场景始终独立持有自己的参数；统一视图也是独立一套，开/关都不搬动任何场景数据。
     * 只有写入配置时才按开关决定：开启则只写统一视图那套，关闭则各场景写各自的。
     */
    fun toggleGlobalUnified() {
        val enabled = unified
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
            val extra = profileExtras.getOrNull(index) ?: ProfileExtraState()
            ProfileConfiguration(
                id = meta.id, name = meta.name, group = meta.group,
                speaker = speaker, headphone = headphone,
                reverbSuppression = extra.reverbSuppression,
                reverbSuppressionAmount = extra.reverbSuppressionAmount.toDouble(),
                headphoneReverbGain = extra.headphoneReverbGain.toDouble(),
                endpoints = meta.endpoints,
            )
        }
    }

    /** 全局统一视图参数（供草稿/分享持久化；不写进 profile）。 */
    fun speakerUnifiedParameters(): SceneParameters = speakerUnifiedScene.toParameters()
    fun headphoneUnifiedParameters(): SceneParameters = headphoneUnifiedScene.toParameters()

    fun speakerTuningParameters() = speakerTuning.toParameters(speakerTuning.eqBands)

    fun headphoneTuningParameters(): TuningParameters =
        headphoneTuning.toParameters(headphoneTuning.eqBands)

    fun apply(configuration: TuningConfiguration) {
        ieqPresets = configuration.ieqPresets
        ieqNumericIds = configuration.ieqNumericIds
        profiles = configuration.profiles.map { ProfileMeta(it.id, it.name, it.group, it.endpoints) }
        speakerScenes.clear()
        headphoneScenes.clear()
        profileExtras.clear()
        configuration.profiles.forEach { profile ->
            speakerScenes += SceneTunerState().also { it.load(profile.speaker) }
            headphoneScenes += SceneTunerState().also { it.load(profile.headphone) }
            profileExtras += ProfileExtraState().also { it.load(profile) }
        }
        speakerUnified = configuration.speakerUnified
        headphoneUnified = configuration.headphoneUnified
        // 全局统一视图：只恢复配置里自带的独立统一参数，绝不继承任何场景。
        // 配置未提供时（首次/恢复原厂/导入）统一视图重置到规范零值（SceneParameters()），
        // 不在加载时从「动态」或第一个场景拷贝当基准——那会让上次退出的场景变成统一配置，
        // 也不能残留上一次 apply 的旧值。
        configuration.speakerUnifiedScene?.let { speakerUnifiedScene.load(it) } ?: speakerUnifiedScene.reset()
        configuration.headphoneUnifiedScene?.let { headphoneUnifiedScene.load(it) } ?: headphoneUnifiedScene.reset()
        speakerTuning.load(configuration.speakerTuning)
        headphoneTuning.load(configuration.headphoneTuning)
        if (profileIndex !in profiles.indices) profileIndex = 0
        // 当前场景若落在前端隐藏名单，纠正到「动态」或第一个可见场景，避免详情页定位到看不见的项。
        if (profiles.getOrNull(profileIndex)?.let { isHiddenProfile(it.name) } == true) {
            val visible = profiles.indexOfFirst { !isHiddenProfile(it.name) }
            profileIndex = if (visible >= 0) visible else 0
        }
        resetSignal++
    }

    fun reset() {
        currentScene.reset()
        currentProfileExtra.reset()
        resetSignal++
    }
}

/** 参数组一级页：按 DAX profile 的 group 分组展示，点卡片进入该组的详情页。 */
/** 一级页：移植 HyperIsland「应用适配」界面——外放/耳机分段 + profile 卡片列表。 */
@Composable
internal fun TunerPage(
    state: TunerState,
    onOpenProfile: (Int) -> Unit,
) {
    // 动态检测配置真实存在的输出设备：缺哪类就隐藏哪个 tab。
    val hasSpeaker = state.hasEndpoint("speaker")
    val hasHeadphone = state.hasEndpoint("headphone")
    val tabs = buildList {
        if (hasSpeaker) add("外放")
        if (hasHeadphone) add("耳机")
    }
    // tab 索引到 outputMode 的映射：动态 tab 下当前 mode 的可见位置。
    val modeToTab = buildList {
        if (hasSpeaker) add(0)
        if (hasHeadphone) add(1)
    }
    val selectedTab = modeToTab.indexOf(state.outputMode).coerceAtLeast(0)
    // 当前 tab 对应的 endpoint id，用于过滤该 tab 下应显示的 profile。
    val currentEndpoint = if (state.outputMode == 0) "speaker" else "headphone"
    // 当前输出模式的全局统一开关（只影响写入策略，不随详情页编辑目标变化）。
    val unified = if (state.outputMode == 0) state.speakerUnified else state.headphoneUnified

    PageScaffold(
        title = "音效",
        largeTitle = "音效",
        bottomContent = {
            PageTabRow(
                tabs = tabs,
                selectedIndex = selectedTab,
                onSelect = { tab -> state.outputMode = modeToTab[tab] },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        },
    ) {
        // 第一张：全局统一卡片（开关 + 箭头），仅当前输出模式可用时显示。
        if (tabs.isNotEmpty()) {
            item {
                ProfileListCard(
                    iconRes = R.drawable.ic_scene_unified,
                    title = "全局统一",
                    summary = null,
                    showSwitch = true,
                    checked = unified,
                    onCheckedChange = { state.toggleGlobalUnified() },
                    // 只锁定编辑目标到统一那套并进入详情页；绝不自动打开写入开关。
                    onClick = {
                        state.openUnifiedDetail()
                        onOpenProfile(state.profileIndex.coerceAtLeast(0))
                    },
                )
            }
        }

        // 动态检测配置里真实存在的 profile；再按当前 tab 过滤出含该 endpoint 的项。
        // 隐藏名单里的场景（Mobility/Off/Bcap）前端不展示，后端写回时跟随动态。
        state.profiles.forEachIndexed { index, meta ->
            if (isHiddenProfile(meta.name)) return@forEachIndexed
            if (currentEndpoint !in meta.endpoints) return@forEachIndexed
            item {
                ProfileListCard(
                    iconRes = profileIconRes(meta.name),
                    title = displayProfileName(meta.name),
                    summary = null,
                    showSwitch = false,
                    checked = false,
                    onCheckedChange = {},
                    // 只锁定编辑目标到该场景并进入详情页；绝不改动写入开关，
                    // 即便用户开着全局统一去看别的场景，开关也保持原样。
                    onClick = {
                        state.openSceneDetail(index)
                        onOpenProfile(index)
                    },
                )
            }
        }
        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

/**
 * 应用列表风格的卡片：100% 按 HyperIsland「应用适配」页的 AppCard + BasicComponent 结构移植。
 * 左侧 42dp 场景图标（带淡入）、标题，右侧开关（可选）+ ChevronForward 箭头。
 */
@Composable
private fun ProfileListCard(
    iconRes: Int,
    title: String,
    summary: String?,
    showSwitch: Boolean,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    AppCard(modifier = Modifier.fillMaxWidth()) {
        BasicComponent(
            startAction = {
                Box(
                    modifier = Modifier.padding(end = 14.dp).size(42.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val iconAlpha by animateFloatAsState(
                        targetValue = 1f,
                        animationSpec = tween(260),
                        label = "sceneIconAlpha",
                    )
                    Image(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = iconAlpha },
                        colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onBackground),
                    )
                }
            },
            endActions = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showSwitch) {
                        Switch(checked = checked, onCheckedChange = onCheckedChange)
                    }
                    Icon(
                        imageVector = MiuixIcons.ChevronForward,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.padding(start = 8.dp).size(18.dp),
                    )
                }
            },
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            onClick = onClick,
        ) {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground,
            )
            if (summary != null) {
                Text(
                    text = summary,
                    fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

/**
 * 参数组二级页：严格按 DAX 字段规格呈现。
 *
 * 主卡片 0：volmax-boost（纯滑条，无开关）
 * 主卡片 1：ieq-enable 开关 → 小卡片：当前 IEQ preset 选择 + ieq-amount
 * 主卡片 2：dialog-enhancer-enable 开关 → 小卡片：amount + ducking
 * 主卡片 3：surround-decoder-enable 开关 → 小卡片：surround-boost
 * 主卡片 4：volume-leveler-enable 开关 → 小卡片：amount + in-target + out-target
 * 主卡片 5：hearing-protection-enable 开关 → 小卡片：4 个子参数
 * 主卡片 6：virtualizer-enable 开关 → 小卡片：start-band + source-distance
 * 主卡片 7：bass-enhancer-enable + virtual-bass-process-enable 两个开关
 */
@Composable
internal fun ProfileDetailPage(
    state: TunerState,
    profileIndex: Int,
    onBack: () -> Unit,
) {
    // 仅定位场景，不关闭全局统一：统一开启时读写自动落到统一那套，写回覆盖所有场景。
    LaunchedEffect(profileIndex) { state.locateProfile(profileIndex) }
    val session = LocalTunerSession.current
    val caps = session?.capabilities ?: DolbyCapabilities()
    val capabilitySnapshot = session?.capabilitySnapshot
    val impactBus = rememberImpactBus()
    // 全局统一详情页：标题固定显示「全局统一」，绝不显示 profileIndex 对应的场景名。
    val profileName = if (state.isUnifiedDetail) "全局统一"
        else state.profiles.getOrNull(profileIndex)?.name
            ?.let { displayProfileName(it) } ?: "参数组"
    // 输入法「无限制」用足够大的上限表示，纯文本框输入，不生成滑条档位，无性能开销。
    val unlimitedInput = 0f..100_000f
    val signedUnlimitedInput = -100_000f..100_000f

    DetailPage(
        title = profileName,
        onBack = onBack,
        bottomContentPadding = 28.dp,
    ) {
        // 主卡片 0：volmax-boost —— 滑条 0-100，输入法 0~无限制，有重置，无开关。
        if (caps.volumeBoost) item {
            TunerParameterCard("音量增强") {
                TunerSlider(
                    title = "音量增强",
                    value = state.maxLoudness,
                    defaultValue = 0f,
                    range = 0f..100f,
                    inputRangeOverride = unlimitedInput,
                    onValueChange = { state.maxLoudness = it },
                )
            }
        }

        // 主卡片 1：IEQ —— ieq-enable 开关；小卡片：从配置中的完整预设列表选择 + ieq-amount。
        if (caps.ieq) item {
            TunerGroup(
                title = "IEQ 智能均衡",
                summary = null,
                checked = state.ieqEnable,
                onCheckedChange = { state.ieqEnable = it },
                impactBus = impactBus,
            ) {
                IeqPresetRow(
                    presets = state.ieqPresets,
                    current = state.ieqPreset,
                    onSelect = { state.ieqPreset = it },
                )
                TunerSlider(
                    title = "IEQ 深度",
                    value = state.ieqAmount,
                    defaultValue = 0f,
                    range = 0f..10f,
                    showInput = false,
                    onValueChange = { state.ieqAmount = it },
                )
            }
        }

        // 主卡片 2：对白增强 —— dialog-enhancer-enable 开关；小卡片：amount + ducking。
        if (caps.dialogue) item {
            TunerGroup(
                title = "对白增强",
                summary = null,
                checked = state.dialogueEnhancement,
                onCheckedChange = { state.dialogueEnhancement = it },
                impactBus = impactBus,
            ) {
                TunerSlider(
                    title = "人声增强",
                    value = state.vocalEnhancement,
                    defaultValue = DEFAULT_VOCAL_ENHANCEMENT,
                    range = 0f..16f,
                    showInput = false,
                    onValueChange = { state.vocalEnhancement = it },
                )
                TunerSlider(
                    title = "压背景",
                    value = state.dialogueDucking,
                    defaultValue = 0f,
                    range = 0f..16f,
                    showInput = false,
                    onValueChange = { state.dialogueDucking = it },
                )
            }
        }

        // 主卡片 3：环绕 —— surround-decoder-enable 开关；小卡片：surround-boost。
        if (caps.surround) item {
            TunerGroup(
                title = "环绕增强",
                summary = null,
                checked = state.surroundEnhancement,
                onCheckedChange = { state.surroundEnhancement = it },
                impactBus = impactBus,
            ) {
                TunerSlider(
                    title = "环绕强度",
                    value = state.surroundStrength,
                    defaultValue = 0f,
                    range = 0f..100f,
                    inputRangeOverride = unlimitedInput,
                    onValueChange = { state.surroundStrength = it },
                )
            }
        }

        // 主卡片 4：音量均衡器 —— volume-leveler-enable 开关；小卡片：amount + in/out-target。
        if (caps.volumeLeveler) item {
            TunerGroup(
                title = "音量均衡器",
                summary = null,
                checked = state.volumeLevelerEnabled,
                onCheckedChange = { state.volumeLevelerEnabled = it },
                impactBus = impactBus,
            ) {
                TunerSlider(
                    title = "均衡强度",
                    value = state.volumeLevelerAmount,
                    defaultValue = 0f,
                    range = 0f..10f,
                    showInput = false,
                    onValueChange = { state.volumeLevelerAmount = it },
                )
                TunerSlider(
                    title = "输入电平",
                    value = state.volumeLevelerInTarget,
                    defaultValue = -256f,
                    range = -50f..50f,
                    inputRangeOverride = signedUnlimitedInput,
                    onValueChange = { state.volumeLevelerInTarget = it },
                )
                TunerSlider(
                    title = "输出电平",
                    value = state.volumeLevelerOutTarget,
                    defaultValue = -256f,
                    range = -50f..50f,
                    inputRangeOverride = signedUnlimitedInput,
                    onValueChange = { state.volumeLevelerOutTarget = it },
                )
            }
        }

        // 主卡片 5：听力保护 —— hearing-protection-enable 开关；小卡片：4 个子参数。
        if (caps.hearingProtection) item {
            TunerGroup(
                title = "听力保护",
                summary = null,
                checked = state.hearingProtectionEnable,
                onCheckedChange = { state.hearingProtectionEnable = it },
                impactBus = impactBus,
            ) {
                TunerSlider(
                    title = "平均时间窗",
                    value = state.hearingProtectionRmsAveraging,
                    defaultValue = 6f,
                    range = 0f..60f,
                    inputRangeOverride = 0f..520f,
                    onValueChange = { state.hearingProtectionRmsAveraging = it },
                )
                TunerSlider(
                    title = "衰减目标",
                    value = state.hearingProtectionRmsAttenuation,
                    defaultValue = 0f,
                    range = 0f..100f,
                    inputRangeOverride = unlimitedInput,
                    onValueChange = { state.hearingProtectionRmsAttenuation = it },
                )
                TunerSlider(
                    title = "起控时间",
                    value = state.hearingProtectionAttack,
                    defaultValue = 0f,
                    range = 0f..100f,
                    inputRangeOverride = unlimitedInput,
                    onValueChange = { state.hearingProtectionAttack = it },
                )
                TunerSlider(
                    title = "释放时间",
                    value = state.hearingProtectionRelease,
                    defaultValue = 0f,
                    range = 0f..100f,
                    inputRangeOverride = unlimitedInput,
                    onValueChange = { state.hearingProtectionRelease = it },
                )
            }
        }

        // 主卡片 6：虚拟器 —— virtualizer-enable 开关；小卡片：start-band（10 频段）+ source-distance。
        if (caps.virtualizerStartBand || caps.sourceDistance || caps.virtualizerAngles) item {
            TunerGroup(
                title = "虚拟环绕",
                summary = null,
                checked = state.virtualSurround,
                onCheckedChange = { state.virtualSurround = it },
                impactBus = impactBus,
            ) {
                if (caps.virtualizerStartBand) TunerFrequencyRow(
                    title = "起始频段",
                    options = VIRTUALIZER_BAND_10,
                    value = state.virtualizerStartBand,
                    allowInput = true,
                    inputRange = unlimitedInput,
                    onValueChange = { state.virtualizerStartBand = it },
                )
                if (caps.sourceDistance) TunerSlider(
                    title = "声源距离",
                    value = state.sourceDistance,
                    defaultValue = 4f,
                    range = 0f..40f,
                    showInput = false,
                    onValueChange = { state.sourceDistance = it },
                )
            }
        }

        // 主卡片 7：仅展示设备原厂 XML 中真实存在的低音开关。
        val bassEnhancerSwitch = capabilitySnapshot?.hasParameter("bass-enhancer-enable") ?: false
        val virtualBassSwitch = capabilitySnapshot?.hasParameter("virtual-bass-process-enable") ?: false
        if (bassEnhancerSwitch || virtualBassSwitch) item {
            PageCard(label = null) {
                if (bassEnhancerSwitch) PreferenceSwitch(
                    title = "低音增强", summary = null, icon = null,
                    checked = state.bassEnhancement,
                    onCheckedChange = { state.bassEnhancement = it },
                )
                if (virtualBassSwitch) PreferenceSwitch(
                    title = "虚拟低音", summary = null, icon = null,
                    checked = state.virtualBass,
                    onCheckedChange = { state.virtualBass = it },
                )
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

/** IEQ 预设选择：显示配置中真实存在的名称，兼容旧字符串 ID 与新版数字 ID。 */
@Composable
private fun IeqPresetRow(
    presets: List<IeqPresetConfiguration>,
    current: String,
    onSelect: (String) -> Unit,
) {
    val expanded = remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = rememberGlassPopupAnchor()
    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() },
        title = "均衡器预设",
        endActions = {
            Row(
                modifier = Modifier.glassPopupAnchorValue(anchor),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = presets.firstOrNull { it.id == current }?.let(::ieqPresetLabel) ?: "未选择",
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
        presets.forEach { preset ->
            GlassPopupItem(
                text = ieqPresetLabel(preset),
                selected = preset.id == current,
                onClick = {
                    expanded.value = false
                    onSelect(preset.id)
                },
            )
        }
    }
}

/** ieq_balanced → 均衡；ieq_detailed → 细节；ieq_warm → 温暖；未见过的去掉前缀原样显示。 */
private fun ieqPresetLabel(preset: IeqPresetConfiguration): String {
    if (preset.name.isNotBlank()) return preset.name
    val suffix = preset.id.removePrefix("ieq_").lowercase()
    return PROFILE_NAME_ZH[suffix] ?: suffix.replace('_', ' ').trim().ifEmpty { preset.id }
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

/** 场景 chip：使用项目已移植的 Miuix Button，不自绘组件。点击带按压回弹反馈。 */
@Composable
private fun ProfileChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = if (selected) {
        ButtonDefaults.buttonColorsPrimary()
    } else {
        ButtonDefaults.buttonColors()
    }
    // 点击回弹：先快速缩小到 0.9，再用低阻尼弹簧弹回并轻微过冲。
    val press = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    fun playPress() {
        scope.launch {
            press.snapTo(0.9f)
            press.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.42f, stiffness = 420f),
            )
        }
    }
    AppActionButton(
        onClick = {
            playPress()
            onClick()
        },
        colors = colors,
        minWidth = null,
        minHeight = null,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        modifier = Modifier.graphicsLayer {
            val s = press.value
            scaleX = s
            scaleY = s
        },
    ) {
        Text(text = text, fontSize = 14.sp)
    }
}

/** 场景名归一化：忽略大小写、下划线与空格，让 Mobility_default / MOBILITY DEFAULT / mobility_default 归为一类。 */
private fun profileKey(name: String): String =
    name.lowercase().replace("_", "").replace(" ", "").trim()

/**
 * 把原厂英文场景名整体映射为中文。
 * 用「整名归一化」匹配，不再逐段翻译——逐段翻译会把 SpatilizerDynamic、
 * Mobility_on_the_go 这类名字翻成中英混杂、看不懂的结果。
 * 未在表内的名字：去掉下划线后原样显示，不硬翻。
 */
private val PROFILE_NAME_ZH = mapOf(
    "dynamic" to "动态",
    "dynamicfold" to "折叠动态",
    "movie" to "电影",
    "moviefold" to "折叠电影",
    "music" to "音乐",
    "cinema" to "影院",
    "voice" to "人声",
    "game" to "游戏",
    "game1" to "游戏 1",
    "game2" to "游戏 2",
    "gameenhance" to "游戏增强",
    "custom" to "自定义",
    "custom1" to "自定义 1",
    "custom2" to "自定义 2",
    "default" to "默认",
    "spatializer" to "空间音频",
    "spatialaudio" to "空间音频",
    "spacialaudio" to "空间音频",
    "spatilizerdynamic" to "空间音频 · 动态",
    "spatilizermovie" to "空间音频 · 电影",
    "spatilizermusic" to "空间音频 · 音乐",
    "spatilizercustom" to "空间音频 · 自定义",
    "longvideo" to "长视频",
    "shortvideo" to "短视频",
    "navigation" to "导航",
    "bass" to "低音",
    "bassenhancer" to "低音增强",
    "dialogenhancer" to "对白增强",
    "sceneenhancer" to "场景增强",
    "loudness" to "响度",
    "loudnorm" to "响度均衡",
    "balanced" to "均衡",
    "detailed" to "细节",
    "warm" to "温暖",
)

internal fun displayProfileName(name: String): String {
    val key = profileKey(name)
    if (key.isEmpty()) return "默认场景"
    PROFILE_NAME_ZH[key]?.let { return it }
    // 未收录：去掉下划线原样显示，不逐段硬翻。
    return name.replace('_', ' ').trim()
}

/** 场景对应的 Lucide 开源图标（白色描边，运行时按主题 tint）。按显示名归类。 */
private fun profileIconRes(name: String): Int {
    val zh = displayProfileName(name)
    return when {
        zh.contains("动态") -> R.drawable.ic_scene_dynamic
        zh.contains("电影") || zh.contains("影院") -> R.drawable.ic_scene_movie
        zh.contains("音乐") -> R.drawable.ic_scene_music
        zh.contains("人声") -> R.drawable.ic_scene_voice
        zh.contains("游戏") -> R.drawable.ic_scene_game
        zh.contains("空间音频") -> R.drawable.ic_scene_spatial
        zh.contains("自定义") -> R.drawable.ic_scene_custom
        zh.contains("长视频") -> R.drawable.ic_scene_video
        zh.contains("短视频") -> R.drawable.ic_scene_shortvideo
        zh.contains("导航") -> R.drawable.ic_scene_navigation
        zh.contains("低音") || zh.contains("响度") -> R.drawable.ic_scene_bass
        zh.contains("对白") -> R.drawable.ic_scene_dialog
        zh.contains("场景增强") -> R.drawable.ic_scene_scene
        zh.contains("默认") -> R.drawable.ic_scene_default
        else -> R.drawable.ic_scene_dynamic
    }
}

/** 参数组分组标题：default / mobility / spatializer / capture 映射为中文。 */
private fun groupLabel(group: String): String = when (group.lowercase()) {
    "default" -> "默认"
    "mobility" -> "移动场景"
    "spatializer" -> "空间音频"
    "capture" -> "采集"
    else -> group.replace('_', ' ').trim().ifEmpty { "其他" }
}

/**
 * 一个开关 + 一张子卡片：开关打开时子卡片从开关卡片正下方整张长出来，
 * 关闭时缩回开关卡片内部，逻辑与「对白增强 / 人声增强」一致。
 */
@Composable
internal fun TunerGroup(
    title: String,
    summary: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String? = title,
    impactBus: ImpactBus,
    separateCards: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    ImpactCard(bus = impactBus, cardKey = title) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PageCard(label = null) {
                PreferenceSwitch(
                    title = title,
                    summary = null,
                    icon = null,
                    checked = checked,
                    onCheckedChange = { newValue ->
                        onCheckedChange(newValue)
                        impactBus.emit(title, newValue)
                    },
                )
            }
            VocalReveal(visible = checked) { progress ->
                if (separateCards) {
                    Column(modifier = Modifier.fillMaxWidth()) { content() }
                } else {
                    PageCard(
                        label = label,
                        cornerRadius = 18.dp + 8.dp * (1f - progress),
                        content = content,
                    )
                }
            }
        }
    }
}

/** 每次调用都创建一张真正独立的参数卡片，而不是在同一张卡片里画分隔线。 */
@Composable
internal fun TunerParameterCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        PageCard(label = title, content = content)
        Spacer(modifier = Modifier.height(12.dp))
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
internal fun TunerSlider(
    title: String,
    value: Float,
    defaultValue: Float,
    range: ClosedFloatingPointRange<Float>,
    showInput: Boolean = true,
    help: ParamHelpInfo? = null,
    inputRangeOverride: ClosedFloatingPointRange<Float>? = null,
    onValueChange: (Float) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    val sliderValue = value.coerceIn(range)
    val inputRange = inputRangeOverride ?: (if (range.start < 0f) -999f..999f else 0f..999f)

    BouncySliderPreference(
        title = title,
        value = sliderValue,
        valueText = null,
        valueRange = range,
        steps = (range.endInclusive - range.start).roundToInt() - 1,
        endActions = {
            if (help != null) ParamHelpButton(help)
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
internal fun TunerChoiceRow(
    title: String,
    value: Int,
    options: List<Int>,
    help: ParamHelpInfo? = null,
    labels: List<String>? = null,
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
                if (help != null) ParamHelpButton(help)
                Text(
                    text = labels?.getOrNull(value) ?: value.toString(),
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
                text = labels?.getOrNull(option) ?: option.toString(),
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
internal fun TunerFrequencyRow(
    title: String,
    options: List<Int>,
    value: Float,
    allowInput: Boolean,
    help: ParamHelpInfo? = null,
    inputRange: ClosedFloatingPointRange<Float> = 0f..1200f,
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
                if (help != null) ParamHelpButton(help)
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
            inputRange = inputRange,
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
internal fun TunerValueDialog(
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
internal fun VocalReveal(visible: Boolean, content: @Composable (Float) -> Unit) {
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

/**
 * 齿音抑制（regulator-sibilance-suppress-enable）详情页。
 *
 * - 卡片1「齿音抑制输出端」：左 / 右 / 左环绕 / 右环绕 下拉选择，决定下面六段编辑哪个声道。
 * - 卡片2：HyperIsland 岛分支同款白色圆角卡片，承载六段滑动条；
 *   滑动条 -50~50，输入法无限制（值原样保留，与原项目音量电平等超大原厂值同范式）。
 */
@Composable
internal fun SibilanceDetailPage(
    state: TunerState,
    onBack: () -> Unit,
) {
    // 与原项目详情页一致：输入法「无限制」用足够大的正负上限表示，纯文本框输入。
    val signedUnlimitedInput = -100_000f..100_000f
    val snapshot = LocalTunerSession.current?.capabilitySnapshot
    val availableChannels = SIBILANCE_AMOUNT_TAGS.indices.filter { index ->
        snapshot?.hasParameter(SIBILANCE_AMOUNT_TAGS[index]) == true
    }
    val requestedChannel = state.sibilanceChannel.coerceIn(0, SIBILANCE_CHANNEL_LABELS.lastIndex)
    val channel = if (requestedChannel in availableChannels) requestedChannel else availableChannels.firstOrNull() ?: requestedChannel
    val values = state.sibilanceAmounts.channel(channel)

    DetailPage(title = "齿音抑制", onBack = onBack) {
        if (availableChannels.size > 1) item {
            TunerParameterCard("输出端") {
                TunerChoiceRow(
                    title = "齿音抑制输出端", value = channel,
                    options = availableChannels,
                    labels = SIBILANCE_CHANNEL_LABELS,
                    onValueChange = { state.sibilanceChannel = it },
                )
            }
        }
        if (availableChannels.contains(channel)) item {
            TunerParameterCard("抑制量") {
                repeat(SIBILANCE_BAND_COUNT) { band ->
                    TunerSlider(
                        title = "第${band + 1}段",
                        value = values.getOrNull(band)?.toFloat() ?: 0f,
                        defaultValue = 0f, range = -50f..50f,
                        inputRangeOverride = signedUnlimitedInput,
                        onValueChange = { newValue ->
                            val updated = state.sibilanceAmounts.channel(channel).toMutableList()
                                .also { it[band] = newValue.toDouble() }
                            state.sibilanceAmounts = state.sibilanceAmounts.withChannel(channel, updated)
                        },
                    )
                }
            }
        }
    }
}
