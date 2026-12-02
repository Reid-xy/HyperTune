package io.github.hyperisland.compose.backend

import java.io.ByteArrayInputStream
import java.io.StringWriter
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * 只负责 audio_effects.xml 的 DAP 全局挂载，与 dax-default.xml 的 DolbyXmlEngine 完全独立。
 *
 * 设计原则（与 HyperTune 现有引擎一致）：
 * 用 DOM 精确改节点，不用正则跨段替换；
 * 从设备真实配置反查 DAP effect 名，绝不写死；
 * 关闭时原样返回原厂 XML（字节级不变）；
 * 只操作 <postprocess> 一段，其余节点 100% 保留；
 * 沿用 DolbyXmlEngine 的安全解析策略（禁 DOCTYPE/ENTITY、限 4 MiB）。
 */
internal object AudioEffectsXmlEngine {
    /** Dolby DAP 的标准 effect UUID，跨设备反查最可靠的锚点。 */
    private const val DAP_UUID = "9d4921da-8225-4f29-aefa-39537a04bcaa"

    /** AOSP 定义的有效输出流类型。 */
    private val OUTPUT_STREAMS = listOf("music", "ring", "alarm", "notification", "voice_call")

    /** 读取当前设备的 DAP 支持情况与全局挂载状态。 */
    fun read(xml: String): AudioEffectsState {
        val document = parse(xml)
        val root = document.documentElement
        require(root.tagName == "audio_effects_conf") { "不是有效的 audio_effects.xml" }
        val dapEffect = findDapEffect(root)
        return AudioEffectsState(
            supported = dapEffect != null,
            dapEffectName = dapEffect,
            globalEnabled = hasActivePostprocess(root, dapEffect),
        )
    }

    /** 生成 overlay：enabled=true 挂载全部输出流；false 原样返回原厂 XML。 */
    fun apply(originalXml: String, enabled: Boolean): String {
        if (!enabled) return originalXml
        val document = parse(originalXml)
        val root = document.documentElement
        require(root.tagName == "audio_effects_conf") { "不是有效的 audio_effects.xml" }
        val dapEffect = findDapEffect(root)
            ?: error("未找到 DAP effect，此设备可能不支持杜比全景声")

        // 先清掉旧的 postprocess：元素形态和被注释掉的形态都处理。
        removePostprocessNodes(root)

        val postprocess = document.createElement("postprocess")
        OUTPUT_STREAMS.forEach { stream ->
            val streamNode = document.createElement("stream")
            streamNode.setAttribute("type", stream)
            val apply = document.createElement("apply")
            apply.setAttribute("effect", dapEffect)
            streamNode.appendChild(apply)
            postprocess.appendChild(streamNode)
        }
        root.appendChild(postprocess)
        return serialize(document)
    }

    /**
     * 反查这台设备真正的 DAP effect 名，按可靠性依次尝试：
     * 1) 标准 UUID 精确匹配（最可靠）；
     * 2) library path 命中 swdap/dolby，再找引用它的 effect；
     * 3) effect name 含 dap/atmos/dolby 兜底。
     * 注意：必须排除 gamedap / vqe 等干扰项——它们的名字里也有 "dap"，
     * 但那是游戏音效/纯音效增强，不是主 DAP，挂错会导致没有全景声效果。
     */
    private fun findDapEffect(root: Element): String? {
        val libPaths = root.child("libraries")?.children("library")
            ?.associate { it.attr("name") to it.attr("path") }.orEmpty()
        val effects = root.child("effects")?.children("effect").orEmpty()

        // gamedap / vqe 是干扰项，统一排除。
        fun isNoise(name: String) = listOf("game", "vqe").any { name.contains(it, ignoreCase = true) }

        // 1) 标准 UUID 精确匹配
        effects.firstOrNull { it.attr("uuid").equals(DAP_UUID, ignoreCase = true) }
            ?.let { return it.attr("name") }

        // 2) library path 用 swdap / dolby 精确匹配，排除 game 相关库
        val dapLibs = libPaths.filterValues { path ->
            path.contains("swdap", ignoreCase = true) ||
                (path.contains("dolby", ignoreCase = true) && !path.contains("game", ignoreCase = true))
        }.keys
        effects.firstOrNull { it.attr("library") in dapLibs && !isNoise(it.attr("name")) }
            ?.let { return it.attr("name") }

        val knownNames = listOf("dap", "ds", "atmos", "dolby", "dax")
        effects.firstOrNull { effect ->
            val name = effect.attr("name").lowercase()
            !isNoise(name) && name in knownNames
        }?.let { return it.attr("name") }

        return null
    }

    /** 检查是否已存在把 DAP 挂到输出流的有效 postprocess。 */
    private fun hasActivePostprocess(root: Element, dapEffect: String?): Boolean {
        if (dapEffect == null) return false
        return root.children("postprocess").any { postprocess ->
            postprocess.children("stream").any { stream ->
                stream.children("apply").any { it.attr("effect") == dapEffect }
            }
        }
    }

    /** 删除根下所有 postprocess：元素节点直接删；注释节点内容含 postprocess 也删。 */
    private fun removePostprocessNodes(root: Element) {
        val doomed = mutableListOf<Node>()
        val nodes = root.childNodes
        for (index in 0 until nodes.length) {
            val node = nodes.item(index)
            when {
                node.nodeType == Node.ELEMENT_NODE &&
                    (node as Element).tagName == "postprocess" -> doomed += node
                node.nodeType == Node.COMMENT_NODE &&
                    node.textContent.contains("postprocess", ignoreCase = true) -> doomed += node
            }
        }
        doomed.forEach { root.removeChild(it) }
    }

    private fun parse(xml: String): Document {
        require(xml.length <= 4 * 1024 * 1024) { "audio_effects.xml 超过 4 MiB，拒绝解析" }
        require(!Regex("<!\\s*(DOCTYPE|ENTITY)", RegexOption.IGNORE_CASE).containsMatchIn(xml)) {
            "audio_effects.xml 不允许 DOCTYPE 或 ENTITY"
        }
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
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

    private fun Element.attr(name: String): String = getAttribute(name)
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
}

internal data class AudioEffectsState(
    val supported: Boolean,
    val dapEffectName: String?,
    val globalEnabled: Boolean,
    /** 不支持时的提示：如 "暂不支持"，UI 可直接展示。 */
    val unsupportedReason: String? = null,
)
