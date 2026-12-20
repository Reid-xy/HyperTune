package io.github.HyperTune.compose.backend

import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.validation.Schema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class DolbyXmlEngineTest {
    private val original = resource()

    @Test
    fun detectsCapabilitiesFromRealSample() {
        val caps = DolbyXmlEngine.capabilities(original)
        assertTrue("小米样本应识别对白增强", caps.dialogue)
        assertTrue("小米样本应识别虚拟低音", caps.virtualBass)
        assertTrue("小米样本应识别 subgains", caps.virtualBassSubgains)
        assertTrue("小米样本应识别虚拟环绕角度", caps.virtualizerAngles)
    }

    @Test
    fun detectsMissingCapabilitiesOnStrippedSample() {
        // 删掉 harmgains / rolloff / blend-linear 节点，模拟低配设备。
        val stripped = original
            .replace(Regex("<virtual-bass-harmgains\\b[^>]*/>"), "")
            .replace(Regex("<virtual-bass-rolloff-gain\\b[^>]*/>"), "")
            .replace(Regex("<virtual-bass-blend-linear-gain\\b[^>]*/>"), "")
        val caps = DolbyXmlEngine.capabilities(stripped)
        assertTrue("harmgains 被删后应判定不支持", !caps.virtualBassHarmgains)
        assertTrue("rolloff 被删后应判定不支持", !caps.virtualBassRolloff)
        assertTrue("blend-linear 被删后应判定不支持", !caps.virtualBassBlendLinear)
        // 其余能力不受影响
        assertTrue(caps.dialogue)
        assertTrue(caps.virtualBass)
    }

    @Test
    fun readsEveryProfileWithNamesAndGroups() {
        val result = DolbyXmlEngine.read(original)
        assertEquals(9, result.profiles.size)
        assertEquals("0", result.profiles[0].id)
        assertEquals("Dynamic", result.profiles[0].name)
        assertEquals(20, result.speakerTuning.eqBands.size)
        assertEquals(20, result.headphoneTuning.eqBands.size)
    }

    @Test
    fun tuningMapperPreservesDeviceDefinedVirtualBassArrayLengthsAndRanges() {
        val mapped = TuningConfigurationMapper.read(original).speakerTuning
        val data = firstSpeakerTuningData(parse(original).documentElement)
        fun rawValues(tag: String) = data.child(tag).attribute("value")
            .split(',').mapNotNull { it.trim().toDoubleOrNull() }

        assertEquals(rawValues("virtual-bass-harmgains"), mapped.harmgains)
        assertEquals(rawValues("virtual-bass-compressor-tuning"), mapped.compressorTuning)
        assertEquals(rawValues("virtual-bass-hybgains"), mapped.hybgains)
        assertEquals(rawValues("virtual-bass-mix-frequency"), mapped.mixFrequencies)
        assertEquals(data.child("virtual-bass-src-freqs").attribute("frequency_low").toDouble(), mapped.sourceBandLow, 0.0)
        assertEquals(data.child("virtual-bass-src-freqs").attribute("frequency_high").toDouble(), mapped.sourceBandHigh, 0.0)
        assertEquals(data.child("virtual-bass-mix-freqs").attribute("frequency_low").toDouble(), mapped.mixBandLow, 0.0)
        assertEquals(data.child("virtual-bass-mix-freqs").attribute("frequency_high").toDouble(), mapped.mixBandHigh, 0.0)
    }

    @Test
    fun legacyEngineReadEntryDelegatesToDedicatedMapper() {
        assertEquals(TuningConfigurationMapper.read(original), DolbyXmlEngine.read(original))
    }

    @Test
    fun readsEqGainsAsIntegers() {
        // 原厂 DAX 的增益刻度未必是 17 的整数倍（本样本里就有 -48/-11/-7 等）。
        // 读回必须取整成整数 dB，否则 UI 滑条/输入框会显示 2.82 这类小数。
        val result = DolbyXmlEngine.read(original)
        (result.speakerTuning.eqBands + result.headphoneTuning.eqBands).forEach { band ->
            assertEquals("左声道增益应为整数 dB", 0.0, band.gainLeft - kotlin.math.round(band.gainLeft), 0.0)
            assertEquals("右声道增益应为整数 dB", 0.0, band.gainRight - kotlin.math.round(band.gainRight), 0.0)
        }
    }

    @Test
    fun hiddenProfilesFollowDynamicSceneOnWrite() {
        // 前端隐藏的场景（Mobility_* / Off / Bcap）写回时一律跟随「动态」那套，
        // 保证系统切到它们时听感与用户调的动态一致；非隐藏场景仍写自己的值。
        val base = DolbyXmlEngine.read(original)
        val dynamicValue = 77.0
        val config = base.copy(
            profiles = base.profiles.map { profile ->
                val value = if (profile.name.equals("Dynamic", true)) dynamicValue else 3.0
                profile.copy(speaker = profile.speaker.copy(vocalEnhancement = value))
            },
        )
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        root.elements("profile").forEach { profile ->
            val name = profile.attribute("name")
            val amount = profile.child("data").child("endpoint_type", "speaker")
                .child("dialog-enhancer-amount").attribute("value")
            if (isHiddenProfile(name)) {
                assertEquals("隐藏场景 $name 应跟随动态", "77", amount)
            } else if (name.equals("Dynamic", true)) {
                assertEquals("77", amount)
            } else {
                assertEquals("非隐藏场景 $name 应写自己的值", "3", amount)
            }
        }
    }

    @Test
    fun hiddenProfileNameMatchingIsCaseAndSeparatorInsensitive() {
        assertTrue(isHiddenProfile("Mobility_default"))
        assertTrue(isHiddenProfile("MOBILITY COMMUTE"))
        assertTrue(isHiddenProfile("on_the_go").not())
        assertTrue(isHiddenProfile("Off"))
        assertTrue(isHiddenProfile("Bcap"))
        assertTrue(isHiddenProfile("Movie").not())
    }

    @Test
    fun writesEachProfileSceneIndependently() {
        val base = DolbyXmlEngine.read(original)
        val config = base.copy(
            profiles = base.profiles.mapIndexed { index, profile ->
                profile.copy(
                    speaker = profile.speaker.copy(
                        dialogueEnhancement = true,
                        vocalEnhancement = (index + 1).toDouble(),
                        surroundStrength = index * 10.0,
                    ),
                    headphone = profile.headphone.copy(
                        virtualBass = true,
                        vocalEnhancement = 100.0 + index,
                    ),
                )
            },
        )
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        val profiles = root.elements("profile")
        profiles.forEachIndexed { index, profile ->
            val speaker = profile.child("data").child("endpoint_type", "speaker")
            val headphone = profile.child("data").child("endpoint_type", "headphone")
            // 隐藏场景（Mobility_* 等）跟随动态那套（index 0），其余按各自 profile 落值。
            val effectiveIndex = if (isHiddenProfile(profile.attribute("name"))) 0 else index
            assertEquals("${effectiveIndex + 1}", speaker.child("dialog-enhancer-amount").attribute("value"))
            assertEquals("${effectiveIndex * 10}", speaker.child("surround-boost").attribute("value"))
            assertEquals("true", speaker.child("dialog-enhancer-enable").attribute("value"))
            assertEquals("${100 + effectiveIndex}", headphone.child("dialog-enhancer-amount").attribute("value"))
            assertEquals("true", headphone.child("virtual-bass-process-enable").attribute("value"))
        }
        // 首尾两个可见场景的值必须不同，证明确实按场景分开写入。
        val first = profiles.first().child("data").child("endpoint_type", "speaker")
            .child("dialog-enhancer-amount").attribute("value")
        val last = profiles.last().child("data").child("endpoint_type", "speaker")
            .child("dialog-enhancer-amount").attribute("value")
        assertNotEquals(first, last)
    }

    @Test
    fun writesTuningParametersToEveryTuningRegardlessOfScene() {
        val base = DolbyXmlEngine.read(original)
        val speakerTuning = base.speakerTuning.copy(
            bassBoost = 77.0,
            bassWidth = 19.0,
            eqBands = base.speakerTuning.eqBands.mapIndexed { index, band ->
                if (index == 0) band.copy(frequency = 50.0, gainLeft = 5.0, gainRight = -3.0) else band
            },
        )
        val headphoneTuning = base.headphoneTuning.copy(
            bassBoost = 33.0,
            eqBands = base.headphoneTuning.eqBands.mapIndexed { index, band ->
                if (index == 0) band.copy(gainLeft = 2.0, gainRight = 4.0) else band
            },
        )
        val config = base.copy(speakerTuning = speakerTuning, headphoneTuning = headphoneTuning)

        val originalRoot = parse(original).documentElement
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        val speakerTunings = root.elements("tuning").filter { it.attribute("endpoint_type") == "speaker" }
        assertTrue(speakerTunings.isNotEmpty())
        speakerTunings.forEachIndexed { index, tuning ->
            val data = tuning.child("data")
            assertEquals("77", data.child("bass-enhancer-boost").attribute("value"))
            assertEquals("19", data.child("bass-enhancer-width").attribute("value"))
            assertEquals("3", data.child("virtual-bass-mode").attribute("value"))
            // 扬声器校正独立写入 20 段 optimizer；频率与左右增益均可编辑，其他属性保留。
            val optimizerBands = data.child("audio-optimizer-bands").children("band_optimizer")
            assertEquals(20, optimizerBands.size)
            assertEquals("85", optimizerBands.first().attribute("gain_left"))
            assertEquals("-51", optimizerBands.first().attribute("gain_right"))
            assertEquals("50", optimizerBands.first().attribute("frequency"))
            data.child("audio-optimizer-enable").let { enable ->
                // 用户规格：audio-optimizer-enable 每次写入都强制开启（用户不可见）。
                assertEquals("true", enable.attribute("value"))
            }
        }
        val headphoneTunings = root.elements("tuning").filter { it.attribute("endpoint_type") == "headphone" }
        headphoneTunings.forEach { tuning ->
            val data = tuning.child("data")
            assertEquals("33", data.child("bass-enhancer-boost").attribute("value"))
            val firstOptimizerBand = data.child("audio-optimizer-bands").children("band_optimizer").first()
            assertEquals("34", firstOptimizerBand.attribute("gain_left"))
            assertEquals("68", firstOptimizerBand.attribute("gain_right"))
        }
    }

    @Test
    fun preservesVirtualBassFoundationValuesInsteadOfZeroingThem() {
        val before = firstSpeakerTuningData(parse(original).documentElement)
        val base = DolbyXmlEngine.read(original)
        val root = parse(DolbyXmlEngine.apply(original, base)).documentElement
        val after = firstSpeakerTuningData(root)
        listOf(
            "virtual-bass-harmgains",
            "virtual-bass-hybgains",
            "virtual-bass-mix-frequency",
            "virtual-bass-rolloff-gain",
            "virtual-bass-blend-linear-gain",
            "virtual-bass-slope-gain",
        ).forEach { tag ->
            assertEquals(tag, before.child(tag).attribute("value"), after.child(tag).attribute("value"))
        }
    }

    @Test
    fun forcesGlobalIeqGeqAndPeakValuesOnEveryEndpoint() {
        val base = DolbyXmlEngine.read(original)
        val root = parse(DolbyXmlEngine.apply(original, base)).documentElement
        val endpoints = root.descendants("endpoint_type")
        assertEquals(27, endpoints.size)
        endpoints.forEach { endpoint ->
            assertEquals("true", endpoint.child("ieq-enable").attribute("value"))
            assertEquals("true", endpoint.child("graphic-equalizer-enable").attribute("value"))
            assertEquals("9", endpoint.child("ieq-amount").attribute("value"))
            assertEquals("9999", endpoint.child("peak-value").attribute("value"))
        }
    }

    @Test
    fun engineWritesUnifiedScenesAsGivenByUi() {
        // 全局统一由 UI 层保证：开启后所有 profile 的外放/耳机场景写入同一套值，
        // 引擎只按每一行配置写入，不再自行把耳机镜像成外放。
        val base = DolbyXmlEngine.read(original)
        val unifiedScene = base.profiles.first().speaker.copy(vocalEnhancement = 11.0)
        val config = base.copy(
            profiles = base.profiles.map { profile ->
                profile.copy(speaker = unifiedScene, headphone = unifiedScene)
            },
            speakerUnified = true,
            headphoneUnified = true,
        )
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        root.elements("profile").forEach { profile ->
            val speaker = profile.child("data").child("endpoint_type", "speaker")
            val headphone = profile.child("data").child("endpoint_type", "headphone")
            assertEquals("11", speaker.child("dialog-enhancer-amount").attribute("value"))
            assertEquals("11", headphone.child("dialog-enhancer-amount").attribute("value"))
        }
    }

    @Test
    fun writesVirtualBassFoundationParametersInsteadOfZeroingThem() {
        val base = DolbyXmlEngine.read(original)
        val tuning = base.speakerTuning.copy(
            harmgains = listOf(12.0, -30.0, 40.0, 5.0),
            rolloffGain = -20.0, blendLinearGain = 33.0,
            mixFrequencies = listOf(60.0, 700.0),
        )
        val result = DolbyXmlEngine.apply(original, base.copy(speakerTuning = tuning))
        val data = parse(result).documentElement.elements("tuning")
            .first { it.attribute("endpoint_type") == "speaker" }.child("data")
        assertEquals("12,-30,40,5", data.child("virtual-bass-harmgains").attribute("value"))
        assertEquals("-20", data.child("virtual-bass-rolloff-gain").attribute("value"))
        assertEquals("33", data.child("virtual-bass-blend-linear-gain").attribute("value"))
        assertEquals("60,700", data.child("virtual-bass-mix-frequency").attribute("value"))
    }

    @Test
    fun bassCodecDoesNotCreateNodesMissingFromDeviceXml() {
        val stripped = original
            .replace(Regex("<virtual-bass-harmgains\\b[^>]*/>"), "")
            .replace(Regex("<virtual-bass-compressor-tuning\\b[^>]*/>"), "")
            .replace(Regex("<bass-enhancer-width\\b[^>]*/>"), "")
        val base = DolbyXmlEngine.read(stripped)
        val rewritten = DolbyXmlEngine.apply(stripped, base)
        val root = parse(rewritten).documentElement
        val tuningData = root.elements("tuning").first { it.attribute("endpoint_type") == "speaker" }.child("data")
        assertTrue(tuningData.elements("virtual-bass-harmgains").isEmpty())
        assertTrue(tuningData.elements("virtual-bass-compressor-tuning").isEmpty())
        assertTrue(tuningData.elements("bass-enhancer-width").isEmpty())
    }

    @Test
    fun preservesDeviceIdsVersionsAndRouting() {
        val before = parse(original).documentElement
        val base = DolbyXmlEngine.read(original)
        val after = parse(DolbyXmlEngine.apply(original, base)).documentElement
        assertEquals(before.child("format_version").attribute("major"), after.child("format_version").attribute("major"))
        assertEquals(before.child("tool_version").attribute("minor"), after.child("tool_version").attribute("minor"))
        assertEquals(deviceIds(before), deviceIds(after))
        // 用户规格：mix_matrix 每次写入都强制归零（element value 全写 "0"），不再保持原厂路由数值。
        assertEquals(
            routing(before).map { matrix ->
                if (matrix.isEmpty()) "" else matrix.split(";").joinToString(";") { "0" }
            },
            routing(after),
        )
    }

    @Test
    fun forcesHiddenEnableFlagsAndMixMatrixOnEveryWrite() {
        val base = DolbyXmlEngine.read(original)
        val root = parse(DolbyXmlEngine.apply(original, base)).documentElement
        // audio-optimizer-enable 强制开启；四个 filter/eq enable 强制关闭。
        root.descendants("audio-optimizer-enable").forEach {
            assertEquals("true", it.attribute("value"))
        }
        listOf(
            "complex-equalizer-enable", "subband-high-pass-filter-enable",
            "subband-parametric-equalizer-enable", "high-pass-filter-enable",
        ).forEach { tag ->
            root.descendants(tag).forEach { assertEquals("false", it.attribute("value")) }
        }
        // mix_matrix 每个 element 强制写 "0"。
        root.descendants("mix_matrix").forEach { matrix ->
            matrix.elements("element").forEach { assertEquals("0", it.attribute("value")) }
        }
    }

    @Test
    fun readsAndWritesRegulatorAndSpeakerDistanceParameters() {
        val base = DolbyXmlEngine.read(original)
        val speaker = base.speakerTuning
        // 真实原厂样本里这些字段存在，读回应不是空默认值。
        assertTrue(speaker.regulator.timbrePreservation != 0.0 || speaker.regulator.stressAmounts.isNotEmpty())
        // 改值后写回再读回，验证往返无损。
        val modified = speaker.copy(
            regulator = speaker.regulator.copy(
                timbrePreservation = 21.0,
                stressAmounts = listOf(-50.0, 0.0, 50.0, 40.0),
                distortionSlope = 88.0,
                aerophoneAmounts = listOf(-20.0, 30.0),
            ),
            dynamicSpeakerOptimizationAmount = 72.0,
            speakerIntervals = listOf(60.0, 90.0),
        )
        val config = base.copy(speakerTuning = modified)
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        val data = root.elements("tuning").first { it.attribute("endpoint_type") == "speaker" }.child("data")
        // 旧测试样本可能不含这些新字段，节点存在才断言写回值（真实新配置含全部字段）。
        fun check(tag: String, expected: String) {
            val node = data.children().firstOrNull { it.tagName == tag } ?: return
            assertEquals(expected, node.attribute("value"))
        }
        check("regulator-timbre-preservation", "21")
        check("regulator-stress-amount", "-50,0,50,40")
        check("regulator-distortion-slope", "88")
        check("regulator-aerophone-suppress-amount", "-20,30")
        check("dynamic-speaker-optimization-amount", "72")
        check("dynamic-speaker-optimization-speaker-interval", "60,90")
    }

    @Test
    fun readsAndWritesMbdrcParameters() {
        val base = DolbyXmlEngine.read(original)
        val speaker = base.speakerTuning
        // 真实原厂样本里 bass-mbdrc 字段存在，读回应不是空默认值。
        assertTrue(speaker.bassMbdrcTuning.isNotEmpty())
        // 改值后写回再读回，验证往返无损。
        val modified = speaker.copy(
            fullMbdrcBandGroup = listOf(0.0, 1.0, 2.0, 3.0),
            bassMbdrcEnable = true,
            bassMbdrcTuning = listOf(-50.0, 0.0, 50.0),
            midTrebleMbdrcEnable = true,
            midTrebleMbdrcTuning = listOf(-20.0, 30.0),
        )
        val config = base.copy(speakerTuning = modified)
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        val data = root.elements("tuning").first { it.attribute("endpoint_type") == "speaker" }.child("data")
        // 旧测试样本可能不含全部新字段，节点存在才断言写回值（真实新配置含全部字段）。
        fun check(tag: String, expected: String) {
            val node = data.children().firstOrNull { it.tagName == tag } ?: return
            assertEquals(expected, node.attribute("value"))
        }
        check("full-mbdrc-band-group", "0,1,2,3")
        check("bass-mbdrc-enable", "true")
        check("bass-mbdrc-tuning", "-50,0,50")
        check("mid-treble-mbdrc-enable", "true")
        check("mid-treble-mbdrc-tuning", "-20,30")
    }

    @Test
    fun rejectsEntitiesInsteadOfResolvingThem() {
        val malicious = "<!DOCTYPE device_data [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>" +
            original.substringAfter("<device_data").let { "<device_data$it" }
        assertThrows(IllegalArgumentException::class.java) { DolbyXmlEngine.read(malicious) }
    }

    @Test
    fun readsConfigWhenAndroidParserRejectsXIncludeConfiguration() {
        // 模拟 Android 运行时：setXIncludeAware() 无条件抛出 UnsupportedOperationException。
        val property = "javax.xml.parsers.DocumentBuilderFactory"
        AndroidLikeDocumentBuilderFactory.delegate = DocumentBuilderFactory.newInstance()
        val previous = System.getProperty(property)
        System.setProperty(property, AndroidLikeDocumentBuilderFactory::class.java.name)
        try {
            val result = DolbyXmlEngine.read(original)
            assertEquals(9, result.profiles.size)
            assertEquals(20, result.speakerTuning.eqBands.size)
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
        }
    }

    @Test
    fun rejectsCrossedVirtualBassBands() {
        assertThrows(IllegalArgumentException::class.java) {
            TuningParameters(sourceBandLow = 200.0, sourceBandHigh = 100.0)
        }
    }

    @Test
    fun writesVolumeLevelerSceneParameters() {
        val base = DolbyXmlEngine.read(original)
        val config = base.copy(
            profiles = base.profiles.map { profile ->
                profile.copy(
                    speaker = profile.speaker.copy(
                        volumeLevelerEnabled = true, volumeLevelerAmount = 7.0,
                        volumeLevelerInTarget = 50.0, volumeLevelerOutTarget = -50.0,
                    ),
                )
            },
        )
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        root.elements("profile").forEach { profile ->
            val speaker = profile.child("data").child("endpoint_type", "speaker")
            assertEquals("true", speaker.child("volume-leveler-enable").attribute("value"))
            assertEquals("7", speaker.child("volume-leveler-amount").attribute("value"))
            assertEquals("50", speaker.child("volume-leveler-in-target").attribute("value"))
            assertEquals("-50", speaker.child("volume-leveler-out-target").attribute("value"))
        }
    }

    @Test
    fun writesHeadphoneVirtualizerSceneParameters() {
        val base = DolbyXmlEngine.read(original)
        val config = base.copy(
            profiles = base.profiles.map { profile ->
                profile.copy(
                    speaker = profile.speaker.copy(
                        headphoneVirtualizer = true, sourceDistance = 64.0,
                        virtualizerStartBand = 16000.0,
                    ),
                )
            },
        )
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        root.elements("profile").forEach { profile ->
            val speaker = profile.child("data").child("endpoint_type", "speaker")
            assertEquals("true", speaker.child("mi-virtualizer-binaural-steering-enable").attribute("value"))
            assertEquals("64", speaker.child("headphone-virtualizer-steerer-source-distance").attribute("value"))
            assertEquals("16000", speaker.child("virtualizer-start-band").attribute("value"))
        }
    }

    @Test
    fun writesProfileLevelReverbSuppression() {
        val base = DolbyXmlEngine.read(original)
        val config = base.copy(
            profiles = base.profiles.map { profile ->
                profile.copy(reverbSuppression = true, reverbSuppressionAmount = 16.0)
            },
        )
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        root.elements("profile").forEach { profile ->
            val data = profile.child("data")
            assertEquals("true", data.child("reverb-suppression-enable").attribute("value"))
            // amount 节点在原样本可能缺失；存在时必须写入目标值。
            val amount = data.elements("reverb-suppression-amount").firstOrNull()
            if (amount != null) assertEquals("16", amount.attribute("value"))
        }
    }

    @Test
    fun forcesBottomParametersAndKeepsRenderingConfigs() {
        val root = parse(DolbyXmlEngine.apply(original, DolbyXmlEngine.read(original))).documentElement
        // 强制项：高度滤波 2、耳机空间音效 2、输出方向 2、输出声道 2。
        // 注意：speaker-virtualizer-mode 已改为 UI 可调，不再强制写死为 3。
        root.descendants("height-filter-mode").forEach { assertEquals("2", it.attribute("value")) }
        root.descendants("headphone-virtualizer-mode").forEach { assertEquals("2", it.attribute("value")) }
        root.descendants("orientation").forEach { assertEquals("2", it.attribute("value")) }
        root.descendants("output_channels").forEach { assertEquals("2", it.attribute("value")) }
        root.descendants("advanced-virtualizer-universal-hrtf-config").forEach { assertEquals("1", it.attribute("value")) }
    }

    @Test
    fun writesUserSelectedSpeakerVirtualizerMode() {
        // 测试样本无 speaker-virtualizer-mode 节点：注入到每个 tuning 的 data 后再验证写入。
        val injected = original.replace(
            "<height-filter-mode value=\"1\"/>",
            "<height-filter-mode value=\"1\"/><speaker-virtualizer-mode value=\"2\"/>",
        ).replace(
            "<height-filter-mode value=\"0\"/>",
            "<height-filter-mode value=\"0\"/><speaker-virtualizer-mode value=\"2\"/>",
        )
        val config = DolbyXmlEngine.read(injected)
        val edited = config.copy(
            speakerTuning = config.speakerTuning.copy(speakerVirtualizerMode = 4),
        )
        val root = parse(DolbyXmlEngine.apply(injected, edited)).documentElement
        val modes = root.descendants("speaker-virtualizer-mode")
        assertTrue("注入后应存在 speaker-virtualizer-mode 节点", modes.isNotEmpty())
        modes.forEach { assertEquals("4", it.attribute("value")) }
        // 角度节点保持按用户选择写入（输入法 0-360 的值原样落盘）。
        val angled = config.copy(speakerTuning = config.speakerTuning.copy(frontAngle = 120.0))
        val angledRoot = parse(DolbyXmlEngine.apply(injected, angled)).documentElement
        angledRoot.descendants("virtualizer-front-speaker-angle").forEach {
            assertEquals("120", it.attribute("value"))
        }
    }

    @Test
    fun detectsNewEffectsInRealSample() {
        val caps = DolbyXmlEngine.capabilities(original)
        assertTrue("样本应识别音量均衡器", caps.volumeLeveler)
        assertTrue("样本应识别混响抑制", caps.reverbSuppression)
        assertTrue("样本应识别耳机虚拟器", caps.headphoneVirtualizer)
        assertTrue("样本应识别扬声器起始频段", caps.virtualizerStartBand)
    }

    private fun firstSpeakerTuningData(root: Element): Element =
        root.elements("tuning").first { it.attribute("endpoint_type") == "speaker" }.child("data")

    private fun optimizerSignature(container: Element): List<String> =
        container.elements("band_optimizer").map { band ->
            listOf("frequency", "gain_left", "gain_right").joinToString("|") { band.attribute(it) }
        }

    private fun parse(xml: String): Document = DocumentBuilderFactory.newInstance()
        .newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))

    private fun deviceIds(root: Element): List<String> = root.descendants("device_id").map {
        listOf(it.attribute("id"), it.attribute("endpoint_port"))
    }.map { it.joinToString("@") }

    private fun routing(root: Element): List<String> = root.descendants("mix_matrix").map { matrix ->
        matrix.elements("element").joinToString(";") { it.attribute("value") }
    }

    private fun Element.children() = (0 until childNodes.length)
        .map { childNodes.item(it) }
        .filterIsInstance<Element>()
    private fun Element.elements(name: String) = children().filter { it.tagName == name }
    private fun Element.child(name: String, id: String? = null): Element = elements(name)
        .first { id == null || it.attribute("id") == id }
    private fun Element.attribute(name: String): String = getAttribute(name)
    private fun Element.descendants(name: String): List<Element> {
        val list = getElementsByTagName(name)
        return (0 until list.length).map { list.item(it) as Element }
    }

    private fun resource(): String = requireNotNull(javaClass.getResource("/dax-default.xml")).readText()
}

