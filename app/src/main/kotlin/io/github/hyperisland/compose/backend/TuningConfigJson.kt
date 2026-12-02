package io.github.hyperisland.compose.backend

import org.json.JSONArray
import org.json.JSONObject

/** 分享文件只保存可调参数；刻意不包含 App、格式、工具或系统版本字段。 */
internal object TuningConfigJson {
    fun export(configuration: TuningConfiguration, device: DeviceMetadata? = null): String {
        val root = JSONObject()
            .put("type", "HyperTune audio parameters")
            .put("speaker_unified", configuration.speakerUnified)
            .put("headphone_unified", configuration.headphoneUnified)
            .put("profiles", JSONArray().apply {
                configuration.profiles.forEach { profile ->
                    put(JSONObject()
                        .put("id", profile.id)
                        .put("name", profile.name)
                        .put("group", profile.group)
                        .put("speaker", writeScene(profile.speaker))
                        .put("headphone", writeScene(profile.headphone)))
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
        check(!root.toString().contains("version", ignoreCase = true))
        return root.toString(2)
    }

    fun import(text: String): TuningConfiguration {
        require(text.length <= 1024 * 1024) { "分享配置超过 1 MiB" }
        val root = JSONObject(text)
        require(root.optString("type") == "HyperTune audio parameters") { "不是 HyperTune 调音配置" }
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
            )
        }
        return TuningConfiguration(
            profiles = profiles,
            speakerTuning = readTuning(root.getJSONObject("speaker_tuning")),
            headphoneTuning = readTuning(root.getJSONObject("headphone_tuning")),
            speakerUnified = root.optBoolean("speaker_unified", false),
            headphoneUnified = root.optBoolean("headphone_unified", false),
        )
    }

    private fun writeScene(scene: SceneParameters): JSONObject {
        val json = JSONObject()
        sceneBooleanFields.forEach { (key, getter) -> json.put(key, getter(scene)) }
        sceneNumberFields.forEach { (key, getter) -> json.put(key, getter(scene)) }
        return json
    }

    private fun readScene(json: JSONObject): SceneParameters {
        fun boolean(key: String): Boolean = json.getBoolean(key)
        fun number(key: String): Double = json.getDouble(key)
        return SceneParameters(
            dialogueEnhancement = boolean("dialogue_enhancement"),
            vocalEnhancement = number("vocal_enhancement"),
            dialogueDucking = number("dialogue_ducking"),
            bassEnhancement = boolean("bass_enhancement"),
            virtualBass = boolean("virtual_bass"),
            surroundEnhancement = boolean("surround_enhancement"),
            surroundStrength = number("surround_strength"),
            virtualSurround = boolean("virtual_surround"),
            volumeBoost = boolean("volume_boost"),
            maxLoudness = number("max_loudness"),
        )
    }

    private fun writeTuning(tuning: TuningParameters): JSONObject {
        val json = JSONObject()
        tuningNumberFields.forEach { (key, getter) -> json.put(key, getter(tuning)) }
        json.put("virtual_bass_mode", tuning.virtualBassMode)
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
        require(bandsJson.length() == 10) { "分享配置必须恰好包含 10 个 EQ 频段" }
        val bands = (0 until bandsJson.length()).map { index ->
            val band = bandsJson.getJSONObject(index)
            EqBandConfiguration(
                frequency = band.getDouble("frequency"),
                gainLeft = band.getDouble("gain_left"),
                gainRight = band.getDouble("gain_right"),
            )
        }
        return TuningParameters(
            bassBoost = number("bass_boost"),
            bassWidth = number("bass_width"),
            bassEnhancerCutoff = number("bass_enhancer_cutoff"),
            bassExtractionCutoff = number("bass_extraction_cutoff"),
            virtualBassGain = number("virtual_bass_gain"),
            harmonic2 = number("harmonic_2"),
            harmonic3 = number("harmonic_3"),
            harmonic4 = number("harmonic_4"),
            harmgainBase = optional("harmgain_base", 0.0),
            harmgain2 = optional("harmgain_2", 0.0),
            harmgain3 = optional("harmgain_3", 0.0),
            harmgain4 = optional("harmgain_4", 0.0),
            rolloffGain = optional("rolloff_gain", 0.0),
            blendLinearGain = optional("blend_linear_gain", 0.0),
            mixFrequencyLow = optional("mix_frequency_low", 20.0),
            mixFrequencyHigh = optional("mix_frequency_high", 680.0),
            sourceBandLow = number("source_band_low"),
            sourceBandHigh = number("source_band_high"),
            mixBandLow = number("mix_band_low"),
            mixBandHigh = number("mix_band_high"),
            virtualBassMode = json.getInt("virtual_bass_mode"),
            frontAngle = number("front_angle"),
            heightAngle = number("height_angle"),
            surroundAngle = number("surround_angle"),
            eqBands = bands,
        )
    }

    private val sceneBooleanFields = listOf<Pair<String, (SceneParameters) -> Boolean>>(
        "dialogue_enhancement" to SceneParameters::dialogueEnhancement,
        "bass_enhancement" to SceneParameters::bassEnhancement,
        "virtual_bass" to SceneParameters::virtualBass,
        "surround_enhancement" to SceneParameters::surroundEnhancement,
        "virtual_surround" to SceneParameters::virtualSurround,
        "volume_boost" to SceneParameters::volumeBoost,
    )

    private val sceneNumberFields = listOf<Pair<String, (SceneParameters) -> Double>>(
        "vocal_enhancement" to SceneParameters::vocalEnhancement,
        "dialogue_ducking" to SceneParameters::dialogueDucking,
        "surround_strength" to SceneParameters::surroundStrength,
        "max_loudness" to SceneParameters::maxLoudness,
    )

    private val tuningNumberFields = listOf<Pair<String, (TuningParameters) -> Double>>(
        "bass_boost" to TuningParameters::bassBoost,
        "bass_width" to TuningParameters::bassWidth,
        "bass_enhancer_cutoff" to TuningParameters::bassEnhancerCutoff,
        "bass_extraction_cutoff" to TuningParameters::bassExtractionCutoff,
        "virtual_bass_gain" to TuningParameters::virtualBassGain,
        "harmonic_2" to TuningParameters::harmonic2,
        "harmonic_3" to TuningParameters::harmonic3,
        "harmonic_4" to TuningParameters::harmonic4,
        "harmgain_base" to TuningParameters::harmgainBase,
        "harmgain_2" to TuningParameters::harmgain2,
        "harmgain_3" to TuningParameters::harmgain3,
        "harmgain_4" to TuningParameters::harmgain4,
        "rolloff_gain" to TuningParameters::rolloffGain,
        "blend_linear_gain" to TuningParameters::blendLinearGain,
        "mix_frequency_low" to TuningParameters::mixFrequencyLow,
        "mix_frequency_high" to TuningParameters::mixFrequencyHigh,
        "source_band_low" to TuningParameters::sourceBandLow,
        "source_band_high" to TuningParameters::sourceBandHigh,
        "mix_band_low" to TuningParameters::mixBandLow,
        "mix_band_high" to TuningParameters::mixBandHigh,
        "front_angle" to TuningParameters::frontAngle,
        "height_angle" to TuningParameters::heightAngle,
        "surround_angle" to TuningParameters::surroundAngle,
    )
}
