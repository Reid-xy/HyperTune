package io.github.hyperisland.compose.backend

import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.validation.Schema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class DolbyXmlEngineTest {
    private val original = resource()
    private val speakerBands = List(10) { index ->
        EqBandConfiguration(
            frequency = 100.0 + index * 500,
            gainLeft = index - 4.0,
            gainRight = 4.0 - index,
        )
    }
    private val configuration = TuningConfiguration(
        speaker = OutputConfiguration(
            dialogueEnhancement = true,
            vocalEnhancement = 11.0,
            dialogueDucking = 7.0,
            bassEnhancement = true,
            bassBoost = 77.0,
            bassWidth = 19.0,
            bassEnhancerCutoff = 234.0,
            bassExtractionCutoff = 180.0,
            virtualBass = true,
            virtualBassGain = 65.0,
            harmonic2 = -12.0,
            harmonic3 = 23.0,
            harmonic4 = -34.0,
            sourceBandLow = 35.0,
            sourceBandHigh = 150.0,
            mixBandLow = 80.0,
            mixBandHigh = 350.0,
            surroundEnhancement = true,
            surroundStrength = 88.0,
            virtualSurround = true,
            frontAngle = 15.0,
            heightAngle = 25.0,
            surroundAngle = 35.0,
            volumeBoost = true,
            maxLoudness = 55.0,
            eqBands = speakerBands,
        ),
        headphone = OutputConfiguration(
            virtualBass = true,
            virtualBassMode = 2,
            eqBands = defaultEqBands(),
        ),
    )

    @Test
    fun readsOriginalTwentyBandsAsTenReferenceBands() {
        val result = DolbyXmlEngine.read(original)
        assertEquals(10, result.speaker.eqBands.size)
        assertEquals(141.0, result.speaker.eqBands[0].frequency, 0.0)
        assertEquals(-11.0, result.speaker.eqBands[0].gainLeft, 0.0)
        assertEquals(-15.0, result.speaker.eqBands[0].gainRight, 0.0)
        assertEquals(3, result.speaker.virtualBassMode)
    }

    @Test
    fun writesEveryProfileAndBothSpeakerTunings() {
        val output = DolbyXmlEngine.apply(original, configuration)
        val root = parse(output).documentElement
        val profiles = root.elements("profile")
        assertEquals(9, profiles.size)
        profiles.forEach { profile ->
            val speaker = profile.child("data").child("endpoint_type", "speaker")
            val headphone = profile.child("data").child("endpoint_type", "headphone")
            val other = profile.child("data").child("endpoint_type", "other")
            assertEquals("11", speaker.child("dialog-enhancer-amount").attribute("value"))
            assertEquals("7", speaker.child("dialog-enhancer-ducking").attribute("value"))
            assertEquals("true", speaker.child("dialog-enhancer-enable").attribute("value"))
            assertEquals("true", speaker.child("bass-enhancer-enable").attribute("value"))
            assertEquals("88", speaker.child("surround-boost").attribute("value"))
            assertEquals("55", speaker.child("volmax-boost").attribute("value"))
            assertEquals("true", speaker.child("ieq-enable").attribute("value"))
            assertEquals("true", speaker.child("graphic-equalizer-enable").attribute("value"))
            assertEquals("false", speaker.child("volume-leveler-enable").attribute("value"))
            assertEquals("false", speaker.child("hearing-protection-enable").attribute("value"))
            assertEquals("true", headphone.child("virtual-bass-process-enable").attribute("value"))
            assertEquals("false", other.child("dialog-enhancer-enable").attribute("value"))
            assertEquals("0", other.child("surround-boost").attribute("value"))
            assertEquals("false", other.child("virtualizer-enable").attribute("value"))
        }

        val tunings = root.elements("tuning")
        val speakers = tunings.filter { it.attribute("endpoint_type") == "speaker" }
        assertEquals(2, speakers.size)
        speakers.forEach { tuning ->
            val data = tuning.child("data")
            assertEquals("77", data.child("bass-enhancer-boost").attribute("value"))
            assertEquals("3", data.child("virtual-bass-mode").attribute("value"))
            assertEquals("true", data.child("bass-extraction-enable").attribute("value"))
            assertEquals("false", data.child("regulator-enable").attribute("value"))
            assertEquals("false", data.child("bass-mbdrc-enable").attribute("value"))
            assertBands(data.child("audio-optimizer-bands"), speakerBands)
        }
        val headphone = tunings.single { it.attribute("endpoint_type") == "headphone" }
        assertEquals("2", headphone.child("data").child("virtual-bass-mode").attribute("value"))
        assertBands(headphone.child("data").child("audio-optimizer-bands"), configuration.headphone.eqBands)
        val other = tunings.single { it.attribute("endpoint_type") == "other" }
        assertEquals("false", other.child("data").child("audio-optimizer-enable").attribute("value"))
        assertBands(other.child("data").child("audio-optimizer-bands"), defaultEqBands())
    }

    @Test
    fun preservesDeviceIdsVersionsAndRouting() {
        val before = parse(original).documentElement
        val after = parse(DolbyXmlEngine.apply(original, configuration)).documentElement
        assertEquals(before.child("format_version").attribute("major"), after.child("format_version").attribute("major"))
        assertEquals(before.child("tool_version").attribute("minor"), after.child("tool_version").attribute("minor"))
        assertEquals(deviceIds(before), deviceIds(after))
        assertEquals(routing(before), routing(after))
    }

    @Test
    fun forcesGlobalIeqGeqAndPeakValuesOnEveryEndpoint() {
        val root = parse(DolbyXmlEngine.apply(original, configuration)).documentElement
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
    fun disablesUnusedIeqAndGeqPresets() {
        val root = parse(DolbyXmlEngine.apply(original, configuration)).documentElement
        root.descendants("band_ieq").forEach { assertEquals("0", it.attribute("target")) }
        root.descendants("band_geq").forEach { assertEquals("0", it.attribute("gain")) }
        assertEquals(60, root.descendants("band_ieq").size)
        assertEquals(180, root.descendants("band_geq").size)
    }

    @Test
    fun roundTripsGeneratedConfiguration() {
        val generated = DolbyXmlEngine.apply(original, configuration)
        val result = DolbyXmlEngine.read(generated)
        assertEquals(configuration.speaker, result.speaker)
        assertEquals(configuration.headphone, result.headphone)
    }

    @Test
    fun exposesOptionalMetadataWithoutChangingXml() {
        val metadata = DolbyXmlEngine.metadata(original, "Test Device", "test/fingerprint")
        assertEquals(9, metadata.profileIds.size)
        assertTrue(metadata.endpointIds.contains("3:headphone"))
        assertEquals(4, metadata.tuningNames.size)
        assertTrue(metadata.tuningNames.any { it.contains("internal_speaker") })
    }

    @Test
    fun rejectsEntitiesInsteadOfResolvingThem() {
        val malicious = "<!DOCTYPE device_data [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>" + original.substringAfter("<device_data").let { "<device_data$it" }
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
            assertEquals(10, result.speaker.eqBands.size)
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
        }
    }

    @Test
    fun rejectsCrossedVirtualBassBands() {
        assertThrows(IllegalArgumentException::class.java) {
            OutputConfiguration(sourceBandLow = 200.0, sourceBandHigh = 100.0)
        }
    }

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

    private fun peakValues(root: Element): List<String> = root.descendants("peak-value").map { it.attribute("value") }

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
    override fun setIgnoringComments(ignoreComments: Boolean) { base.isIgnoringComments = ignoreComments }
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
