package io.github.hyperisland.compose.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioEffectsXmlEngineTest {
    private val sample = """
        <?xml version="1.0" encoding="UTF-8"?>
        <audio_effects_conf version="2.0">
          <libraries>
            <library name="misoundfx" path="libmisoundfx.so"/>
            <library name="dap" path="libswdap.so"/>
            <library name="gamedap" path="libswgamedap.so"/>
          </libraries>
          <effects>
            <effect name="misoundfx" library="misoundfx" uuid="5b8e36a5-144a-4c38-b1d7-0002a5d5c51b"/>
            <effect name="dap" library="dap" uuid="9d4921da-8225-4f29-aefa-39537a04bcaa"/>
            <effect name="gamedap" library="gamedap" uuid="3783c334-d3a0-4d13-874f-0032e5fb80e2"/>
          </effects>
          <!--Audio post processor configurations.
               The post processor configuration is described in a "postprocess" element.
            <postprocess>
              <stream type="music"><apply effect="music_post_proc"/></stream>
            </postprocess>
          -->
        </audio_effects_conf>
    """.trimIndent()

    @Test
    fun readFindsDapByUuidAndReportsNotEnabled() {
        val state = AudioEffectsXmlEngine.read(sample)
        assertTrue(state.supported)
        assertEquals("dap", state.dapEffectName)
        assertFalse(state.globalEnabled)
    }

    @Test
    fun applyAttachesRealEffectNameToAllStreams() {
        val generated = AudioEffectsXmlEngine.apply(sample, enabled = true)
        assertTrue(generated.contains("<postprocess>"))
        listOf("music", "ring", "alarm", "notification", "voice_call").forEach { stream ->
            assertTrue(generated.contains("""<stream type="$stream">"""))
        }
        assertEquals(5, Regex("""<apply effect="dap"/>""").findAll(generated).count())
        assertTrue(AudioEffectsXmlEngine.read(generated).globalEnabled)
        // 原库/effect 声明完整保留
        assertTrue(generated.contains("libswdap.so"))
        assertTrue(generated.contains("9d4921da-8225-4f29-aefa-39537a04bcaa"))
    }

    @Test
    fun disabledReturnsOriginalByteForByte() {
        assertEquals(sample, AudioEffectsXmlEngine.apply(sample, enabled = false))
    }

    @Test
    fun reapplyDoesNotAccumulatePostprocess() {
        val once = AudioEffectsXmlEngine.apply(sample, enabled = true)
        val twice = AudioEffectsXmlEngine.apply(once, enabled = true)
        assertEquals(1, Regex("<postprocess>").findAll(twice).count())
    }

    @Test
    fun deviceWithoutDapReportsUnsupported() {
        val noDap = sample
            .replace("libswdap.so", "libfoo.so")
            .replace("9d4921da-8225-4f29-aefa-39537a04bcaa", "00000000-0000-0000-0000-000000000000")
            .replace("\"dap\"", "\"foo\"")
        val state = AudioEffectsXmlEngine.read(noDap)
        assertFalse(state.supported)
        assertNull(state.dapEffectName)
    }

    @Test
    fun findsLegacyDsEffectNameWithoutUuid() {
        // 某些厂商（如 coolpad 旧配置）DAP effect 叫 "ds"，且 UUID 与标准不同。
        // 验证第 3 级精确名兜底能识别它。
        val legacy = """
            <?xml version="1.0" encoding="UTF-8"?>
            <audio_effects_conf version="1.0">
              <libraries>
                <library name="ds_sw" path="libswdap.so"/>
              </libraries>
              <effects>
                <effect name="ds" library="ds_sw" uuid="6ab06da4-c516-4611-8166-452799218539"/>
              </effects>
            </audio_effects_conf>
        """.trimIndent()
        val state = AudioEffectsXmlEngine.read(legacy)
        assertTrue(state.supported)
        assertEquals("ds", state.dapEffectName)
    }

    @Test
    fun doesNotMistakeGameDapForRealDap() {
        // gamedap 名字里含 dap，但它是游戏音效，绝不能被当成主 DAP。
        val onlyGame = """
            <?xml version="1.0" encoding="UTF-8"?>
            <audio_effects_conf version="1.0">
              <libraries>
                <library name="gamedap" path="libswgamedap.so"/>
              </libraries>
              <effects>
                <effect name="gamedap" library="gamedap" uuid="3783c334-d3a0-4d13-874f-0032e5fb80e2"/>
              </effects>
            </audio_effects_conf>
        """.trimIndent()
        val state = AudioEffectsXmlEngine.read(onlyGame)
        assertFalse(state.supported)
    }
}
