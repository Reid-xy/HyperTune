package io.github.hyperisland.compose.backend

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TuningConfigJsonTest {
    private val configuration = TuningConfiguration(
        speaker = OutputConfiguration(
            dialogueEnhancement = true,
            vocalEnhancement = 9.0,
            bassBoost = 66.0,
            virtualBassMode = 3,
        ),
        headphone = OutputConfiguration(
            virtualBass = true,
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
    fun rejectsForeignOrIncompleteJson() {
        assertThrows(Exception::class.java) { TuningConfigJson.import("{\"type\":\"other\"}") }
        val incomplete = JSONObject(TuningConfigJson.export(configuration))
        incomplete.getJSONObject("speaker").remove("bass_boost")
        assertThrows(Exception::class.java) { TuningConfigJson.import(incomplete.toString()) }
    }
}
