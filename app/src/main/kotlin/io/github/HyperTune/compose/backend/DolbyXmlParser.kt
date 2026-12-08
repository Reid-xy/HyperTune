package io.github.HyperTune.compose.backend

import java.io.ByteArrayInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document

/** 安全解析 DAX XML；保留 DOM 节点结构供 mapper/writer 定点修改。 */
internal object DolbyXmlParser {
    fun parse(xml: String): Document {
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


}
