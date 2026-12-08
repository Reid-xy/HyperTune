package io.github.HyperTune.compose.backend

import org.json.JSONObject

/**
 * 前端隐藏、后端跟随「动态(Dynamic)」写的场景。
 *
 * 这些 profile 在部分设备固件里真实存在，但名字看不懂、也没有独立的调音意义；
 * UI 不展示、不给图标、用户碰不到。为保证系统切到它们时听感与用户调的「动态」一致，
 * 写回 XML 时一律把「动态」那套场景参数写进这些 profile。
 *
 * 归一化时忽略大小写并把空格/下划线都当作分隔符，因此 `Mobility_default`、
 * `mobility default`、`MOBILITY_DEFAULT` 都能命中。
 */
internal val HIDDEN_PROFILE_NAMES = setOf(
    "mobility commute",
    "mobility travel",
    "mobility on the go",
    "mobility default",
    "off",
    "bcap",
)

/** 场景名是否属于「前端隐藏、后端跟随动态」名单。 */
internal fun isHiddenProfile(name: String): Boolean =
    name.replace('_', ' ').trim().lowercase() in HIDDEN_PROFILE_NAMES

/** UI 与 XML 之间的唯一参数模型；数值保持 XML 原始单位，不擅自换算成 dB 或百分比。 */
internal val PORTABLE_DEFAULT_FREQUENCIES = listOf(
    141.0, 234.0, 469.0, 844.0, 1300.0,
    2200.0, 3700.0, 5800.0, 9000.0, 13800.0,
)

/** 低音详情页「选择卡片」用的 10 个低频频点（20-200Hz），即 VIRTUALIZER_BAND_FREQUENCIES 的低频 10 个。 */
internal val LOW_FREQ_10: List<Int> = listOf(20, 25, 32, 40, 50, 63, 80, 100, 125, 160)

/** 虚拟器起始频段 / 起始 Bin 的 30 个候选频率：低频 10 + 中频 10 + 高频 10。 */
internal val VIRTUALIZER_BAND_FREQUENCIES = listOf(
    // 低频 10 个
    20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0,
    // 中频 10 个
    200.0, 250.0, 315.0, 400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0,
    // 高频 10 个
    2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0, 16000.0,
)

internal fun defaultEqBands(): List<EqBandConfiguration> = PORTABLE_DEFAULT_FREQUENCIES.map {
    EqBandConfiguration(frequency = it, gainLeft = 0.0, gainRight = 0.0)
}

internal data class EqBandConfiguration(
    val frequency: Double,
    val gainLeft: Double,
    val gainRight: Double,
)

/** IEQ 预设的真实 DAX 频段；频段数量完全由 XML 决定。 */
internal data class IeqBandConfiguration(
    val frequency: Double,
    val target: Double,
    val attributes: Map<String, String> = emptyMap(),
)

/** DAX 根节点中的一个 IEQ preset 定义。id 统一按字符串保存，以兼容旧字符串 ID 与新版数字 ID。 */
internal data class IeqPresetConfiguration(
    val id: String,
    val name: String,
    val bands: List<IeqBandConfiguration>,
)

/** GEQ 预设也按 DAX 实际频段数量保存，不受 UI 十段均衡器影响。 */
internal data class GraphicEqualizerBandConfiguration(
    val frequency: Double,
    val gain: Double,
    val attributes: Map<String, String> = emptyMap(),
)

internal data class GraphicEqualizerPresetConfiguration(
    val id: String,
    val name: String,
    val bands: List<GraphicEqualizerBandConfiguration>,
)

/**
 * 场景级参数：位于 profile 的 endpoint_type 内，按 Profile 独立读写。
 * 用户切换场景时，这些值随场景切换；外放 / 耳机各自一套。
 */
