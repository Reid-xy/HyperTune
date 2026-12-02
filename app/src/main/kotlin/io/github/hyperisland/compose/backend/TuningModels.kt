package io.github.hyperisland.compose.backend

/** UI 与 XML 之间的唯一参数模型；数值保持 XML 原始单位，不擅自换算成 dB 或百分比。 */
internal val PORTABLE_DEFAULT_FREQUENCIES = listOf(
    141.0, 234.0, 469.0, 844.0, 1300.0,
    2200.0, 3700.0, 5800.0, 9000.0, 13800.0,
)

internal fun defaultEqBands(): List<EqBandConfiguration> = PORTABLE_DEFAULT_FREQUENCIES.map {
    EqBandConfiguration(frequency = it, gainLeft = 0.0, gainRight = 0.0)
}

internal data class EqBandConfiguration(
    val frequency: Double,
    val gainLeft: Double,
    val gainRight: Double,
)

/**
 * 场景级参数：位于 profile 的 endpoint_type 内，按 Profile 独立读写。
 * 用户切换场景时，这些值随场景切换；外放 / 耳机各自一套。
 */
internal data class SceneParameters(
    val dialogueEnhancement: Boolean = false,
    val vocalEnhancement: Double = 8.0,
    val dialogueDucking: Double = 0.0,
    val bassEnhancement: Boolean = false,
    val virtualBass: Boolean = false,
    val surroundEnhancement: Boolean = false,
    val surroundStrength: Double = 0.0,
    val virtualSurround: Boolean = false,
    val volumeBoost: Boolean = false,
    val maxLoudness: Double = 0.0,
) {
    init {
        val scalars = listOf(
            vocalEnhancement, dialogueDucking, surroundStrength, maxLoudness,
        )
        require(scalars.all(Double::isFinite)) { "场景参数不能是 NaN 或无穷大" }
    }
}

/**
 * Tuning 级参数：位于 tuning 的 data 内。系统按硬件状态自动切换 tuning，
 * 与 Profile 不是同一维度，因此一套写所有 tuning（不随场景变化）。
 */
internal data class TuningParameters(
    val bassBoost: Double = 0.0,
    val bassWidth: Double = 0.0,
    val bassEnhancerCutoff: Double = 100.0,
    val bassExtractionCutoff: Double = 120.0,
    val virtualBassGain: Double = 0.0,
    val harmonic2: Double = 0.0,
    val harmonic3: Double = 0.0,
    val harmonic4: Double = 0.0,
    // harmgains 谐波增益的四个分量（与 subgains 的 harmonic_2/3/4 是不同参数）
    val harmgainBase: Double = 0.0,
    val harmgain2: Double = 0.0,
    val harmgain3: Double = 0.0,
    val harmgain4: Double = 0.0,
    val rolloffGain: Double = 0.0,
    val blendLinearGain: Double = 0.0,
    val mixFrequencyLow: Double = 20.0,
    val mixFrequencyHigh: Double = 680.0,
    val sourceBandLow: Double = 20.0,
    val sourceBandHigh: Double = 120.0,
    val mixBandLow: Double = 20.0,
    val mixBandHigh: Double = 120.0,
    val virtualBassMode: Int = 3,
    val frontAngle: Double = 0.0,
    val heightAngle: Double = 0.0,
    val surroundAngle: Double = 0.0,
    val eqBands: List<EqBandConfiguration> = defaultEqBands(),
) {
    init {
        require(eqBands.size == 10) { "audio-optimizer 必须恰好包含 10 个频段" }
        require(virtualBassMode in 0..3) { "virtual-bass-mode 必须为 0 至 3" }
        require(eqBands.all { band ->
            band.frequency.isFinite() && band.frequency in 0.0..99_900.0 &&
                band.gainLeft.isFinite() && band.gainRight.isFinite()
        }) { "EQ 包含无效频率或增益" }
        val scalars = listOf(
            bassBoost, bassWidth, bassEnhancerCutoff, bassExtractionCutoff,
            virtualBassGain, harmonic2, harmonic3, harmonic4,
            harmgainBase, harmgain2, harmgain3, harmgain4,
            rolloffGain, blendLinearGain, mixFrequencyLow, mixFrequencyHigh,
            sourceBandLow, sourceBandHigh, mixBandLow, mixBandHigh,
            frontAngle, heightAngle, surroundAngle,
        )
        require(scalars.all(Double::isFinite)) { "音效参数不能是 NaN 或无穷大" }
        require(sourceBandLow <= sourceBandHigh) { "虚拟低音源频段下限不能高于上限" }
        require(mixBandLow <= mixBandHigh) { "虚拟低音混合频段下限不能高于上限" }
    }
}

/** 一个 Profile（场景）及其外放 / 耳机两套场景级参数。 */
internal data class ProfileConfiguration(
    val id: String,
    val name: String,
    val group: String,
    val speaker: SceneParameters,
    val headphone: SceneParameters,
)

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
    val bassEnhancer: Boolean = false,
    val virtualBass: Boolean = false,
    val virtualBassSubgains: Boolean = false,
    val virtualBassHarmgains: Boolean = false,
    val virtualBassRolloff: Boolean = false,
    val virtualBassBlendLinear: Boolean = false,
    val virtualBassMode: Boolean = false,
    val virtualizerAngles: Boolean = false,
    val surround: Boolean = false,
    val dialogue: Boolean = false,
    val volumeBoost: Boolean = false,
    val eqBands: Boolean = false,
) {
    companion object {
        /** session 尚未就绪时的兜底：全部展示，保持旧行为。 */
        val ALL = DolbyCapabilities(
            bassEnhancer = true, virtualBass = true, virtualBassSubgains = true,
            virtualBassHarmgains = true, virtualBassRolloff = true,
            virtualBassBlendLinear = true, virtualBassMode = true,
            virtualizerAngles = true, surround = true, dialogue = true,
            volumeBoost = true, eqBands = true,
        )
    }

    /** 多套配置取并集：任一文件具备的能力即可展示。 */
    fun union(other: DolbyCapabilities): DolbyCapabilities = DolbyCapabilities(
        bassEnhancer = bassEnhancer || other.bassEnhancer,
        virtualBass = virtualBass || other.virtualBass,
        virtualBassSubgains = virtualBassSubgains || other.virtualBassSubgains,
        virtualBassHarmgains = virtualBassHarmgains || other.virtualBassHarmgains,
        virtualBassRolloff = virtualBassRolloff || other.virtualBassRolloff,
        virtualBassBlendLinear = virtualBassBlendLinear || other.virtualBassBlendLinear,
        virtualBassMode = virtualBassMode || other.virtualBassMode,
        virtualizerAngles = virtualizerAngles || other.virtualizerAngles,
        surround = surround || other.surround,
        dialogue = dialogue || other.dialogue,
        volumeBoost = volumeBoost || other.volumeBoost,
        eqBands = eqBands || other.eqBands,
    )
}
