package io.github.HyperTune.compose.backend

import org.json.JSONArray
import org.json.JSONObject

/** 分享文件只保存可调参数；刻意不包含 App、格式、工具或系统版本字段。 */
internal object TuningConfigJson {
    /** 调音参数结构版本；加载时据此做字段迁移（当前为初始版本 1）。 */
    const val SCHEMA_VERSION = 1

    fun export(configuration: TuningConfiguration, device: DeviceMetadata? = null): String {
        val root = JSONObject()
            .put("type", "HyperTune audio parameters")
            .put("schema_version", SCHEMA_VERSION)
            .put("speaker_unified", configuration.speakerUnified)
            .put("headphone_unified", configuration.headphoneUnified)
            .put("speaker_unified_scene", configuration.speakerUnifiedScene?.let { writeScene(it) } ?: JSONObject.NULL)
            .put("headphone_unified_scene", configuration.headphoneUnifiedScene?.let { writeScene(it) } ?: JSONObject.NULL)
            .put("ieq_presets", JSONArray().apply {
                configuration.ieqPresets.forEach { preset ->
                    put(JSONObject()
                        .put("id", preset.id)
                        .put("name", preset.name)
                        .put("bands", JSONArray().apply {
                            preset.bands.forEach { band ->
                                put(JSONObject()
                                    .put("frequency", band.frequency)
                                    .put("target", band.target)
                                    .put("attributes", JSONObject(band.attributes)))
                            }
                        }))
                }
            })
            .put("ieq_numeric_ids", configuration.ieqNumericIds)
            .put("geq_presets", JSONArray().apply {
                configuration.geqPresets.forEach { preset ->
                    put(JSONObject()
                        .put("id", preset.id)
                        .put("name", preset.name)
                        .put("bands", JSONArray().apply {
                            preset.bands.forEach { band ->
                                put(JSONObject()
                                    .put("frequency", band.frequency)
                                    .put("gain", band.gain)
                                    .put("attributes", JSONObject(band.attributes)))
                            }
                        }))
                }
            })
            .put("profiles", JSONArray().apply {
                configuration.profiles.forEach { profile ->
                    put(JSONObject()
                        .put("id", profile.id)
                        .put("name", profile.name)
                        .put("group", profile.group)
                        .put("speaker", writeScene(profile.speaker))
                        .put("headphone", writeScene(profile.headphone))
                        .put("reverb_suppression", profile.reverbSuppression)
                        .put("reverb_suppression_amount", profile.reverbSuppressionAmount)
                        .put("headphone_reverb_gain", profile.headphoneReverbGain)
                        .put("endpoints", JSONArray(profile.endpoints)))
                }
            })
            .put("speaker_tuning", writeTuning(configuration.speakerTuning))
            .put("headphone_tuning", writeTuning(configuration.headphoneTuning))
        if (device != null) {
            root.put("device", JSONObject()
                .put("model", device.model)
                .put("fingerprint", device.fingerprint)
                .put("profile_ids", JSONArray(device.profileIds))
                .put("endpoint_ids", JSONArray(device.endpointIds))
                .put("tuning_ids", JSONArray(device.tuningNames)))
        }
        return root.toString(2)
    }