internal data class SceneParameters(
    // IEQ：开关 + 深度 + 场景当前引用的 preset ID（旧版字符串、新版数字均按字符串保存）
    val ieqEnable: Boolean = false,
    val ieqAmount: Double = 0.0,
    val ieqPreset: String = "",
    val dialogueEnhancement: Boolean = false,
    val vocalEnhancement: Double = 8.0,
    val dialogueDucking: Double = 0.0,
    val bassEnhancement: Boolean = false,
    val virtualBass: Boolean = false,
    val surroundEnhancement: Boolean = false,
    val surroundStrength: Double = 0.0,
    val virtualSurround: Boolean = false,
    // 音量增强：volmax-boost 直接就是一个 0-100 的滑动条，无独立开关
    val maxLoudness: Double = 0.0,
    // 音量均衡器（Volume Leveler）
    val volumeLevelerEnabled: Boolean = false,
    val volumeLevelerAmount: Double = 0.0,
    val volumeLevelerInTarget: Double = -256.0,
    val volumeLevelerOutTarget: Double = -256.0,
    // 听力保护（Hearing Protection）：开关 + 4 个子参数
    val hearingProtectionEnable: Boolean = false,
    val hearingProtectionRmsAveraging: Double = 6.0,
    val hearingProtectionRmsAttenuation: Double = -256.0,
    val hearingProtectionAttack: Double = 900.0,
    val hearingProtectionRelease: Double = 1600.0,
    // 耳机虚拟器（双耳虚拟器接管）
    val headphoneVirtualizer: Boolean = false,
    val headtrackingEnabled: Boolean = false,
    val sourceDistance: Double = 4.0,
    val lrAngle: Double = 45.0,
    // 扬声器虚拟器起始频段 / 起始 Bin（直接写 Hz）
    val virtualizerStartBand: Double = 0.0,
    val virtualizerStartBin: Double = 0.0,
) {
    init {
        val scalars = listOf(
            ieqAmount, vocalEnhancement, dialogueDucking, surroundStrength, maxLoudness,
            volumeLevelerAmount, volumeLevelerInTarget, volumeLevelerOutTarget,
            hearingProtectionRmsAveraging, hearingProtectionRmsAttenuation,
            hearingProtectionAttack, hearingProtectionRelease,
            sourceDistance, lrAngle, virtualizerStartBand, virtualizerStartBin,
        )
        require(scalars.all(Double::isFinite)) { "场景参数不能是 NaN 或无穷大" }
    }
}

/**
 * Tuning 级参数：位于 tuning 的 data 内。系统按硬件状态自动切换 tuning，
 * 与 Profile 不是同一维度，因此一套写所有 tuning（不随场景变化）。
 */
/**
 * 调节器（Regulator）：位于 tuning 的 data 内，与输出模式（外放/耳机）各一套。
 * regulatorEnable 为总开关；开启时强制三个子项全开（UI 与写入均由会话层保证）。
 */
internal data class RegulatorParameters(
    val regulatorEnable: Boolean = false,
    val speakerDistEnable: Boolean = false,
    val sibilanceSuppressEnable: Boolean = false,
    val aerophoneSuppressEnable: Boolean = false,
    // 齿音抑制四个输出端各自的六段抑制量；保留 XML 原始单位（原厂常见负值）。
    val sibilanceAmounts: SibilanceAmounts = SibilanceAmounts(),
    // 音色保留：regulator-timbre-preservation，滑条 0-30，无输入法。
    val timbrePreservation: Double = 0.0,
    // 压力量：regulator-stress-amount，可变长声道数组（原厂四个声道）。
    val stressAmounts: List<Double> = emptyList(),
    // 失真斜率：regulator-distortion-slope，滑条 0-100。
    val distortionSlope: Double = 0.0,
    // 管乐器抑制量：regulator-aerophone-suppress-amount，可变长声道数组。
    val aerophoneAmounts: List<Double> = emptyList(),
)

/** 齿音抑制输出端顺序：左 / 右 / 左环绕 / 右环绕，每个输出端六段。 */
internal val SIBILANCE_CHANNEL_LABELS = listOf("左", "右", "左环绕", "右环绕")
internal const val SIBILANCE_BAND_COUNT = 6

