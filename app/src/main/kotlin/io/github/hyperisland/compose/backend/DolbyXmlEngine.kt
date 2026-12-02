package io.github.hyperisland.compose.backend

import java.io.ByteArrayInputStream
import java.io.StringWriter
import java.math.BigDecimal
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.abs
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

/**
 * 只修改 DAX 参数节点，不用正则跨段替换。设备 ID、版本、端点声明、输出路由矩阵保持原样。
 *
 * 维度划分：
 * - 场景级参数（dialog-*、bass-enhancer-enable、virtual-bass-process-enable、
 *   surround-decoder-enable、surround-boost、virtualizer-enable、volmax-boost）按 Profile 独立读写，
 *   写回时只改命中目标 id 的 profile。
 * - Tuning 级参数（bass-boost、虚拟低音细节、环绕角度、EQ）一套写所有 tuning，不跟场景走。
 */
internal object DolbyXmlEngine {
    private val protectedEndpointValues = setOf("include", "peak-value", "calibration-boost")
    private val protectedTuningValues = setOf(
        "output-mode",
        "audio-optimizer-bands",
        // 以下虚拟低音地基参数现已在 UI 中开放调节，writeTuning 会显式写入，不再归入保护集。
        // hybgains / slope-gain 暂不开放，保留原厂值避免被归零。
        "virtual-bass-hybgains",
        "virtual-bass-slope-gain",
    )

    fun read(xml: String): TuningConfiguration {
        val document = parse(xml)
        val root = document.documentElement
        require(root.tagName == "device_data") { "不是有效的 DAX device_data 配置" }
        val xmlProfiles = root.children("profile")
        require(xmlProfiles.isNotEmpty()) { "XML 中没有 Profile" }
        val tunings = root.children("tuning")
        val profiles = xmlProfiles.map { profile ->
            val data = profile.child("data")
            fun endpoint(id: String) = data?.children("endpoint_type")
                ?.firstOrNull { it.attr("id") == id }
            ProfileConfiguration(
                id = profile.attr("id"),
                name = profile.attr("name"),
                group = profile.attr("group"),
                speaker = readScene(endpoint("speaker")),
                headphone = readScene(endpoint("headphone")),
            )
        }
        val speakerTuning = tunings.firstOrNull { it.attr("endpoint_type") == "speaker" }
        val headphoneTuning = tunings.firstOrNull { it.attr("endpoint_type") == "headphone" }
        return TuningConfiguration(
            profiles = profiles,
            speakerTuning = readTuning(speakerTuning?.child("data")),
            headphoneTuning = readTuning(headphoneTuning?.child("data")),
        )
    }

    /**
     * 扫描设备原厂配置，报告哪些调音项在 XML 里真实存在。
     * 判定粒度与 writeScene / writeTuning 逐字对应：只有节点存在，
     * UI 才展示对应滑块，避免"显示 0 却写不进去"的假开关。
     */
    fun capabilities(xml: String): DolbyCapabilities {
        val root = parse(xml).documentElement
        require(root.tagName == "device_data") { "不是有效的 DAX device_data 配置" }
        val endpointTags = root.descendants("endpoint_type")
            .flatMap { it.elementChildren().map { child -> child.tagName } }
            .toSet()
        val tuningTags = root.children("tuning")
            .mapNotNull { it.child("data") }
            .flatMap { it.elementChildren().map { child -> child.tagName } }
            .toSet()
        fun anyOf(vararg names: String) = names.any { it in endpointTags || it in tuningTags }
        return DolbyCapabilities(
            bassEnhancer = anyOf(
                "bass-enhancer-boost", "bass-enhancer-width",
                "bass-enhancer-cutoff-frequency", "bass-extraction-cutoff-frequency",
            ),
            virtualBass = anyOf("virtual-bass-process-enable", "virtual-bass-overall-gain"),
            virtualBassSubgains = anyOf("virtual-bass-subgains"),
            virtualBassHarmgains = anyOf("virtual-bass-harmgains"),
            virtualBassRolloff = anyOf("virtual-bass-rolloff-gain"),
            virtualBassBlendLinear = anyOf("virtual-bass-blend-linear-gain"),
            virtualBassMode = anyOf("virtual-bass-mode"),
            virtualizerAngles = anyOf(
                "virtualizer-front-speaker-angle",
                "virtualizer-height-speaker-angle",
                "virtualizer-surround-speaker-angle",
            ),
            surround = anyOf("surround-decoder-enable", "surround-boost"),
            dialogue = anyOf(
                "dialog-enhancer-enable", "dialog-enhancer-amount", "dialog-enhancer-ducking",
            ),
            volumeBoost = anyOf("volmax-boost"),
            eqBands = anyOf("audio-optimizer-bands"),
        )
    }

