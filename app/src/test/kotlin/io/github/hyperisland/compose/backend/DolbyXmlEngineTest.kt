package io.github.hyperisland.compose.backend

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
    fun readsEveryProfileWithNamesAndGroups() {
        val result = DolbyXmlEngine.read(original)
        assertEquals(9, result.profiles.size)
        assertEquals("0", result.profiles[0].id)
        assertEquals("Dynamic", result.profiles[0].name)
        assertEquals(10, result.speakerTuning.eqBands.size)
        assertEquals(10, result.headphoneTuning.eqBands.size)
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
            // 场景级参数按 profile 各自落值，而不是所有 profile 写同一套。
            assertEquals("${index + 1}", speaker.child("dialog-enhancer-amount").attribute("value"))
            assertEquals("${index * 10}", speaker.child("surround-boost").attribute("value"))
            assertEquals("true", speaker.child("dialog-enhancer-enable").attribute("value"))
            assertEquals("${100 + index}", headphone.child("dialog-enhancer-amount").attribute("value"))
            assertEquals("true", headphone.child("virtual-bass-process-enable").attribute("value"))
        }
        // 首尾两个场景的值必须不同，证明确实按场景分开写入。
        val first = profiles.first().child("data").child("endpoint_type", "speaker")
            .child("dialog-enhancer-amount").attribute("value")
        val last = profiles.last().child("data").child("endpoint_type", "speaker")
            .child("dialog-enhancer-amount").attribute("value")
        assertNotEquals(first, last)
    }

    @Test
    fun writesTuningParametersToEveryTuningRegardlessOfScene() {
        val base = DolbyXmlEngine.read(original)
        val speakerTuning = base.speakerTuning.copy(bassBoost = 77.0, bassWidth = 19.0)
        val headphoneTuning = base.headphoneTuning.copy(bassBoost = 33.0)
        val config = base.copy(speakerTuning = speakerTuning, headphoneTuning = headphoneTuning)

        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        val speakerTunings = root.elements("tuning").filter { it.attribute("endpoint_type") == "speaker" }
        assertTrue(speakerTunings.isNotEmpty())
        speakerTunings.forEach { tuning ->
            val data = tuning.child("data")
            assertEquals("77", data.child("bass-enhancer-boost").attribute("value"))
            assertEquals("19", data.child("bass-enhancer-width").attribute("value"))
            assertEquals("3", data.child("virtual-bass-mode").attribute("value"))
            assertBands(data.child("audio-optimizer-bands"), speakerTuning.eqBands)
        }
        val headphoneTunings = root.elements("tuning").filter { it.attribute("endpoint_type") == "headphone" }
        headphoneTunings.forEach { tuning ->
            assertEquals("33", tuning.child("data").child("bass-enhancer-boost").attribute("value"))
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
    fun globalUnifiedMirrorsSpeakerSceneToHeadphone() {
        val base = DolbyXmlEngine.read(original)
        val config = base.copy(
            profiles = base.profiles.map { profile ->
                profile.copy(
                    speaker = profile.speaker.copy(vocalEnhancement = 11.0),
                    headphone = profile.headphone.copy(vocalEnhancement = 22.0),
                )
            },
            globalUnified = true,
        )
        val root = parse(DolbyXmlEngine.apply(original, config)).documentElement
        root.elements("profile").forEach { profile ->
            val speaker = profile.child("data").child("endpoint_type", "speaker")
            val headphone = profile.child("data").child("endpoint_type", "headphone")
            assertEquals("11", speaker.child("dialog-enhancer-amount").attribute("value"))
            // 全局统一：耳机沿用扬声器场景参数。
            assertEquals("11", headphone.child("dialog-enhancer-amount").attribute("value"))
        }
    }

    @Test
    fun preservesDeviceIdsVersionsAndRouting() {
        val before = parse(original).documentElement
        val base = DolbyXmlEngine.read(original)
        val after = parse(DolbyXmlEngine.apply(original, base)).documentElement
        assertEquals(before.child("format_version").attribute("major"), after.child("format_version").attribute("major"))
        assertEquals(before.child("tool_version").attribute("minor"), after.child("tool_version").attribute("minor"))
        assertEquals(deviceIds(before), deviceIds(after))
        assertEquals(routing(before), routing(after))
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
            assertEquals(10, result.speakerTuning.eqBands.size)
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

    private fun firstSpeakerTuningData(root: Element): Element =
        root.elements("tuning").first { it.attribute("endpoint_type") == "speaker" }.child("data")

    private fun assertBands(container: Element, expected: List<EqBandConfiguration>) {
        val bands = container.elements("band_optimizer")
        assertEquals(10, bands.size)
        bands.forEachIndexed { index, band ->
            assertEquals(expected[index].frequency, band.attribute("frequency").toDouble(), 0.0)
            assertEquals(expected[index].gainLeft, band.attribute("gain_left").toDouble(), 0.0)
            assertEquals(expected[index].gainRight, band.attribute("gain_right").toDouble(), 0.0)
        }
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