internal data class SibilanceAmounts(
    val left: List<Double> = List(SIBILANCE_BAND_COUNT) { 0.0 },
    val right: List<Double> = List(SIBILANCE_BAND_COUNT) { 0.0 },
    val leftSurround: List<Double> = List(SIBILANCE_BAND_COUNT) { 0.0 },
    val rightSurround: List<Double> = List(SIBILANCE_BAND_COUNT) { 0.0 },
) {
    fun channel(index: Int): List<Double> = when (index) {
        0 -> left
        1 -> right
        2 -> leftSurround
        3 -> rightSurround
        else -> left
    }

    fun withChannel(index: Int, values: List<Double>): SibilanceAmounts = when (index) {
        0 -> copy(left = values)
        1 -> copy(right = values)
        2 -> copy(leftSurround = values)
        3 -> copy(rightSurround = values)
        else -> copy(left = values)
    }

    fun normalized(): SibilanceAmounts = copy(
        left = left.normalizeBands(),
        right = right.normalizeBands(),
        leftSurround = leftSurround.normalizeBands(),
        rightSurround = rightSurround.normalizeBands(),
    )

    private fun List<Double>.normalizeBands(): List<Double> =
        List(SIBILANCE_BAND_COUNT) { i -> requireFinite(getOrNull(i) ?: 0.0) }

    private fun requireFinite(value: Double): Double {
        require(value.isFinite()) { "齿音抑制量不能是 NaN 或无穷大" }
        return value
    }
}

/** DAX tuning/data 下四个齿音抑制量字段名，顺序与 [SIBILANCE_CHANNEL_LABELS] 一致。 */
internal val SIBILANCE_AMOUNT_TAGS = listOf(
    "regulator-sibilance-suppress-amounts-left",
    "regulator-sibilance-suppress-amounts-right",
    "regulator-sibilance-suppress-amounts-left-surround",
    "regulator-sibilance-suppress-amounts-right-surround",
)

/** XML 结构化低音参数模型。原始数值单位保持不变；这些模型暂作兼容视图，不改变 JSON/SQLite schema。 */
internal data class FrequencyRange(
    val low: Double,
    val high: Double,
) {
    init { require(low.isFinite() && high.isFinite() && low <= high) }
}

internal data class BassEnhancerParameters(
    val boost: Double,
    val width: Double,
    val cutoff: Double,
)

internal data class BassExtractionParameters(
    val enabled: Boolean,
    val cutoff: Double,
)

internal data class VirtualBassParameters(
    val mode: Int,
    val gain: Double,
    val slopeGain: Double,
    /** harmonic_2, harmonic_3, harmonic_4 的 XML 属性顺序。 */
    val subgains: List<Double>,
    val harmonicGains: List<Double>,
    val compressorTuning: List<Double>,
    val rolloffGain: Double,
    val sourceRange: FrequencyRange,
)

internal data class VirtualBassMixParameters(
    val mixRange: FrequencyRange,
    val mixFrequencies: List<Double>,
    val hybridGains: List<Double>,
    val blendLinearGain: Double,
    val blendLinearSeparated: List<Double>,
)

