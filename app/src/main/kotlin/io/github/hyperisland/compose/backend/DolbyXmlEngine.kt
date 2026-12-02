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
 * 所有 Profile 的 speaker/headphone 使用同一套对应输出参数；other 端点全部旁路。
 */
internal object DolbyXmlEngine {
    private val protectedEndpointValues = setOf("include", "peak-value", "calibration-boost")
    private val protectedTuningValues = setOf("output-mode", "audio-optimizer-bands")

    fun read(xml: String): TuningConfiguration {
        val document = parse(xml)
        val root = document.documentElement
        require(root.tagName == "device_data") { "不是有效的 DAX device_data 配置" }
        val profiles = root.children("profile")
        require(profiles.isNotEmpty()) { "XML 中没有 Profile" }
        val custom = profiles.firstOrNull { it.attr("id") == "3" } ?: profiles.first()
        val tunings = root.children("tuning")
        val speakerTuning = tunings.firstOrNull { it.attr("endpoint_type") == "speaker" }
        val headphoneTuning = tunings.firstOrNull { it.attr("endpoint_type") == "headphone" }
        require(speakerTuning != null && headphoneTuning != null) {
            "XML 缺少外放或耳机 tuning，已停止解析以避免误写其他端点"
        }
        return TuningConfiguration(
            speaker = readOutput(custom, "speaker", speakerTuning),
            headphone = readOutput(custom, "headphone", headphoneTuning),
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
        val profiles = root.children("profile")
        val tunings = root.children("tuning")
        require(profiles.isNotEmpty()) { "XML 中没有 Profile" }
        require(tunings.any { it.attr("endpoint_type") == "speaker" }) { "XML 缺少外放 tuning" }
        require(tunings.any { it.attr("endpoint_type") == "headphone" }) { "XML 缺少耳机 tuning" }

        // 项目仅使用 audio-optimizer；IEQ/GEQ 保留结构，但目标与增益全部归零。
        root.descendants("band_ieq").forEach { it.setAttribute("target", "0") }
        root.descendants("band_geq").forEach { it.setAttribute("gain", "0") }

        profiles.forEach { profile ->
            val data = profile.child("data") ?: return@forEach
            data.elementChildren().filterNot { it.tagName == "endpoint_type" }.forEach(::neutralizeValue)
            data.children("endpoint_type").forEach { endpoint ->
                when (endpoint.attr("id")) {
                    "speaker" -> writeEndpoint(endpoint, configuration.speaker)
                    "headphone" -> writeEndpoint(endpoint, configuration.headphone)
                    else -> neutralizeEndpoint(endpoint)
                }
            }
        }

        tunings.forEach { tuning ->
            when (tuning.attr("endpoint_type")) {
                "speaker" -> writeTuning(document, tuning, configuration.speaker, isSpeaker = true)
                "headphone" -> writeTuning(document, tuning, configuration.headphone, isSpeaker = false)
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

    private fun readOutput(profile: Element, endpointId: String, tuning: Element): OutputConfiguration {
        val endpoint = profile.child("data")?.children("endpoint_type")
            ?.firstOrNull { it.attr("id") == endpointId }
        val data = tuning.child("data")
        fun endpointValue(tag: String): Double = endpoint?.child(tag)?.numberAttr("value") ?: 0.0
        fun endpointBoolean(tag: String): Boolean = endpoint?.child(tag)?.booleanAttr("value") == true
        fun tuningValue(tag: String): Double = data?.child(tag)?.numberAttr("value") ?: 0.0
        val source = data?.child("virtual-bass-src-freqs")
        val mix = data?.child("virtual-bass-mix-freqs")
        val harmonics = data?.child("virtual-bass-subgains")
        val optimizerBands = data?.child("audio-optimizer-bands")?.children("band_optimizer").orEmpty()
        return OutputConfiguration(
            dialogueEnhancement = endpointBoolean("dialog-enhancer-enable"),
            vocalEnhancement = endpointValue("dialog-enhancer-amount"),
            dialogueDucking = endpointValue("dialog-enhancer-ducking"),
            bassEnhancement = endpointBoolean("bass-enhancer-enable") ||
                data?.child("bass-extraction-enable")?.booleanAttr("value") == true,
            bassBoost = tuningValue("bass-enhancer-boost"),
            bassWidth = tuningValue("bass-enhancer-width"),
            bassEnhancerCutoff = tuningValue("bass-enhancer-cutoff-frequency"),
            bassExtractionCutoff = tuningValue("bass-extraction-cutoff-frequency"),
            virtualBass = endpointBoolean("virtual-bass-process-enable"),
            virtualBassGain = tuningValue("virtual-bass-overall-gain"),
            harmonic2 = harmonics?.numberAttr("harmonic_2") ?: 0.0,
            harmonic3 = harmonics?.numberAttr("harmonic_3") ?: 0.0,
            harmonic4 = harmonics?.numberAttr("harmonic_4") ?: 0.0,
            sourceBandLow = source?.numberAttr("frequency_low") ?: 20.0,
            sourceBandHigh = source?.numberAttr("frequency_high") ?: 120.0,
            mixBandLow = mix?.numberAttr("frequency_low") ?: 20.0,
            mixBandHigh = mix?.numberAttr("frequency_high") ?: 120.0,
            virtualBassMode = data?.child("virtual-bass-mode")?.numberAttr("value")
                ?.toInt()?.coerceIn(0, 3) ?: 3,
            surroundEnhancement = endpointBoolean("surround-decoder-enable"),
            surroundStrength = endpointValue("surround-boost"),
            virtualSurround = endpointBoolean("virtualizer-enable"),
            frontAngle = tuningValue("virtualizer-front-speaker-angle"),
            heightAngle = tuningValue("virtualizer-height-speaker-angle"),
            surroundAngle = tuningValue("virtualizer-surround-speaker-angle"),
            volumeBoost = endpointValue("volmax-boost") != 0.0,
            maxLoudness = endpointValue("volmax-boost"),
            eqBands = readOptimizerBands(optimizerBands),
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

    private fun writeEndpoint(endpoint: Element, output: OutputConfiguration) {
        endpoint.elementChildren().forEach { element ->
            when (element.tagName) {
                "dialog-enhancer-enable" -> element.value(output.dialogueEnhancement)
                "dialog-enhancer-amount" -> element.value(output.vocalEnhancement)
                "dialog-enhancer-ducking" -> element.value(output.dialogueDucking)
                "bass-enhancer-enable" -> element.value(output.bassEnhancement)
                "virtual-bass-process-enable" -> element.value(output.virtualBass)
                "surround-decoder-enable" -> element.value(output.surroundEnhancement)
                "surround-boost" -> element.value(output.surroundStrength)
                "virtualizer-enable" -> element.value(output.virtualSurround)
                "volmax-boost" -> element.value(if (output.volumeBoost) output.maxLoudness else 0.0)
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
        output: OutputConfiguration,
        isSpeaker: Boolean,
    ) {
        val data = tuning.child("data") ?: return
        data.elementChildren().forEach { element ->
            when (element.tagName) {
                "audio-optimizer-bands" -> replaceOptimizerBands(document, element, output.eqBands)
                "audio-optimizer-enable" -> element.value(true)
                "bass-enhancer-boost" -> element.value(output.bassBoost)
                "bass-enhancer-width" -> element.value(output.bassWidth)
                "bass-enhancer-cutoff-frequency" -> element.value(output.bassEnhancerCutoff)
                "bass-extraction-cutoff-frequency" -> element.value(output.bassExtractionCutoff)
                "bass-extraction-enable" -> element.value(output.bassEnhancement)
                "virtual-bass-mode" -> element.value(if (isSpeaker) 3 else output.virtualBassMode)
                "virtual-bass-overall-gain" -> element.value(output.virtualBassGain)
                "virtual-bass-src-freqs" -> {
                    element.setAttribute("frequency_low", number(output.sourceBandLow))
                    element.setAttribute("frequency_high", number(output.sourceBandHigh))
                }
                "virtual-bass-mix-freqs" -> {
                    element.setAttribute("frequency_low", number(output.mixBandLow))
                    element.setAttribute("frequency_high", number(output.mixBandHigh))
                }
                "virtual-bass-subgains" -> {
                    element.setAttribute("harmonic_2", number(output.harmonic2))
                    element.setAttribute("harmonic_3", number(output.harmonic3))
                    element.setAttribute("harmonic_4", number(output.harmonic4))
                }
                "virtualizer-front-speaker-angle" -> element.value(output.frontAngle)
                "virtualizer-height-speaker-angle" -> element.value(output.heightAngle)
                "virtualizer-surround-speaker-angle" -> element.value(output.surroundAngle)
                in protectedTuningValues -> Unit
                else -> neutralizeValue(element)
            }
        }
    }

    private fun neutralizeTuning(document: Document, tuning: Element) {
        val data = tuning.child("data") ?: return
        data.elementChildren().forEach { element ->
            when (element.tagName) {
                "audio-optimizer-bands" -> replaceOptimizerBands(
                    document,
                    element,
                    defaultEqBands(),
                )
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
        bands.forEachIndexed { index, band ->
            container.appendChild(document.createTextNode(if (index == 0) "\n        " else "\n        "))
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
    private fun Element.attr(name: String): String = getAttribute(name)
    private fun Element.numberAttr(name: String): Double = getAttribute(name).toDoubleOrNull() ?: 0.0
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
