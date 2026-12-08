package io.github.HyperTune.compose.backend

import kotlin.math.round
import org.w3c.dom.Element

/**
 * XML 节点到领域调音模型的映射层。
 * 只读取实际存在的节点；动态数组长度跟随 XML，不创建或补齐 XML 节点。
 * 缺失标量的默认值与旧引擎保持一致，以保证既有配置迁移兼容。
 */
internal object TuningConfigurationMapper {
    private const val EQ_DB_TO_SCALE = 17.0

    fun read(xml: String): TuningConfiguration {
        val document = DolbyXmlParser.parse(xml)
        val root = document.documentElement
        require(root.tagName == "device_data") { "不是有效的 DAX device_data 配置" }
        val xmlProfiles = root.children("profile")
        require(xmlProfiles.isNotEmpty()) { "XML 中没有 Profile" }
        val tunings = root.children("tuning")
        // 读取完整 IEQ 预设定义，频段数量完全跟随 XML，不截断、不补齐。
        val ieqPresets = root.children("preset")
            .filter { it.attr("type").equals("ieq", ignoreCase = true) }
            .mapNotNull { preset ->
                val id = preset.attr("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val bands = preset.child("data")?.child("ieq-bands")?.children("band_ieq").orEmpty()
                    .map { band ->
                        IeqBandConfiguration(
                            band.numberAttr("frequency"), band.numberAttr("target"), band.attributesMap(),
                        )
                    }
                IeqPresetConfiguration(id, preset.attr("name"), bands)
            }
        val ieqNumericIds = root.children("preset").any {
            it.attr("type").equals("ieq", ignoreCase = true) && it.attr("id").toIntOrNull() != null
        } || root.descendants("include").any { it.hasAttribute("ieq_preset") }
        val geqPresets = root.children("preset")
            .filter { it.attr("type").equals("geq", ignoreCase = true) }
            .mapNotNull { preset ->
                val id = preset.attr("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val bands = preset.child("data")?.child("graphic-equalizer-bands")?.children("band_geq").orEmpty()
                    .map { band ->
                        GraphicEqualizerBandConfiguration(
                            band.numberAttr("frequency"), band.numberAttr("gain"), band.attributesMap(),
                        )
                    }
                GraphicEqualizerPresetConfiguration(id, preset.attr("name"), bands)
            }
        val profiles = xmlProfiles.map { profile ->
            val data = profile.child("data")
            val endpointNodes = data?.children("endpoint_type").orEmpty()
            fun endpoint(id: String) = endpointNodes.firstOrNull { it.attr("id") == id }
            // Profile 级参数：位于 profile 的 data 直下，不分外放 / 耳机。
            fun profileValue(tag: String): Double =
                data?.child(tag)?.numberAttr("value") ?: 0.0
            fun profileFlag(tag: String): Boolean =
                data?.child(tag)?.booleanAttr("value") == true
            ProfileConfiguration(
                id = profile.attr("id"),
                name = profile.attr("name"),
                group = profile.attr("group"),
                speaker = readScene(endpoint("speaker")),
                headphone = readScene(endpoint("headphone")),
                reverbSuppression = profileFlag("reverb-suppression-enable"),
                reverbSuppressionAmount = profileValue("reverb-suppression-amount"),
                headphoneReverbGain = profileValue("virtualizer-headphone-reverb-gain"),
                endpoints = endpointNodes.mapNotNull { it.attr("id") },
            )
        }
        val speakerTuning = tunings.firstOrNull { it.attr("endpoint_type") == "speaker" }
        val headphoneTuning = tunings.firstOrNull { it.attr("endpoint_type") == "headphone" }
        return TuningConfiguration(
            profiles = profiles,
            speakerTuning = readTuning(speakerTuning?.child("data")),
            headphoneTuning = readTuning(headphoneTuning?.child("data")),
            ieqPresets = ieqPresets,
            ieqNumericIds = ieqNumericIds,
            geqPresets = geqPresets,
        )
    }


    internal fun readScene(endpoint: Element?): SceneParameters {
        fun value(tag: String): Double = endpoint?.child(tag)?.numberAttr("value") ?: 0.0
        fun flag(tag: String): Boolean = endpoint?.child(tag)?.booleanAttr("value") == true
        val volmax = value("volmax-boost")
        val include = endpoint?.children("include")?.firstOrNull {
            it.hasAttribute("ieq_preset") || it.hasAttribute("preset")
        }
        val ieqPreset = include?.let {
            if (it.hasAttribute("ieq_preset")) it.attr("ieq_preset") else it.attr("preset")
        }.orEmpty()
        return SceneParameters(
            ieqEnable = flag("ieq-enable"), ieqAmount = value("ieq-amount"), ieqPreset = ieqPreset,
            dialogueEnhancement = flag("dialog-enhancer-enable"),
            vocalEnhancement = value("dialog-enhancer-amount"), dialogueDucking = value("dialog-enhancer-ducking"),
            bassEnhancement = flag("bass-enhancer-enable"), virtualBass = flag("virtual-bass-process-enable"),
            surroundEnhancement = flag("surround-decoder-enable"), surroundStrength = value("surround-boost"),
            virtualSurround = flag("virtualizer-enable"), maxLoudness = volmax,
            volumeLevelerEnabled = flag("volume-leveler-enable"),
            volumeLevelerAmount = value("volume-leveler-amount"),
            volumeLevelerInTarget = value("volume-leveler-in-target"),
            volumeLevelerOutTarget = value("volume-leveler-out-target"),
            hearingProtectionEnable = flag("hearing-protection-enable"),
            hearingProtectionRmsAveraging = value("hearing-protection-rms-averaging-time-win-len"),
            hearingProtectionRmsAttenuation = value("hearing-protection-rms-attenuation-target"),
            hearingProtectionAttack = value("hearing-protection-attenuation-attack-time"),
            hearingProtectionRelease = value("hearing-protection-attenuation-release-time"),
            headphoneVirtualizer = flag("mi-virtualizer-binaural-steering-enable"),
            headtrackingEnabled = flag("headtracking-enable"),
            sourceDistance = value("headphone-virtualizer-steerer-source-distance"),
            lrAngle = value("advanced-headphone-virtualizer-lr-angle"),
            virtualizerStartBand = value("virtualizer-start-band"),
            virtualizerStartBin = value("advanced-speaker-virtualizer-start-bin"),
        )
    }

    internal fun readTuning(data: Element?): TuningParameters {
        fun value(tag: String): Double = data?.child(tag)?.numberAttr("value") ?: 0.0
        fun flag(tag: String): Boolean = data?.child(tag)?.booleanAttr("value") == true
        val regulator = RegulatorParameters(
            regulatorEnable = flag("regulator-enable"),
            speakerDistEnable = flag("regulator-speaker-dist-enable"),
            sibilanceSuppressEnable = flag("regulator-sibilance-suppress-enable"),
            aerophoneSuppressEnable = flag("regulator-aerophone-suppress-enable"),
            sibilanceAmounts = SibilanceAmounts(
                left = readSibilanceChannel(data, SIBILANCE_AMOUNT_TAGS[0]),
                right = readSibilanceChannel(data, SIBILANCE_AMOUNT_TAGS[1]),
                leftSurround = readSibilanceChannel(data, SIBILANCE_AMOUNT_TAGS[2]),
                rightSurround = readSibilanceChannel(data, SIBILANCE_AMOUNT_TAGS[3]),
            ),
            timbrePreservation = value("regulator-timbre-preservation"),
            stressAmounts = data?.child("regulator-stress-amount")?.valueList().orEmpty(),
            distortionSlope = value("regulator-distortion-slope"),
            aerophoneAmounts = data?.child("regulator-aerophone-suppress-amount")?.valueList().orEmpty(),
        )
        val bass = DolbyBassTuningXmlCodec.read(data)
        val mbdrc = DolbyMbdrcXmlCodec.read(data)
        val bands = data?.child("audio-optimizer-bands")?.children("band_optimizer").orEmpty()
        return TuningParameters(
            regulator = regulator,
            dynamicSpeakerOptimizationAmount = value("dynamic-speaker-optimization-amount"),
            speakerIntervals = data?.child("dynamic-speaker-optimization-speaker-interval")?.valueList().orEmpty(),
            fullMbdrcBandGroup = mbdrc.fullBandGroup,
            bassMbdrcEnable = mbdrc.bassEnabled,
            bassMbdrcTuning = mbdrc.bassTuning,
            midTrebleMbdrcEnable = mbdrc.midTrebleEnabled,
            midTrebleMbdrcTuning = mbdrc.midTrebleTuning,
            bassExtractionEnable = bass.extraction.enabled,
            bassBoost = bass.enhancer.boost, bassWidth = bass.enhancer.width,
            bassEnhancerCutoff = bass.enhancer.cutoff,
            bassExtractionCutoff = bass.extraction.cutoff,
            virtualBassGain = bass.virtualBass.gain, slopeGain = bass.virtualBass.slopeGain,
            harmonic2 = bass.virtualBass.subgains[0],
            harmonic3 = bass.virtualBass.subgains[1],
            harmonic4 = bass.virtualBass.subgains[2],
            harmgains = bass.virtualBass.harmonicGains,
            compressorTuning = bass.virtualBass.compressorTuning,
            hybgains = bass.virtualBassMix.hybridGains,
            rolloffGain = bass.virtualBass.rolloffGain, blendLinearGain = bass.virtualBassMix.blendLinearGain,
            blendLinearSeparated = bass.virtualBassMix.blendLinearSeparated,
            mixFrequencies = bass.virtualBassMix.mixFrequencies,
            sourceBandLow = bass.virtualBass.sourceRange.low,
            sourceBandHigh = bass.virtualBass.sourceRange.high,
            mixBandLow = bass.virtualBassMix.mixRange.low,
            mixBandHigh = bass.virtualBassMix.mixRange.high,
            virtualBassMode = bass.virtualBass.mode,
            // 节点缺失时回退到 3（与旧版强制值一致），存在则按原厂值读取；0-4 边界由数据类校验。
            speakerVirtualizerMode = (data?.child("speaker-virtualizer-mode")?.numberAttr("value") ?: 3.0)
                .toInt().coerceIn(0, 4),
            frontAngle = value("virtualizer-front-speaker-angle"), heightAngle = value("virtualizer-height-speaker-angle"),
            surroundAngle = value("virtualizer-surround-speaker-angle"), speakerBaseAngle = value("virtualizer-speaker-angle"),
            rearHeightAngle = value("virtualizer-rear-height-speaker-angle"),
            rearSurroundAngle = value("virtualizer-rear-surround-speaker-angle"),
            eqBands = bands.map { band ->
                EqBandConfiguration(
                    frequency = band.numberAttr("frequency"),
                    gainLeft = scaleToDb(band.numberAttr("gain_left")),
                    gainRight = scaleToDb(band.numberAttr("gain_right")),
                )
            },
        )
    }

    private fun scaleToDb(scale: Double): Double = if (scale == 0.0) 0.0 else round(scale / EQ_DB_TO_SCALE)

    private fun readSibilanceChannel(data: Element?, tag: String): List<Double> {
        val values = data?.child(tag)?.valueList().orEmpty()
        return List(SIBILANCE_BAND_COUNT) { index -> values.getOrNull(index) ?: 0.0 }
    }

    private fun Element.attr(name: String): String = getAttribute(name)
    private fun Element.numberAttr(name: String): Double = getAttribute(name).toDoubleOrNull() ?: 0.0
    private fun Element.booleanAttr(name: String): Boolean = getAttribute(name).trim().equals("true", true) || getAttribute(name).trim() == "1"
    private fun Element.valueList(): List<Double> = getAttribute("value").split(',').mapNotNull { it.trim().toDoubleOrNull() }
    private fun Element.child(name: String): Element? = elementChildren().firstOrNull { it.tagName == name }
    private fun Element.children(name: String): List<Element> = elementChildren().filter { it.tagName == name }
    private fun Element.elementChildren(): List<Element> = buildList {
        val nodes = childNodes
        for (index in 0 until nodes.length) if (nodes.item(index) is Element) add(nodes.item(index) as Element)
    }
    private fun Element.descendants(name: String): List<Element> {
        val nodes = getElementsByTagName(name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }
    private fun Element.attributesMap(): Map<String, String> = buildMap {
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            put(attribute.nodeName, attribute.nodeValue)
        }
    }

}