internal data class TuningParameters(
    val regulator: RegulatorParameters = RegulatorParameters(),
    // 动态扬声器优化量：dynamic-speaker-optimization-amount，滑条 0-100。
    val dynamicSpeakerOptimizationAmount: Double = 0.0,
    // 动态扬声器优化扬声器间隔：dynamic-speaker-optimization-speaker-interval，左/右两值（原厂 "160,160"）。
    val speakerIntervals: List<Double> = emptyList(),
    // 多频段动态范围控制（MBDrc，tuning/data 下）：全频段分组数组，可变长，原样回写。
    val fullMbdrcBandGroup: List<Double> = emptyList(),
    // 低音动态范围控制：bass-mbdrc-enable 开关 + bass-mbdrc-tuning 可变长调谐数组。
    val bassMbdrcEnable: Boolean = false,
    val bassMbdrcTuning: List<Double> = emptyList(),
    // 中高频动态范围控制：mid-treble-mbdrc-enable 开关 + mid-treble-mbdrc-tuning 可变长调谐数组。
    val midTrebleMbdrcEnable: Boolean = false,
    val midTrebleMbdrcTuning: List<Double> = emptyList(),
    // 低音提取（tuning/data 下的 bass-extraction-enable），独立开关，开启后低音增强子项才生效。
    val bassExtractionEnable: Boolean = false,
    val bassBoost: Double = 0.0,
    val bassWidth: Double = 0.0,
    val bassEnhancerCutoff: Double = 100.0,
    val bassExtractionCutoff: Double = 120.0,
    val virtualBassGain: Double = 0.0,
    val slopeGain: Double = 0.0,
    // 次增益：subgains 的 harmonic_2/3/4 三个属性，固定 3 段（二/三/四次）。
    val harmonic2: Double = 0.0,
    val harmonic3: Double = 0.0,
    val harmonic4: Double = 0.0,
    // 以下均为可变长逗号数组，段数完全由原厂配置/用户添加决定，UI 逐段展示。
    val harmgains: List<Double> = emptyList(),
    val compressorTuning: List<Double> = emptyList(),
    val hybgains: List<Double> = emptyList(),
    // 源/混合频段：属性型 frequency_low/frequency_high（各 2 个，UI 上限/下限切换）。
    val sourceBandLow: Double = 20.0,
    val sourceBandHigh: Double = 120.0,
    val mixBandLow: Double = 20.0,
    val mixBandHigh: Double = 120.0,
    // 混合频率数值（mix-frequency value，逗号数组，第一值/第二值…）。
    val mixFrequencies: List<Double> = emptyList(),
    val rolloffGain: Double = 0.0,
    val blendLinearGain: Double = 0.0,
    // 线性混合增益分离（blend-linear-gain-separated value，逗号数组，第一值/第二值）。
    val blendLinearSeparated: List<Double> = emptyList(),
    val virtualBassMode: Int = 3,
    // 虚拟器模式（speaker-virtualizer-mode，tuning 级）：0-4，无输入法。
    val speakerVirtualizerMode: Int = 3,
    val frontAngle: Double = 0.0,
    val heightAngle: Double = 0.0,
    val surroundAngle: Double = 0.0,
    // 扬声器虚拟器补充角度（tuning 层）
    val speakerBaseAngle: Double = 0.0,
    val rearHeightAngle: Double = 0.0,
    val rearSurroundAngle: Double = 0.0,
    val eqBands: List<EqBandConfiguration> = defaultEqBands(),
) {
    init {
        require(virtualBassMode in 0..4) { "virtual-bass-mode 必须为 0 至 4" }
        require(speakerVirtualizerMode in 0..4) { "speaker-virtualizer-mode 必须为 0 至 4" }
        require(eqBands.all { band ->
            band.frequency.isFinite() && band.frequency in 0.0..99_900.0 &&
                band.gainLeft.isFinite() && band.gainRight.isFinite()
        }) { "EQ 包含无效频率或增益" }
        val scalars = listOf(
            dynamicSpeakerOptimizationAmount,
            bassBoost, bassWidth, bassEnhancerCutoff, bassExtractionCutoff,
            virtualBassGain, slopeGain, harmonic2, harmonic3, harmonic4,
            rolloffGain, blendLinearGain,
            sourceBandLow, sourceBandHigh, mixBandLow, mixBandHigh,
            frontAngle, heightAngle, surroundAngle,
            speakerBaseAngle, rearHeightAngle, rearSurroundAngle,
            regulator.timbrePreservation, regulator.distortionSlope,
        )
        require(scalars.all(Double::isFinite)) { "音效参数不能是 NaN 或无穷大" }
        require(listOf(
            speakerIntervals, harmgains, compressorTuning, hybgains, mixFrequencies,
            blendLinearSeparated, regulator.stressAmounts, regulator.aerophoneAmounts,
            fullMbdrcBandGroup, bassMbdrcTuning, midTrebleMbdrcTuning,
        ).all { values -> values.all(Double::isFinite) }) { "数组参数不能是 NaN 或无穷大" }
        require(sourceBandLow <= sourceBandHigh) { "虚拟低音源频段下限不能高于上限" }
        require(mixBandLow <= mixBandHigh) { "虚拟低音混合频段下限不能高于上限" }
    }

    /** 取可变长数组的第 [index] 段，越界返回 0（供 UI 逐段编辑）。 */
    fun arrayValue(tag: String, index: Int): Double =
        (when (tag) {
            "harmgains" -> harmgains
            "compressor_tuning" -> compressorTuning
            "hybgains" -> hybgains
            "mix_frequencies" -> mixFrequencies
            "blend_linear_separated" -> blendLinearSeparated
            else -> emptyList()
        }).getOrNull(index) ?: 0.0

    /** 用新值替换可变长数组第 [index] 段；越界时补 0 到足够长度。 */
    fun withArrayValue(tag: String, index: Int, value: Double): TuningParameters {
        fun replace(source: List<Double>): List<Double> {
            val mutable = source.toMutableList()
            while (mutable.size <= index) mutable += 0.0
            mutable[index] = value
            return mutable
        }
        return when (tag) {
            "harmgains" -> copy(harmgains = replace(harmgains))
            "compressor_tuning" -> copy(compressorTuning = replace(compressorTuning))
            "hybgains" -> copy(hybgains = replace(hybgains))
            "mix_frequencies" -> copy(mixFrequencies = replace(mixFrequencies))
            "blend_linear_separated" -> copy(blendLinearSeparated = replace(blendLinearSeparated))
            else -> this
        }
    }

    /** 在可变长数组末尾追加一段（值为 0）。 */
    fun appendArray(tag: String): TuningParameters = when (tag) {
        "harmgains" -> copy(harmgains = harmgains + 0.0)
        "compressor_tuning" -> copy(compressorTuning = compressorTuning + 0.0)
        "hybgains" -> copy(hybgains = hybgains + 0.0)
        "mix_frequencies" -> copy(mixFrequencies = mixFrequencies + 0.0)
        "blend_linear_separated" -> copy(blendLinearSeparated = blendLinearSeparated + 0.0)
        else -> this
    }
}