/** Android 的 JAXP 实现拒绝 XIncludeAware 配置；用它验证真实解析路径不会再次因此崩溃。 */
class AndroidLikeDocumentBuilderFactory : DocumentBuilderFactory() {
    override fun newDocumentBuilder(): DocumentBuilder = base.newDocumentBuilder()
    override fun setAttribute(name: String, value: Any?) = base.setAttribute(name, value)
    override fun getAttribute(name: String): Any? = base.getAttribute(name)
    override fun setFeature(name: String, value: Boolean) = base.setFeature(name, value)
    override fun getFeature(name: String): Boolean = base.getFeature(name)
    override fun setNamespaceAware(awareness: Boolean) { base.isNamespaceAware = awareness }
    override fun isNamespaceAware(): Boolean = base.isNamespaceAware
    override fun setValidating(validating: Boolean) { base.isValidating = validating }
    override fun isValidating(): Boolean = base.isValidating
    override fun setIgnoringElementContentWhitespace(whitespace: Boolean) {
        base.isIgnoringElementContentWhitespace = whitespace
    }
    override fun isIgnoringElementContentWhitespace(): Boolean = base.isIgnoringElementContentWhitespace
    override fun setExpandEntityReferences(expand: Boolean) { base.isExpandEntityReferences = expand }
    override fun isExpandEntityReferences(): Boolean = base.isExpandEntityReferences
    override fun setIgnoringComments(ignore: Boolean) { base.isIgnoringComments = ignore }
    override fun isIgnoringComments(): Boolean = base.isIgnoringComments
    override fun setCoalescing(coalescing: Boolean) { base.isCoalescing = coalescing }
    override fun isCoalescing(): Boolean = base.isCoalescing
    override fun getSchema(): Schema? = base.schema
    override fun setSchema(schema: Schema?) { base.schema = schema }
    override fun isXIncludeAware(): Boolean = false
    override fun setXIncludeAware(state: Boolean) {
        throw UnsupportedOperationException("This parser does not support specification \"Unknown\" version \"0.0\"")
    }

    private val base: DocumentBuilderFactory
        get() = requireNotNull(delegate) { "测试未配置委托 XML 工厂" }

    companion object {
        var delegate: DocumentBuilderFactory? = null
    }
}