    fun import(
        text: String,
        fallbackIeqPresets: List<IeqPresetConfiguration> = emptyList(),
        fallbackIeqNumericIds: Boolean = false,
        fallbackGeqPresets: List<GraphicEqualizerPresetConfiguration> = emptyList(),
    ): TuningConfiguration {
        require(text.length <= 1024 * 1024) { "分享配置超过 1 MiB" }
        val root = JSONObject(text)
        require(root.optString("type") == "HyperTune audio parameters") { "不是 HyperTune 调音配置" }
        // schema 迁移：缺失版本视为旧版（等价 v1）；未来更高版本拒绝，避免用旧代码误读新字段。
        val schema = root.optInt("schema_version", 1)
        require(schema <= SCHEMA_VERSION) { "配置结构版本 $schema 高于当前支持的 $SCHEMA_VERSION，请升级应用" }
        val profilesJson = root.getJSONArray("profiles")
        require(profilesJson.length() > 0) { "分享配置缺少 Profile" }
        val profiles = (0 until profilesJson.length()).map { index ->
            val profile = profilesJson.getJSONObject(index)
            ProfileConfiguration(
                id = profile.getString("id"),
                name = profile.getString("name"),
                group = profile.optString("group"),
                speaker = readScene(profile.getJSONObject("speaker")),
                headphone = readScene(profile.getJSONObject("headphone")),
                reverbSuppression = if (profile.has("reverb_suppression")) profile.getBoolean("reverb_suppression") else false,
                reverbSuppressionAmount = if (profile.has("reverb_suppression_amount")) profile.getDouble("reverb_suppression_amount") else 0.0,
                headphoneReverbGain = if (profile.has("headphone_reverb_gain")) profile.getDouble("headphone_reverb_gain") else 0.0,
                endpoints = profile.optJSONArray("endpoints")?.let { arr ->
                    (0 until arr.length()).map { i -> arr.optString(i) }.filter(String::isNotBlank)
                }?.ifEmpty { listOf("speaker", "headphone") } ?: listOf("speaker", "headphone"),
            )
        }
        val geqPresetsJson = root.optJSONArray("geq_presets")
        val geqPresets = geqPresetsJson?.let { array -> (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val bands = item.optJSONArray("bands") ?: JSONArray()
            GraphicEqualizerPresetConfiguration(
                id = item.getString("id"),
                name = item.optString("name"),
                bands = (0 until bands.length()).map { bandIndex ->
                    val band = bands.getJSONObject(bandIndex)
                    GraphicEqualizerBandConfiguration(
                        band.getDouble("frequency"), band.getDouble("gain"), band.optJSONObject("attributes").toStringMap(),
                    )
                },
            )
        } } ?: emptyList()
        val presetsJson = root.optJSONArray("ieq_presets")
        val presets = presetsJson?.let { array -> (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val bands = item.optJSONArray("bands") ?: JSONArray()
            IeqPresetConfiguration(
                id = item.getString("id"),
                name = item.optString("name"),
                bands = (0 until bands.length()).map { bandIndex ->
                    val band = bands.getJSONObject(bandIndex)
                    IeqBandConfiguration(
                        band.getDouble("frequency"), band.getDouble("target"), band.optJSONObject("attributes").toStringMap(),
                    )
                },
            )
        } } ?: emptyList()
        fun unifiedScene(key: String): SceneParameters? {
            val value = root.opt(key)
            if (value === JSONObject.NULL || value !is JSONObject) return null
            return runCatching { readScene(value) }.getOrNull()
        }
        return TuningConfiguration(
            profiles = profiles,
            speakerTuning = readTuning(root.getJSONObject("speaker_tuning")),
            headphoneTuning = readTuning(root.getJSONObject("headphone_tuning")),
            speakerUnified = root.optBoolean("speaker_unified", false),
            headphoneUnified = root.optBoolean("headphone_unified", false),
            ieqPresets = if (root.has("ieq_presets")) presets else fallbackIeqPresets,
            ieqNumericIds = if (root.has("ieq_numeric_ids")) root.optBoolean("ieq_numeric_ids", false) else fallbackIeqNumericIds,
            geqPresets = if (root.has("geq_presets")) geqPresets else fallbackGeqPresets,
            speakerUnifiedScene = unifiedScene("speaker_unified_scene"),
            headphoneUnifiedScene = unifiedScene("headphone_unified_scene"),
        )
    }

    private fun JSONObject?.toStringMap(): Map<String, String> {
        if (this == null) return emptyMap()
        return keys().asSequence().associateWith { key -> optString(key) }
    }