/** 将旧平铺模型投影为结构化模型，供新 codec / domain 逐步迁移；不会改变持久化格式。 */
internal fun TuningParameters.bassEnhancerModel() = BassEnhancerParameters(
    boost = bassBoost, width = bassWidth, cutoff = bassEnhancerCutoff,
)

internal fun TuningParameters.bassExtractionModel() = BassExtractionParameters(
    enabled = bassExtractionEnable, cutoff = bassExtractionCutoff,
)

internal fun TuningParameters.virtualBassModel() = VirtualBassParameters(
    mode = virtualBassMode,
    gain = virtualBassGain,
    slopeGain = slopeGain,
    subgains = listOf(harmonic2, harmonic3, harmonic4),
    harmonicGains = harmgains,
    compressorTuning = compressorTuning,
    rolloffGain = rolloffGain,
    sourceRange = FrequencyRange(sourceBandLow, sourceBandHigh),
)

internal fun TuningParameters.virtualBassMixModel() = VirtualBassMixParameters(
    mixRange = FrequencyRange(mixBandLow, mixBandHigh),
    mixFrequencies = mixFrequencies,
    hybridGains = hybgains,
    blendLinearGain = blendLinearGain,
    blendLinearSeparated = blendLinearSeparated,
)

internal fun TuningParameters.withBassEnhancer(model: BassEnhancerParameters) = copy(
    bassBoost = model.boost, bassWidth = model.width, bassEnhancerCutoff = model.cutoff,
)

internal fun TuningParameters.withBassExtraction(model: BassExtractionParameters) = copy(
    bassExtractionEnable = model.enabled, bassExtractionCutoff = model.cutoff,
)

internal fun TuningParameters.withVirtualBass(model: VirtualBassParameters) = copy(
    virtualBassMode = model.mode,
    virtualBassGain = model.gain,
    slopeGain = model.slopeGain,
    harmonic2 = model.subgains.getOrNull(0) ?: harmonic2,
    harmonic3 = model.subgains.getOrNull(1) ?: harmonic3,
    harmonic4 = model.subgains.getOrNull(2) ?: harmonic4,
    harmgains = model.harmonicGains,
    compressorTuning = model.compressorTuning,
    rolloffGain = model.rolloffGain,
    sourceBandLow = model.sourceRange.low,
    sourceBandHigh = model.sourceRange.high,
)

internal fun TuningParameters.withVirtualBassMix(model: VirtualBassMixParameters) = copy(
    mixBandLow = model.mixRange.low,
    mixBandHigh = model.mixRange.high,
    mixFrequencies = model.mixFrequencies,
    hybgains = model.hybridGains,
    blendLinearGain = model.blendLinearGain,
    blendLinearSeparated = model.blendLinearSeparated,
)