    fun metadata(xml: String, model: String, fingerprint: String): DeviceMetadata {
        val root = parse(xml).documentElement
        return DeviceMetadata(
            model = model,
            fingerprint = fingerprint,
            profileIds = root.children("profile").map { profile ->
                "${profile.attr("id")}:${profile.attr("name")}"
            },
            endpointIds = root.children("profile").flatMap { profile ->
                profile.child("data")?.children("endpoint_type").orEmpty().map { endpoint ->
                    "${profile.attr("id")}:${endpoint.attr("id")}"
                }
            }.distinct(),
            tuningNames = root.children("tuning").map { tuning ->
                val ids = tuning.children("device_id").joinToString(",") { device ->
                    "${device.attr("id")}@${device.attr("endpoint_port")}"
                }
                "${tuning.attr("name")}[${ids}]"
            },
        )
    }

    /** 始终从原厂备份重新生成，避免重复净化累积误差。 */
    fun apply(originalXml: String, configuration: TuningConfiguration): String {
        val document = parse(originalXml)
        val root = document.documentElement
        require(root.tagName == "device_data") { "不是有效的 DAX device_data 配置" }
        val xmlProfiles = root.children("profile")
        val tunings = root.children("tuning")
        require(xmlProfiles.isNotEmpty()) { "XML 中没有 Profile" }

        // 项目仅使用 audio-optimizer；IEQ/GEQ 保留结构，但目标与增益全部归零。
        root.descendants("band_ieq").forEach { it.setAttribute("target", "0") }
        root.descendants("band_geq").forEach { it.setAttribute("gain", "0") }

        // 全局统一由 UI 层保证：开启时所有 profile 的对应场景写入同一套值，
        // 因此这里始终按 profile id 精确写各自的场景，无需在引擎里做外放/耳机合并。
        xmlProfiles.forEach { xmlProfile ->
            val data = xmlProfile.child("data") ?: return@forEach
            // 多套配置合并后 profile id 会跨文件重复，因此优先按 name 精确匹配目标场景；
            // name 缺失或未命中时回退到 id，再回退到第一个，避免留下旧值。
            val xmlName = xmlProfile.attr("name")
            val scene = configuration.profiles.firstOrNull { profile ->
                xmlName.isNotBlank() && profile.name == xmlName
            } ?: configuration.profiles.firstOrNull { it.id == xmlProfile.attr("id") }
                ?: configuration.profiles.first()
            data.elementChildren().filterNot { it.tagName == "endpoint_type" }.forEach(::neutralizeValue)
            data.children("endpoint_type").forEach { endpoint ->
                when (endpoint.attr("id")) {
                    "speaker" -> writeScene(endpoint, scene.speaker)
                    "headphone" -> writeScene(endpoint, scene.headphone)
                    else -> neutralizeEndpoint(endpoint)
                }
            }
        }

        // tuning 与场景无关：外放、耳机各一套参数写入所有同类型 tuning。
        val speakerBass = configuration.profiles.any { it.speaker.bassEnhancement }
        val headphoneBass = configuration.profiles.any { it.headphone.bassEnhancement }
        tunings.forEach { tuning ->
            when (tuning.attr("endpoint_type")) {
                "speaker" -> writeTuning(
                    document, tuning, configuration.speakerTuning,
                    isSpeaker = true, bassEnabled = speakerBass,
                )
                "headphone" -> writeTuning(
                    document, tuning, configuration.headphoneTuning,
                    isSpeaker = false, bassEnabled = headphoneBass,
                )
                else -> neutralizeTuning(document, tuning)
            }
        }

        // 全局底层优化项：IEQ/GEQ 开关常开、IEQ 深度拉满、解除峰值限制。
        // 属于固定硬件调参，不纳入可视化配置、不在 UI 暴露，所有 Profile 的全部端点统一应用。
        root.descendants("endpoint_type").forEach { endpoint ->
            endpoint.child("ieq-enable")?.value(true)
            endpoint.child("graphic-equalizer-enable")?.value(true)
            endpoint.child("ieq-amount")?.value(9)
            endpoint.child("peak-value")?.value(9999)
        }
        return serialize(document)
    }