    private fun writeScene(scene: SceneParameters): JSONObject {
        val json = JSONObject()
        sceneBooleanFields.forEach { (key, getter) -> json.put(key, getter(scene)) }
        sceneNumberFields.forEach { (key, getter) -> json.put(key, getter(scene)) }
        json.put("ieq_preset", scene.ieqPreset)
        return json
    }

    private fun readScene(json: JSONObject): SceneParameters {
        fun boolean(key: String): Boolean = json.getBoolean(key)
        fun number(key: String): Double = json.getDouble(key)
        // 新增字段用 opt 兼容旧分享配置。
        fun optBool(key: String, fallback: Boolean): Boolean = if (json.has(key)) json.getBoolean(key) else fallback
        fun optNum(key: String, fallback: Double): Double = if (json.has(key)) json.getDouble(key) else fallback
        return SceneParameters(
            ieqEnable = optBool("ieq_enable", false),
            ieqAmount = optNum("ieq_amount", 0.0),
            ieqPreset = if (json.has("ieq_preset")) json.getString("ieq_preset") else "",
            dialogueEnhancement = boolean("dialogue_enhancement"),
            vocalEnhancement = number("vocal_enhancement"),
            dialogueDucking = number("dialogue_ducking"),
            bassEnhancement = boolean("bass_enhancement"),
            virtualBass = boolean("virtual_bass"),
            surroundEnhancement = boolean("surround_enhancement"),
            surroundStrength = number("surround_strength"),
            virtualSurround = boolean("virtual_surround"),
            maxLoudness = number("max_loudness"),
            hearingProtectionEnable = optBool("hearing_protection_enable", false),
            hearingProtectionRmsAveraging = optNum("hearing_protection_rms_averaging", 6.0),
            hearingProtectionRmsAttenuation = optNum("hearing_protection_rms_attenuation", -256.0),
            hearingProtectionAttack = optNum("hearing_protection_attack", 900.0),
            hearingProtectionRelease = optNum("hearing_protection_release", 1600.0),
            volumeLevelerEnabled = optBool("volume_leveler_enabled", false),
            volumeLevelerAmount = optNum("volume_leveler_amount", 0.0),
            volumeLevelerInTarget = optNum("volume_leveler_in_target", -256.0),
            volumeLevelerOutTarget = optNum("volume_leveler_out_target", -256.0),
            headtrackingEnabled = optBool("headtracking_enabled", false),
            sourceDistance = optNum("source_distance", 4.0),
            lrAngle = optNum("lr_angle", 45.0),
            virtualizerStartBand = optNum("virtualizer_start_band", 0.0),
            virtualizerStartBin = optNum("virtualizer_start_bin", 0.0),
        )
    }