/** 一个 Profile（场景）及其外放 / 耳机两套场景级参数。 */
internal data class ProfileConfiguration(
    val id: String,
    val name: String,
    val group: String,
    val speaker: SceneParameters,
    val headphone: SceneParameters,
    // Profile 级参数：位于 profile 的 data 直下，不分外放 / 耳机。
    val reverbSuppression: Boolean = false,
    val reverbSuppressionAmount: Double = 0.0,
    val headphoneReverbGain: Double = 0.0,
    /** 该 Profile 在 XML 里真实存在的 endpoint_type id（如 speaker / headphone / other）。 */
    val endpoints: List<String> = listOf("speaker", "headphone"),
) {
    init {
        val scalars = listOf(reverbSuppressionAmount, headphoneReverbGain)
        require(scalars.all(Double::isFinite)) { "Profile 参数不能是 NaN 或无穷大" }
    }
}

/**
 * @property profiles 设备实际存在的场景，按 XML 顺序；读写按 id 精确匹配。
 * @property speakerUnified 外放全局统一：为真时外放的所有场景共用一套配置。
 * @property headphoneUnified 耳机全局统一：为真时耳机的所有场景共用一套配置。
 * 两个开关互相独立，分别作用于各自输出模式内的全部 profile。
 */
internal data class TuningConfiguration(
    val profiles: List<ProfileConfiguration>,
    val speakerTuning: TuningParameters,
    val headphoneTuning: TuningParameters,
    val speakerUnified: Boolean = false,
    val headphoneUnified: Boolean = false,
    /** 配置里真实存在的 IEQ preset 定义；每个 preset 保留 XML 实际频段数量。 */
    val ieqPresets: List<IeqPresetConfiguration> = emptyList(),
    /** 新版 DAX 使用数字 ID + name + ieq_preset 引用；旧版使用字符串 ID + preset 引用。 */
    val ieqNumericIds: Boolean = false,
    /** 全部 GEQ 预设定义；解析和分享均保留 DAX 原始频段数量。 */
    val geqPresets: List<GraphicEqualizerPresetConfiguration> = emptyList(),
    /**
     * 全局统一视图各自的参数（仅草稿/分享携带，DAX XML 里没有独立存储）。
     * null 表示未提供，加载方回退到「动态」场景作为汇总基准。
     */
    val speakerUnifiedScene: SceneParameters? = null,
    val headphoneUnifiedScene: SceneParameters? = null,
) {
    init {
        require(profiles.isNotEmpty()) { "TuningConfiguration 至少需要一个 Profile" }
    }
}

internal data class DeviceMetadata(
    val model: String,
    val fingerprint: String,
    val profileIds: List<String>,
    val endpointIds: List<String>,
    val tuningNames: List<String>,
)

/**
 * 设备实际支持的调音能力。由 DolbyXmlEngine 扫描原厂配置得出。
 * UI 据此隐藏"XML 里根本不存在、写了也不生效"的假滑块，
 * 兑现"看得见的都能调、调了的都生效"。不影响归零策略。
 */