    private fun readScene(endpoint: Element?): SceneParameters {
        fun value(tag: String): Double = endpoint?.child(tag)?.numberAttr("value") ?: 0.0
        fun flag(tag: String): Boolean = endpoint?.child(tag)?.booleanAttr("value") == true
        val volmax = value("volmax-boost")
        return SceneParameters(
            dialogueEnhancement = flag("dialog-enhancer-enable"),
            vocalEnhancement = value("dialog-enhancer-amount"),
            dialogueDucking = value("dialog-enhancer-ducking"),
            bassEnhancement = flag("bass-enhancer-enable"),
            virtualBass = flag("virtual-bass-process-enable"),
            surroundEnhancement = flag("surround-decoder-enable"),
            surroundStrength = value("surround-boost"),
            virtualSurround = flag("virtualizer-enable"),
            volumeBoost = volmax != 0.0,
            maxLoudness = volmax,
        )
    }

    private fun readTuning(data: Element?): TuningParameters {
        fun value(tag: String): Double = data?.child(tag)?.numberAttr("value") ?: 0.0
        val subgains = data?.child("virtual-bass-subgains")
        val source = data?.child("virtual-bass-src-freqs")
        val mix = data?.child("virtual-bass-mix-freqs")
        val mode = data?.child("virtual-bass-mode")?.numberAttr("value")?.toInt()?.coerceIn(0, 3) ?: 3
        val bands = data?.child("audio-optimizer-bands")?.children("band_optimizer").orEmpty()
        val harmgains = data?.child("virtual-bass-harmgains")?.valueList() ?: emptyList()
        val mixFreq = data?.child("virtual-bass-mix-frequency")?.valueList() ?: emptyList()
        return TuningParameters(
            bassBoost = value("bass-enhancer-boost"),
            bassWidth = value("bass-enhancer-width"),
            bassEnhancerCutoff = value("bass-enhancer-cutoff-frequency"),
            bassExtractionCutoff = value("bass-extraction-cutoff-frequency"),
            virtualBassGain = value("virtual-bass-overall-gain"),
            harmonic2 = subgains?.numberAttr("harmonic_2") ?: 0.0,
            harmonic3 = subgains?.numberAttr("harmonic_3") ?: 0.0,
            harmonic4 = subgains?.numberAttr("harmonic_4") ?: 0.0,
            harmgainBase = harmgains.getOrNull(0) ?: 0.0,
            harmgain2 = harmgains.getOrNull(1) ?: 0.0,
            harmgain3 = harmgains.getOrNull(2) ?: 0.0,
            harmgain4 = harmgains.getOrNull(3) ?: 0.0,
            rolloffGain = value("virtual-bass-rolloff-gain"),
            blendLinearGain = value("virtual-bass-blend-linear-gain"),
            mixFrequencyLow = mixFreq.getOrNull(0) ?: 20.0,
            mixFrequencyHigh = mixFreq.getOrNull(1) ?: 680.0,
            sourceBandLow = source?.numberAttr("frequency_low") ?: 20.0,
            sourceBandHigh = source?.numberAttr("frequency_high") ?: 120.0,
            mixBandLow = mix?.numberAttr("frequency_low") ?: 20.0,
            mixBandHigh = mix?.numberAttr("frequency_high") ?: 120.0,
            virtualBassMode = mode,
            frontAngle = value("virtualizer-front-speaker-angle"),
            heightAngle = value("virtualizer-height-speaker-angle"),
            surroundAngle = value("virtualizer-surround-speaker-angle"),
            eqBands = readOptimizerBands(bands),
        )
    }

    private fun readOptimizerBands(source: List<Element>): List<EqBandConfiguration> {
        if (source.size == 10) {
            return source.map { band ->
                EqBandConfiguration(
                    frequency = band.numberAttr("frequency"),
                    gainLeft = band.numberAttr("gain_left"),
                    gainRight = band.numberAttr("gain_right"),
                )
            }
        }
        // 原厂常为 20 段；首次展示时取最接近参考频率的原始增益，写入后才真正变成 10 段。
        return PORTABLE_DEFAULT_FREQUENCIES.map { target ->
            val nearest = source.minByOrNull { abs(it.numberAttr("frequency") - target) }
            EqBandConfiguration(
                frequency = target,
                gainLeft = nearest?.numberAttr("gain_left") ?: 0.0,
                gainRight = nearest?.numberAttr("gain_right") ?: 0.0,
            )
        }
    }