    private fun writeTuning(tuning: TuningParameters): JSONObject {
        val json = JSONObject()
        tuningNumberFields.forEach { (key, getter) -> json.put(key, getter(tuning)) }
        json.put("virtual_bass_mode", tuning.virtualBassMode)
        json.put("speaker_virtualizer_mode", tuning.speakerVirtualizerMode)
        json.put("bass_extraction_enable", tuning.bassExtractionEnable)
        json.put("harmgains", JSONArray(tuning.harmgains.toDoubleArray()))
        json.put("compressor_tuning", JSONArray(tuning.compressorTuning.toDoubleArray()))
        json.put("hybgains", JSONArray(tuning.hybgains.toDoubleArray()))
        json.put("mix_frequencies", JSONArray(tuning.mixFrequencies.toDoubleArray()))
        json.put("blend_linear_separated", JSONArray(tuning.blendLinearSeparated.toDoubleArray()))
        val sib = tuning.regulator.sibilanceAmounts
        json.put("dynamic_speaker_optimization_amount", tuning.dynamicSpeakerOptimizationAmount)
        json.put("speaker_intervals", JSONArray(tuning.speakerIntervals.toDoubleArray()))
        json.put("mbdrc_full_band_group", JSONArray(tuning.fullMbdrcBandGroup.toDoubleArray()))
        json.put("mbdrc_bass_enable", tuning.bassMbdrcEnable)
        json.put("mbdrc_bass_tuning", JSONArray(tuning.bassMbdrcTuning.toDoubleArray()))
        json.put("mbdrc_mid_treble_enable", tuning.midTrebleMbdrcEnable)
        json.put("mbdrc_mid_treble_tuning", JSONArray(tuning.midTrebleMbdrcTuning.toDoubleArray()))
        json.put("regulator", JSONObject()
            .put("enable", tuning.regulator.regulatorEnable)
            .put("speaker_dist", tuning.regulator.speakerDistEnable)
            .put("sibilance", tuning.regulator.sibilanceSuppressEnable)
            .put("aerophone", tuning.regulator.aerophoneSuppressEnable)
            .put("sib_left", JSONArray(sib.left.toDoubleArray()))
            .put("sib_right", JSONArray(sib.right.toDoubleArray()))
            .put("sib_left_surround", JSONArray(sib.leftSurround.toDoubleArray()))
            .put("sib_right_surround", JSONArray(sib.rightSurround.toDoubleArray()))
            .put("timbre_preservation", tuning.regulator.timbrePreservation)
            .put("distortion_slope", tuning.regulator.distortionSlope)
            .put("stress_amounts", JSONArray(tuning.regulator.stressAmounts.toDoubleArray()))
            .put("aerophone_amounts", JSONArray(tuning.regulator.aerophoneAmounts.toDoubleArray())))
        json.put("audio_optimizer", JSONArray().apply {
            tuning.eqBands.forEach { band ->
                put(JSONObject()
                    .put("frequency", band.frequency)
                    .put("gain_left", band.gainLeft)
                    .put("gain_right", band.gainRight))
            }
        })
        return json
    }