internal data class DolbyCapabilities(
    val ieq: Boolean = false,
    val hearingProtection: Boolean = false,
    val bassEnhancer: Boolean = false,
    val virtualBass: Boolean = false,
    val virtualBassSubgains: Boolean = false,
    val virtualBassHarmgains: Boolean = false,
    val virtualBassRolloff: Boolean = false,
    val virtualBassBlendLinear: Boolean = false,
    val virtualBassMode: Boolean = false,
    val speakerVirtualizerMode: Boolean = false,
    val virtualizerAngles: Boolean = false,
    val surround: Boolean = false,
    val dialogue: Boolean = false,
    val volumeBoost: Boolean = false,
    val eqBands: Boolean = false,
    // 混响抑制（profile 级）
    val reverbSuppression: Boolean = false,
    // 音量均衡器
    val volumeLeveler: Boolean = false,
    // 耳机虚拟器（双耳接管）
    val headphoneVirtualizer: Boolean = false,
    val headtracking: Boolean = false,
    val sourceDistance: Boolean = false,
    val lrAngle: Boolean = false,
    val headphoneReverbGain: Boolean = false,
    // 扬声器虚拟器补充参数
    val virtualizerStartBand: Boolean = false,
    val virtualizerStartBin: Boolean = false,
    val speakerBaseAngle: Boolean = false,
    val rearSpeakerAngles: Boolean = false,
    // MBDRC 按 XML 节点分别判定，避免缺失数组时仍显示空白选择器。
    val fullMbdrcBandGroup: Boolean = false,
    val bassMbdrcEnable: Boolean = false,
    val bassMbdrcTuning: Boolean = false,
    val midTrebleMbdrcEnable: Boolean = false,
    val midTrebleMbdrcTuning: Boolean = false,
    val regulator: Boolean = false,
) {
    companion object {
        /** session 尚未就绪时的兜底：全部展示，保持旧行为。 */
        val ALL = DolbyCapabilities(
            ieq = true, hearingProtection = true,
            bassEnhancer = true, virtualBass = true, virtualBassSubgains = true,
            virtualBassHarmgains = true, virtualBassRolloff = true,
            virtualBassBlendLinear = true, virtualBassMode = true,
            speakerVirtualizerMode = true,
            virtualizerAngles = true, surround = true, dialogue = true,
            volumeBoost = true, eqBands = true,
            reverbSuppression = true, volumeLeveler = true,
            headphoneVirtualizer = true, headtracking = true,
            sourceDistance = true, lrAngle = true, headphoneReverbGain = true,
            virtualizerStartBand = true, virtualizerStartBin = true,
            speakerBaseAngle = true, rearSpeakerAngles = true,
            fullMbdrcBandGroup = true, bassMbdrcEnable = true, bassMbdrcTuning = true,
            midTrebleMbdrcEnable = true, midTrebleMbdrcTuning = true, regulator = true,
        )

        /** 从会话元数据反序列化设备能力，供非首次启动免读配置恢复。 */
        fun fromJson(json: JSONObject): DolbyCapabilities = DolbyCapabilities(
            ieq = json.optBoolean("ieq"),
            hearingProtection = json.optBoolean("hearingProtection"),
            bassEnhancer = json.optBoolean("bassEnhancer"),
            virtualBass = json.optBoolean("virtualBass"),
            virtualBassSubgains = json.optBoolean("virtualBassSubgains"),
            virtualBassHarmgains = json.optBoolean("virtualBassHarmgains"),
            virtualBassRolloff = json.optBoolean("virtualBassRolloff"),
            virtualBassBlendLinear = json.optBoolean("virtualBassBlendLinear"),
            virtualBassMode = json.optBoolean("virtualBassMode"),
            speakerVirtualizerMode = json.optBoolean("speakerVirtualizerMode"),
            virtualizerAngles = json.optBoolean("virtualizerAngles"),
            surround = json.optBoolean("surround"),
            dialogue = json.optBoolean("dialogue"),
            volumeBoost = json.optBoolean("volumeBoost"),
            eqBands = json.optBoolean("eqBands"),
            reverbSuppression = json.optBoolean("reverbSuppression"),
            volumeLeveler = json.optBoolean("volumeLeveler"),
            headphoneVirtualizer = json.optBoolean("headphoneVirtualizer"),
            headtracking = json.optBoolean("headtracking"),
            sourceDistance = json.optBoolean("sourceDistance"),
            lrAngle = json.optBoolean("lrAngle"),
            headphoneReverbGain = json.optBoolean("headphoneReverbGain"),
            virtualizerStartBand = json.optBoolean("virtualizerStartBand"),
            virtualizerStartBin = json.optBoolean("virtualizerStartBin"),
            speakerBaseAngle = json.optBoolean("speakerBaseAngle"),
            rearSpeakerAngles = json.optBoolean("rearSpeakerAngles"),
            fullMbdrcBandGroup = json.optBoolean("fullMbdrcBandGroup"),
            bassMbdrcEnable = json.optBoolean("bassMbdrcEnable"),
            bassMbdrcTuning = json.optBoolean("bassMbdrcTuning"),
            midTrebleMbdrcEnable = json.optBoolean("midTrebleMbdrcEnable"),
            midTrebleMbdrcTuning = json.optBoolean("midTrebleMbdrcTuning"),
            regulator = json.optBoolean("regulator"),
        )
    }

    /** 序列化到会话元数据；读取原厂配置被限制为首次/恢复原厂后仍需保留能力信息。 */
    fun toJson(): JSONObject = JSONObject()
        .put("ieq", ieq)
        .put("hearingProtection", hearingProtection)
        .put("bassEnhancer", bassEnhancer)
        .put("virtualBass", virtualBass)
        .put("virtualBassSubgains", virtualBassSubgains)
        .put("virtualBassHarmgains", virtualBassHarmgains)
        .put("virtualBassRolloff", virtualBassRolloff)
        .put("virtualBassBlendLinear", virtualBassBlendLinear)
        .put("virtualBassMode", virtualBassMode)
        .put("speakerVirtualizerMode", speakerVirtualizerMode)
        .put("virtualizerAngles", virtualizerAngles)
        .put("surround", surround)
        .put("dialogue", dialogue)
        .put("volumeBoost", volumeBoost)
        .put("eqBands", eqBands)
        .put("reverbSuppression", reverbSuppression)
        .put("volumeLeveler", volumeLeveler)
        .put("headphoneVirtualizer", headphoneVirtualizer)
        .put("headtracking", headtracking)
        .put("sourceDistance", sourceDistance)
        .put("lrAngle", lrAngle)
        .put("headphoneReverbGain", headphoneReverbGain)
        .put("virtualizerStartBand", virtualizerStartBand)
        .put("virtualizerStartBin", virtualizerStartBin)
        .put("speakerBaseAngle", speakerBaseAngle)
        .put("rearSpeakerAngles", rearSpeakerAngles)
        .put("fullMbdrcBandGroup", fullMbdrcBandGroup)
        .put("bassMbdrcEnable", bassMbdrcEnable)
        .put("bassMbdrcTuning", bassMbdrcTuning)
        .put("midTrebleMbdrcEnable", midTrebleMbdrcEnable)
        .put("midTrebleMbdrcTuning", midTrebleMbdrcTuning)
        .put("regulator", regulator)

    /** 多套配置取并集：任一文件具备的能力即可展示。 */
    fun union(other: DolbyCapabilities): DolbyCapabilities = DolbyCapabilities(
        ieq = ieq || other.ieq,
        hearingProtection = hearingProtection || other.hearingProtection,
        bassEnhancer = bassEnhancer || other.bassEnhancer,
        virtualBass = virtualBass || other.virtualBass,
        virtualBassSubgains = virtualBassSubgains || other.virtualBassSubgains,
        virtualBassHarmgains = virtualBassHarmgains || other.virtualBassHarmgains,
        virtualBassRolloff = virtualBassRolloff || other.virtualBassRolloff,
        virtualBassBlendLinear = virtualBassBlendLinear || other.virtualBassBlendLinear,
        virtualBassMode = virtualBassMode || other.virtualBassMode,
        speakerVirtualizerMode = speakerVirtualizerMode || other.speakerVirtualizerMode,
        virtualizerAngles = virtualizerAngles || other.virtualizerAngles,
        surround = surround || other.surround,
        dialogue = dialogue || other.dialogue,
        volumeBoost = volumeBoost || other.volumeBoost,
        eqBands = eqBands || other.eqBands,
        reverbSuppression = reverbSuppression || other.reverbSuppression,
        volumeLeveler = volumeLeveler || other.volumeLeveler,
        headphoneVirtualizer = headphoneVirtualizer || other.headphoneVirtualizer,
        headtracking = headtracking || other.headtracking,
        sourceDistance = sourceDistance || other.sourceDistance,
        lrAngle = lrAngle || other.lrAngle,
        headphoneReverbGain = headphoneReverbGain || other.headphoneReverbGain,
        virtualizerStartBand = virtualizerStartBand || other.virtualizerStartBand,
        virtualizerStartBin = virtualizerStartBin || other.virtualizerStartBin,
        speakerBaseAngle = speakerBaseAngle || other.speakerBaseAngle,
        rearSpeakerAngles = rearSpeakerAngles || other.rearSpeakerAngles,
        fullMbdrcBandGroup = fullMbdrcBandGroup || other.fullMbdrcBandGroup,
        bassMbdrcEnable = bassMbdrcEnable || other.bassMbdrcEnable,
        bassMbdrcTuning = bassMbdrcTuning || other.bassMbdrcTuning,
        midTrebleMbdrcEnable = midTrebleMbdrcEnable || other.midTrebleMbdrcEnable,
        midTrebleMbdrcTuning = midTrebleMbdrcTuning || other.midTrebleMbdrcTuning,
        regulator = regulator || other.regulator,
    )
}
