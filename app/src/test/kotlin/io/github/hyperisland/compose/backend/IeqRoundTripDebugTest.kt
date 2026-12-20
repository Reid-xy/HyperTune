package io.github.HyperTune.compose.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IeqRoundTripDebugTest {
    private val original = resource()

    @Test
    fun debugNewIeqPresetRoundTrip() {
        val base = DolbyXmlEngine.read(original)
        println("BASE_IEQ_COUNT=${base.ieqPresets.size}")
        println("BASE_IEQ_IDS=${base.ieqPresets.map { it.id }}")
        val newPreset = IeqPresetConfiguration(
            id = "ieq_testuser",
            name = "测试预设",
            bands = defaultEqBands().map { IeqBandConfiguration(it.frequency, 51.0) },
        )
        val config = base.copy(ieqPresets = base.ieqPresets + newPreset)
        val generated = DolbyXmlEngine.apply(original, config)
        println("HAS_PRESET_TAG=${generated.contains("id=\"ieq_testuser\"")}")
        val reread = DolbyXmlEngine.read(generated)
        println("REREAD_IEQ_IDS=${reread.ieqPresets.map { it.id }}")
        assertTrue("新建 preset 应出现在回读结果", reread.ieqPresets.any { it.id == "ieq_testuser" })
        assertEquals(4, reread.ieqPresets.size)
    }

    @Test
    fun supportsNewNumericPresetIdsAndIeqPresetReferences() {
        val newFormat = original
            .replace("<preset id=\"ieq_balanced\" type=\"ieq\">", "<preset id=\"2\" name=\"balanced\" type=\"ieq\">")
            .replace("<preset id=\"ieq_detailed\" type=\"ieq\">", "<preset id=\"1\" name=\"detailed\" type=\"ieq\">")
            .replace("<preset id=\"ieq_warm\" type=\"ieq\">", "<preset id=\"3\" name=\"warm\" type=\"ieq\">")
            .replace("preset=\"ieq_balanced\"", "ieq_preset=\"2\"")
            .replace("preset=\"ieq_detailed\"", "ieq_preset=\"1\"")
            .replace("preset=\"ieq_warm\"", "ieq_preset=\"3\"")
        val base = DolbyXmlEngine.read(newFormat)
        assertTrue(base.ieqNumericIds)
        assertTrue(base.ieqPresets.any { it.id == "2" && it.name == "balanced" })
        assertTrue("原厂 IEQ 频段数量应完整读取", base.ieqPresets.all { it.bands.size == 20 })
        val custom = IeqPresetConfiguration(
            id = "4",
            name = "自定义十段",
            bands = listOf(141, 234, 469, 844, 1300, 2200, 3700, 5800, 9000, 13800)
                .map { IeqBandConfiguration(it.toDouble(), 34.0) },
        )
        val config = base.copy(
            ieqPresets = base.ieqPresets + custom,
            profiles = base.profiles.map { profile ->
                profile.copy(speaker = profile.speaker.copy(ieqPreset = "4"))
            },
        )
        val written = DolbyXmlEngine.apply(newFormat, config)
        val reread = DolbyXmlEngine.read(written)
        assertTrue(reread.ieqPresets.any { it.id == "4" && it.name == "自定义十段" && it.bands.size == 10 })
        assertTrue(reread.profiles.all { it.speaker.ieqPreset == "4" })
        assertTrue(written.contains("<include ieq_preset=\"4\""))
    }

    @Test
    fun readsTheActualBandCountForIeqAndAudioOptimizer() {
        val extended = original
            .replaceFirst(
                "</audio-optimizer-bands>",
                "<band_optimizer frequency=\"25000\" gain_left=\"0\" gain_right=\"0\"/></audio-optimizer-bands>",
            )
        val parsed = DolbyXmlEngine.read(extended)
        assertEquals(20, parsed.ieqPresets.first().bands.size)
        assertEquals(21, parsed.speakerTuning.eqBands.size)
        val written = DolbyXmlEngine.apply(extended, parsed)
        val reread = DolbyXmlEngine.read(written)
        assertEquals(20, reread.ieqPresets.first().bands.size)
        assertEquals(21, reread.speakerTuning.eqBands.size)
    }

    private fun resource(): String = requireNotNull(javaClass.getResource("/dax-default.xml")).readText()

}