    private fun writeScene(endpoint: Element, scene: SceneParameters) {
        endpoint.elementChildren().forEach { element ->
            when (element.tagName) {
                "dialog-enhancer-enable" -> element.value(scene.dialogueEnhancement)
                "dialog-enhancer-amount" -> element.value(scene.vocalEnhancement)
                "dialog-enhancer-ducking" -> element.value(scene.dialogueDucking)
                "bass-enhancer-enable" -> element.value(scene.bassEnhancement)
                "virtual-bass-process-enable" -> element.value(scene.virtualBass)
                "surround-decoder-enable" -> element.value(scene.surroundEnhancement)
                "surround-boost" -> element.value(scene.surroundStrength)
                "virtualizer-enable" -> element.value(scene.virtualSurround)
                "volmax-boost" -> element.value(if (scene.volumeBoost) scene.maxLoudness else 0.0)
                in protectedEndpointValues -> Unit
                else -> neutralizeValue(element)
            }
        }
    }

    private fun neutralizeEndpoint(endpoint: Element) {
        endpoint.elementChildren().forEach { element ->
            if (element.tagName !in protectedEndpointValues) neutralizeValue(element)
        }
    }

    private fun writeTuning(
        document: Document,
        tuning: Element,
        parameters: TuningParameters,
        isSpeaker: Boolean,
        bassEnabled: Boolean,
    ) {
        val data = tuning.child("data") ?: return
        data.elementChildren().forEach { element ->
            when (element.tagName) {
                "audio-optimizer-bands" -> replaceOptimizerBands(document, element, parameters.eqBands)
                "audio-optimizer-enable" -> element.value(true)
                "bass-enhancer-boost" -> element.value(parameters.bassBoost)
                "bass-enhancer-width" -> element.value(parameters.bassWidth)
                "bass-enhancer-cutoff-frequency" -> element.value(parameters.bassEnhancerCutoff)
                "bass-extraction-cutoff-frequency" -> element.value(parameters.bassExtractionCutoff)
                "bass-extraction-enable" -> element.value(bassEnabled)
                "virtual-bass-mode" -> element.value(if (isSpeaker) 3 else parameters.virtualBassMode)
                "virtual-bass-overall-gain" -> element.value(parameters.virtualBassGain)
                "virtual-bass-src-freqs" -> {
                    element.setAttribute("frequency_low", number(parameters.sourceBandLow))
                    element.setAttribute("frequency_high", number(parameters.sourceBandHigh))
                }
                "virtual-bass-mix-freqs" -> {
                    element.setAttribute("frequency_low", number(parameters.mixBandLow))
                    element.setAttribute("frequency_high", number(parameters.mixBandHigh))
                }
                "virtual-bass-subgains" -> {
                    element.setAttribute("harmonic_2", number(parameters.harmonic2))
                    element.setAttribute("harmonic_3", number(parameters.harmonic3))
                    element.setAttribute("harmonic_4", number(parameters.harmonic4))
                }
                "virtual-bass-harmgains" -> element.value(
                    listOf(
                        parameters.harmgainBase, parameters.harmgain2,
                        parameters.harmgain3, parameters.harmgain4,
                    ).joinToString(",") { number(it) },
                )
                "virtual-bass-rolloff-gain" -> element.value(parameters.rolloffGain)
                "virtual-bass-blend-linear-gain" -> element.value(parameters.blendLinearGain)
                "virtual-bass-mix-frequency" -> element.value(
                    listOf(parameters.mixFrequencyLow, parameters.mixFrequencyHigh)
                        .joinToString(",") { number(it) },
                )
                "virtualizer-front-speaker-angle" -> element.value(parameters.frontAngle)
                "virtualizer-height-speaker-angle" -> element.value(parameters.heightAngle)
                "virtualizer-surround-speaker-angle" -> element.value(parameters.surroundAngle)
                in protectedTuningValues -> Unit
                else -> neutralizeValue(element)
            }
        }
    }

