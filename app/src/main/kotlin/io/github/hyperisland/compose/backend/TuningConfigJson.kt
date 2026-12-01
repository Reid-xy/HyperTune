package io.github.hyperisland.compose.backend

import org.json.JSONArray
import org.json.JSONObject

/** 分享文件只保存可调参数；刻意不包含 App、格式、工具或系统版本字段。 */
internal object TuningConfigJson {
    fun export(configuration: TuningConfiguration, device: DeviceMetadata? = null): String {
        val root = JSONObject()
            .put("type", "HyperTune audio parameters")
            .put("speaker", writeOutput(configuration.speaker))
            .put("headphone", writeOutput(configuration.headphone))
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
        return TuningConfiguration(
            speaker = readOutput(root.getJSONObject("speaker")),
            headphone = readOutput(root.getJSONObject("headphone")),
        )
    }

    private fun writeOutput(output: OutputConfiguration): JSONObject {
        val json = JSONObject()
        booleanFields.forEach { (key, getter) -> json.put(key, getter(output)) }
        numberFields.forEach { (key, getter) -> json.put(key, getter(output)) }
        json.put("virtual_bass_mode", output.virtualBassMode)
        json.put("audio_optimizer", JSONArray().apply {
            output.eqBands.forEach { band ->
                put(JSONObject()
                    .put("frequency", band.frequency)
                    .put("gain_left", band.gainLeft)
                    .put("gain_right", band.gainRight))
            }
        })
        return json
    }

    private fun readOutput(json: JSONObject): OutputConfiguration {
        val values = mutableMapOf<String, Any>()
        booleanFields.forEach { (key, _) -> values[key] = json.getBoolean(key) }
        numberFields.forEach { (key, _) -> values[key] = json.getDouble(key) }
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
        fun boolean(key: String): Boolean = values.getValue(key) as Boolean
        fun number(key: String): Double = values.getValue(key) as Double
        return OutputConfiguration(
            dialogueEnhancement = boolean("dialogue_enhancement"),
            vocalEnhancement = number("vocal_enhancement"),
            dialogueDucking = number("dialogue_ducking"),
            bassEnhancement = boolean("bass_enhancement"),
            bassBoost = number("bass_boost"),
            bassWidth = number("bass_width"),
            bassEnhancerCutoff = number("bass_enhancer_cutoff"),
            bassExtractionCutoff = number("bass_extraction_cutoff"),
            virtualBass = boolean("virtual_bass"),
            virtualBassGain = number("virtual_bass_gain"),
            harmonic2 = number("harmonic_2"),
            harmonic3 = number("harmonic_3"),
            harmonic4 = number("harmonic_4"),
            sourceBandLow = number("source_band_low"),
            sourceBandHigh = number("source_band_high"),
            mixBandLow = number("mix_band_low"),
            mixBandHigh = number("mix_band_high"),
            virtualBassMode = json.getInt("virtual_bass_mode"),
            surroundEnhancement = boolean("surround_enhancement"),
            surroundStrength = number("surround_strength"),
            virtualSurround = boolean("virtual_surround"),
            frontAngle = number("front_angle"),
            heightAngle = number("height_angle"),
            surroundAngle = number("surround_angle"),
            volumeBoost = boolean("volume_boost"),
            maxLoudness = number("max_loudness"),
            eqBands = bands,
        )
    }

    private val booleanFields = listOf<Pair<String, (OutputConfiguration) -> Boolean>>(
        "dialogue_enhancement" to OutputConfiguration::dialogueEnhancement,
        "bass_enhancement" to OutputConfiguration::bassEnhancement,
        "virtual_bass" to OutputConfiguration::virtualBass,
        "surround_enhancement" to OutputConfiguration::surroundEnhancement,
        "virtual_surround" to OutputConfiguration::virtualSurround,
        "volume_boost" to OutputConfiguration::volumeBoost,
    )

    private val numberFields = listOf<Pair<String, (OutputConfiguration) -> Double>>(
        "vocal_enhancement" to OutputConfiguration::vocalEnhancement,
        "dialogue_ducking" to OutputConfiguration::dialogueDucking,
        "bass_boost" to OutputConfiguration::bassBoost,
        "bass_width" to OutputConfiguration::bassWidth,
        "bass_enhancer_cutoff" to OutputConfiguration::bassEnhancerCutoff,
        "bass_extraction_cutoff" to OutputConfiguration::bassExtractionCutoff,
        "virtual_bass_gain" to OutputConfiguration::virtualBassGain,
        "harmonic_2" to OutputConfiguration::harmonic2,
        "harmonic_3" to OutputConfiguration::harmonic3,
        "harmonic_4" to OutputConfiguration::harmonic4,
        "source_band_low" to OutputConfiguration::sourceBandLow,
        "source_band_high" to OutputConfiguration::sourceBandHigh,
        "mix_band_low" to OutputConfiguration::mixBandLow,
        "mix_band_high" to OutputConfiguration::mixBandHigh,
        "surround_strength" to OutputConfiguration::surroundStrength,
        "front_angle" to OutputConfiguration::frontAngle,
        "height_angle" to OutputConfiguration::heightAngle,
        "surround_angle" to OutputConfiguration::surroundAngle,
        "max_loudness" to OutputConfiguration::maxLoudness,
    )
}
