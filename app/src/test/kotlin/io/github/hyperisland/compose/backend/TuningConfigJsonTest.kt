package io.github.hyperisland.compose.backend

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TuningConfigJsonTest {
    private val configuration = TuningConfiguration(
        profiles = listOf(
            ProfileConfiguration(
                id = "0",
                name = "Dynamic",
                group = "default",
                speaker = SceneParameters(
                    dialogueEnhancement = true,
                    vocalEnhancement = 9.0,
                    bassEnhancement = true,
                ),
                headphone = SceneParameters(virtualBass = true),
            ),
            ProfileConfiguration(
                id = "1",
                name = "Movie",
                group = "default",
                speaker = SceneParameters(surroundEnhancement = true, surroundStrength = 30.0),
                headphone = SceneParameters(volumeBoost = true, maxLoudness = 55.0),
            ),
        ),
        speakerTuning = TuningParameters(bassBoost = 66.0, bassWidth = 19.0),
        headphoneTuning = TuningParameters(
            virtualBassMode = 1,
            harmonic2 = -20.0,
            harmonic3 = 10.0,
            eqBands = List(10) { index ->
                EqBandConfiguration(index * 100.0, index.toDouble(), -index.toDouble())
            },
        ),
    )

    @Test
    fun exportsOnlyPortableParametersByDefault() {
        val text = TuningConfigJson.export(configuration)
        assertFalse(text.contains("version", ignoreCase = true))
        assertFalse(JSONObject(text).has("device"))
        assertEquals(configuration, TuningConfigJson.import(text))
    }

    @Test
    fun deviceMetadataIsExplicitOptIn() {
        val metadata = DeviceMetadata(
            model = "Xiaomi Test",
            fingerprint = "test/build",
            profileIds = listOf("0:Dynamic"),
            endpointIds = listOf("0:speaker"),
            tuningNames = listOf("speaker[default@internal_speaker]"),
        )
        val text = TuningConfigJson.export(configuration, metadata)
        val device = JSONObject(text).getJSONObject("device")
        assertEquals("Xiaomi Test", device.getString("model"))
        assertTrue(device.getJSONArray("profile_ids").toString().contains("Dynamic"))
        // 设备信息只用于分享说明，不会反向覆盖导入手机的 XML。
        assertEquals(configuration, TuningConfigJson.import(text))
    }

    @Test
    fun preservesUnifiedFlagsAndVirtualBassFields() {
        val unified = configuration.copy(
            speakerUnified = true,
            headphoneUnified = true,
            speakerTuning = configuration.speakerTuning.copy(
                harmgainBase = 12.0, harmgain2 = -30.0, harmgain3 = 40.0, harmgain4 = 5.0,
                rolloffGain = -20.0, blendLinearGain = 33.0,
                mixFrequencyLow = 60.0, mixFrequencyHigh = 700.0,
            ),
        )
        val restored = TuningConfigJson.import(TuningConfigJson.export(unified))
        assertTrue(restored.speakerUnified)
        assertTrue(restored.headphoneUnified)
        assertEquals(12.0, restored.speakerTuning.harmgainBase, 0.0)
        assertEquals(700.0, restored.speakerTuning.mixFrequencyHigh, 0.0)
    }

    @Test
    fun rejectsForeignOrIncompleteJson() {
        assertThrows(Exception::class.java) { TuningConfigJson.import("{\"type\":\"other\"}") }
        val incomplete = JSONObject(TuningConfigJson.export(configuration))
        incomplete.getJSONObject("speaker_tuning").remove("bass_boost")
        assertThrows(Exception::class.java) { TuningConfigJson.import(incomplete.toString()) }
    }
}