    private fun neutralizeTuning(document: Document, tuning: Element) {
        val data = tuning.child("data") ?: return
        data.elementChildren().forEach { element ->
            when (element.tagName) {
                "audio-optimizer-bands" -> replaceOptimizerBands(document, element, defaultEqBands())
                "audio-optimizer-enable" -> element.value(false)
                in protectedTuningValues -> Unit
                else -> neutralizeValue(element)
            }
        }
    }

    private fun replaceOptimizerBands(
        document: Document,
        container: Element,
        bands: List<EqBandConfiguration>,
    ) {
        require(bands.size == 10) { "audio-optimizer 必须恰好包含 10 个频段" }
        while (container.firstChild != null) container.removeChild(container.firstChild)
        bands.forEach { band ->
            container.appendChild(document.createTextNode("\n        "))
            val element = document.createElement("band_optimizer")
            element.setAttribute("frequency", number(band.frequency))
            element.setAttribute("gain_left", number(band.gainLeft))
            element.setAttribute("gain_right", number(band.gainRight))
            container.appendChild(element)
        }
        container.appendChild(document.createTextNode("\n      "))
    }

    private fun neutralizeValue(element: Element) {
        if (!element.hasAttribute("value")) return
        val original = element.getAttribute("value")
        val neutral = when {
            element.tagName.endsWith("-enable") || original.equals("true", true) -> "false"
            original.equals("false", true) -> "false"
            original.contains(',') -> original.split(',').joinToString(",") { part ->
                if (part.trim().toDoubleOrNull() != null) "0" else part
            }
            else -> "0"
        }
        element.setAttribute("value", neutral)
    }

    private fun parse(xml: String): Document {
        require(xml.length <= 4 * 1024 * 1024) { "DAX XML 超过 4 MiB，拒绝解析" }
        require(!Regex("<!\\s*(DOCTYPE|ENTITY)", RegexOption.IGNORE_CASE).containsMatchIn(xml)) {
            "DAX XML 不允许 DOCTYPE 或 ENTITY"
        }
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        // Android 的 DocumentBuilderFactory 不支持 XIncludeAware，调用 setter 会直接抛异常；
        // 桌面 JDK 支持该接口，因此用 runCatching 兼容两种运行时。Android 解析器默认不处理 XInclude。
        runCatching { factory.isXIncludeAware = false }
        factory.isExpandEntityReferences = false
        runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
        runCatching { factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "") }
        val builder = factory.newDocumentBuilder()
        return builder.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8))).apply {
            documentElement.normalize()
        }
    }

    private fun serialize(document: Document): String {
        val factory = TransformerFactory.newInstance()
        runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
        runCatching { factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalStylesheet", "") }
        val transformer = factory.newTransformer()
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        transformer.setOutputProperty(OutputKeys.INDENT, "no")
        val writer = StringWriter()
        transformer.transform(DOMSource(document), StreamResult(writer))
        return writer.toString()
    }

    private fun number(value: Double): String {
        require(value.isFinite()) { "XML 参数不能是 NaN 或无穷大" }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }

    private fun Element.value(value: Boolean) = setAttribute("value", if (value) "true" else "false")
    private fun Element.value(value: Int) = setAttribute("value", value.toString())
    private fun Element.value(value: Double) = setAttribute("value", number(value))
    private fun Element.value(value: String) = setAttribute("value", value)
    private fun Element.attr(name: String): String = getAttribute(name)
    private fun Element.numberAttr(name: String): Double = getAttribute(name).toDoubleOrNull() ?: 0.0
    /** 读取逗号分隔的 value 列表，例如 harmgains="32,104,32,-48"。 */
    private fun Element.valueList(): List<Double> = getAttribute("value")
        .split(',')
        .mapNotNull { it.trim().toDoubleOrNull() }
    private fun Element.booleanAttr(name: String): Boolean {
        val value = getAttribute(name).trim()
        return value.equals("true", true) || value == "1"
    }

    private fun Element.child(name: String): Element? = elementChildren().firstOrNull { it.tagName == name }
    private fun Element.children(name: String): List<Element> = elementChildren().filter { it.tagName == name }
    private fun Element.elementChildren(): List<Element> {
        val result = mutableListOf<Element>()
        val nodes = childNodes
        for (index in 0 until nodes.length) {
            val node = nodes.item(index)
            if (node.nodeType == Node.ELEMENT_NODE) result += node as Element
        }
        return result
    }

    private fun Element.descendants(name: String): List<Element> {
        val nodes = getElementsByTagName(name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }
}