    private fun readTuning(json: JSONObject): TuningParameters {
        fun number(key: String): Double = json.getDouble(key)
        // 新增的虚拟低音地基参数用 optDouble 兼容旧版本配置
        fun optional(key: String, fallback: Double): Double =
            if (json.has(key)) json.getDouble(key) else fallback
        val bandsJson = json.getJSONArray("audio_optimizer")
        val bands = (0 until bandsJson.length()).map { index ->
            val band = bandsJson.getJSONObject(index)
            EqBandConfiguration(
                frequency = band.getDouble("frequency"),
                gainLeft = band.getDouble("gain_left"),
                gainRight = band.getDouble("gain_right"),
            )
        }
        val regJson = json.optJSONObject("regulator")
        fun readSib(key: String): List<Double> {
            val arr = regJson?.optJSONArray(key) ?: return List(SIBILANCE_BAND_COUNT) { 0.0 }
            return List(SIBILANCE_BAND_COUNT) { i ->
                runCatching { arr.optDouble(i, 0.0) }.getOrDefault(0.0)
                    .takeIf(Double::isFinite) ?: 0.0
            }
        }
        fun readArray(key: String, source: JSONObject = json): List<Double> {
            val arr = source.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).map { i ->
                runCatching { arr.optDouble(i, 0.0) }.getOrDefault(0.0)
                    .takeIf(Double::isFinite) ?: 0.0
            }
        }
        fun readArrayIn(key: String, source: JSONObject): List<Double> = readArray(key, source)
        val regulator = RegulatorParameters(
            regulatorEnable = regJson?.optBoolean("enable") ?: false,
            speakerDistEnable = regJson?.optBoolean("speaker_dist") ?: false,
            sibilanceSuppressEnable = regJson?.optBoolean("sibilance") ?: false,
            aerophoneSuppressEnable = regJson?.optBoolean("aerophone") ?: false,
            sibilanceAmounts = SibilanceAmounts(
                left = readSib("sib_left"),
                right = readSib("sib_right"),
                leftSurround = readSib("sib_left_surround"),
                rightSurround = readSib("sib_right_surround"),
            ),
            timbrePreservation = regJson?.optDouble("timbre_preservation", 0.0) ?: 0.0,
            distortionSlope = regJson?.optDouble("distortion_slope", 0.0) ?: 0.0,
            stressAmounts = regJson?.optJSONArray("stress_amounts")?.let { readArrayIn("stress_amounts", regJson) }
                ?: emptyList(),
            aerophoneAmounts = regJson?.optJSONArray("aerophone_amounts")?.let { readArrayIn("aerophone_amounts", regJson) }
                ?: emptyList(),
        )
        // 数组：新版直接读数组；旧版从四个标量 / 两个标量回填。
        val harmgains = json.optJSONArray("harmgains")?.let { readArray("harmgains") }
            ?: listOf(optional("harmgain_base", 0.0), optional("harmgain_2", 0.0),
                optional("harmgain_3", 0.0), optional("harmgain_4", 0.0))
        val mixFrequencies = json.optJSONArray("mix_frequencies")?.let { readArray("mix_frequencies") }
            ?: listOf(optional("mix_frequency_low", 20.0), optional("mix_frequency_high", 680.0))
        return TuningParameters(
            regulator = regulator,
            dynamicSpeakerOptimizationAmount = optional("dynamic_speaker_optimization_amount", 0.0),
            speakerIntervals = json.optJSONArray("speaker_intervals")?.let { readArray("speaker_intervals") }
                ?: emptyList(),
            fullMbdrcBandGroup = json.optJSONArray("mbdrc_full_band_group")?.let { readArray("mbdrc_full_band_group") }
                ?: emptyList(),
            bassMbdrcEnable = json.optBoolean("mbdrc_bass_enable", false),
            bassMbdrcTuning = json.optJSONArray("mbdrc_bass_tuning")?.let { readArray("mbdrc_bass_tuning") }
                ?: emptyList(),
            midTrebleMbdrcEnable = json.optBoolean("mbdrc_mid_treble_enable", false),
            midTrebleMbdrcTuning = json.optJSONArray("mbdrc_mid_treble_tuning")?.let { readArray("mbdrc_mid_treble_tuning") }
                ?: emptyList(),
            bassExtractionEnable = json.optBoolean("bass_extraction_enable", false),
            bassBoost = number("bass_boost"),
            bassWidth = number("bass_width"),
            bassEnhancerCutoff = number("bass_enhancer_cutoff"),
            bassExtractionCutoff = number("bass_extraction_cutoff"),
            virtualBassGain = number("virtual_bass_gain"),
            slopeGain = optional("slope_gain", 0.0),
            harmonic2 = number("harmonic_2"),
            harmonic3 = number("harmonic_3"),
            harmonic4 = number("harmonic_4"),
            harmgains = harmgains,
            compressorTuning = readArray("compressor_tuning"),
            hybgains = readArray("hybgains"),
            mixFrequencies = mixFrequencies,
            blendLinearSeparated = readArray("blend_linear_separated"),
            rolloffGain = optional("rolloff_gain", 0.0),
            blendLinearGain = optional("blend_linear_gain", 0.0),
            sourceBandLow = number("source_band_low"),
            sourceBandHigh = number("source_band_high"),
            mixBandLow = number("mix_band_low"),
            mixBandHigh = number("mix_band_high"),
            virtualBassMode = json.getInt("virtual_bass_mode"),
            // 新增字段用 opt 兼容旧分享配置，缺失时回退到 3。
            speakerVirtualizerMode = if (json.has("speaker_virtualizer_mode")) {
                json.getInt("speaker_virtualizer_mode").coerceIn(0, 4)
            } else 3,
            frontAngle = number("front_angle"),
            heightAngle = number("height_angle"),
            surroundAngle = number("surround_angle"),
            speakerBaseAngle = optional("speaker_base_angle", 0.0),
            rearHeightAngle = optional("rear_height_angle", 0.0),
            rearSurroundAngle = optional("rear_surround_angle", 0.0),
            eqBands = bands,
        )
    }

    private val sceneBooleanFields = listOf<Pair<String, (SceneParameters) -> Boolean>>(
        "ieq_enable" to SceneParameters::ieqEnable,
        "dialogue_enhancement" to SceneParameters::dialogueEnhancement,
        "bass_enhancement" to SceneParameters::bassEnhancement,
        "virtual_bass" to SceneParameters::virtualBass,
        "surround_enhancement" to SceneParameters::surroundEnhancement,
        "virtual_surround" to SceneParameters::virtualSurround,
        "hearing_protection_enable" to SceneParameters::hearingProtectionEnable,
        "volume_leveler_enabled" to SceneParameters::volumeLevelerEnabled,
        "headtracking_enabled" to SceneParameters::headtrackingEnabled,
    )

    private val sceneNumberFields = listOf<Pair<String, (SceneParameters) -> Double>>(
        "ieq_amount" to SceneParameters::ieqAmount,
        "vocal_enhancement" to SceneParameters::vocalEnhancement,
        "dialogue_ducking" to SceneParameters::dialogueDucking,
        "surround_strength" to SceneParameters::surroundStrength,
        "max_loudness" to SceneParameters::maxLoudness,
        "hearing_protection_rms_averaging" to SceneParameters::hearingProtectionRmsAveraging,
        "hearing_protection_rms_attenuation" to SceneParameters::hearingProtectionRmsAttenuation,
        "hearing_protection_attack" to SceneParameters::hearingProtectionAttack,
        "hearing_protection_release" to SceneParameters::hearingProtectionRelease,
        "volume_leveler_amount" to SceneParameters::volumeLevelerAmount,
        "volume_leveler_in_target" to SceneParameters::volumeLevelerInTarget,
        "volume_leveler_out_target" to SceneParameters::volumeLevelerOutTarget,
        "source_distance" to SceneParameters::sourceDistance,
        "lr_angle" to SceneParameters::lrAngle,
        "virtualizer_start_band" to SceneParameters::virtualizerStartBand,
        "virtualizer_start_bin" to SceneParameters::virtualizerStartBin,
    )

    private val tuningNumberFields = listOf<Pair<String, (TuningParameters) -> Double>>(
        "bass_boost" to { it.bassBoost },
        "bass_width" to { it.bassWidth },
        "bass_enhancer_cutoff" to { it.bassEnhancerCutoff },
        "bass_extraction_cutoff" to { it.bassExtractionCutoff },
        "virtual_bass_gain" to { it.virtualBassGain },
        "slope_gain" to { it.slopeGain },
        "harmonic_2" to { it.harmonic2 },
        "harmonic_3" to { it.harmonic3 },
        "harmonic_4" to { it.harmonic4 },
        // 旧 harmgain 四标量 key 用数组前四段回填，兼容旧版本导入器。
        "harmgain_base" to { it.harmgains.getOrNull(0) ?: 0.0 },
        "harmgain_2" to { it.harmgains.getOrNull(1) ?: 0.0 },
        "harmgain_3" to { it.harmgains.getOrNull(2) ?: 0.0 },
        "harmgain_4" to { it.harmgains.getOrNull(3) ?: 0.0 },
        "rolloff_gain" to { it.rolloffGain },
        "blend_linear_gain" to { it.blendLinearGain },
        "mix_frequency_low" to { it.mixFrequencies.getOrNull(0) ?: 20.0 },
        "mix_frequency_high" to { it.mixFrequencies.getOrNull(1) ?: 680.0 },
        "source_band_low" to { it.sourceBandLow },
        "source_band_high" to { it.sourceBandHigh },
        "mix_band_low" to { it.mixBandLow },
        "mix_band_high" to { it.mixBandHigh },
        "front_angle" to { it.frontAngle },
        "height_angle" to { it.heightAngle },
        "surround_angle" to { it.surroundAngle },
        "speaker_base_angle" to { it.speakerBaseAngle },
        "rear_height_angle" to { it.rearHeightAngle },
        "rear_surround_angle" to { it.rearSurroundAngle },
    )
}
