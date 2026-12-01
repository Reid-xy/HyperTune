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

internal data class OutputConfiguration(
    val dialogueEnhancement: Boolean = false,
    val vocalEnhancement: Double = 8.0,
    val dialogueDucking: Double = 0.0,
    val bassEnhancement: Boolean = false,
    val bassBoost: Double = 0.0,
    val bassWidth: Double = 0.0,
    val bassEnhancerCutoff: Double = 100.0,
    val bassExtractionCutoff: Double = 120.0,
    val virtualBass: Boolean = false,
    val virtualBassGain: Double = 0.0,
    val harmonic2: Double = 0.0,
    val harmonic3: Double = 0.0,
    val harmonic4: Double = 0.0,
    val sourceBandLow: Double = 20.0,
    val sourceBandHigh: Double = 120.0,
    val mixBandLow: Double = 20.0,
    val mixBandHigh: Double = 120.0,
    val virtualBassMode: Int = 3,
    val surroundEnhancement: Boolean = false,
    val surroundStrength: Double = 0.0,
    val virtualSurround: Boolean = false,
    val frontAngle: Double = 0.0,
    val heightAngle: Double = 0.0,
    val surroundAngle: Double = 0.0,
    val volumeBoost: Boolean = false,
    val maxLoudness: Double = 0.0,
    val eqBands: List<EqBandConfiguration> = defaultEqBands(),
) {
    init {
        require(eqBands.size == 10) { "audio-optimizer 必须恰好包含 10 个频段" }
        require(virtualBassMode in 0..3) { "virtual-bass-mode 必须为 0 至 3" }
        require(eqBands.all { band ->
            band.frequency.isFinite() && band.frequency in 0.0..99_900.0 &&
                band.gainLeft.isFinite() && band.gainRight.isFinite()
        }) { "EQ 包含无效频率或增益" }
        val scalarValues = listOf(
            vocalEnhancement, dialogueDucking, bassBoost, bassWidth,
            bassEnhancerCutoff, bassExtractionCutoff, virtualBassGain,
            harmonic2, harmonic3, harmonic4, sourceBandLow, sourceBandHigh,
            mixBandLow, mixBandHigh, surroundStrength, frontAngle, heightAngle,
            surroundAngle, maxLoudness,
        )
        require(scalarValues.all(Double::isFinite)) { "音效参数不能是 NaN 或无穷大" }
        require(sourceBandLow <= sourceBandHigh) { "虚拟低音源频段下限不能高于上限" }
        require(mixBandLow <= mixBandHigh) { "虚拟低音混合频段下限不能高于上限" }
    }
}

internal data class TuningConfiguration(
    val speaker: OutputConfiguration,
    val headphone: OutputConfiguration,
)

internal data class DeviceMetadata(
    val model: String,
    val fingerprint: String,
    val profileIds: List<String>,
    val endpointIds: List<String>,
    val tuningNames: List<String>,
)
