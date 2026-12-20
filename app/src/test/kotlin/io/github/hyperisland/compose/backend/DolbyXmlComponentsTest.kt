package io.github.HyperTune.compose.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyXmlComponentsTest {
    @Test
    fun parserRejectsDoctypeAndOversizedInput() {
        assertThrows(IllegalArgumentException::class.java) {
            DolbyXmlParser.parse("<!DOCTYPE device_data [<!ENTITY x 'boom'>]><device_data>&x;</device_data>")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DolbyXmlParser.parse(" ".repeat(4 * 1024 * 1024 + 1))
        }
    }

    @Test
    fun writerRoundTripsUnknownNodesAttributesAndComments() {
        val source = """<?xml version="1.0"?><device_data vendor="keep"><!--keep-comment--><profile id="1"><data><unknown custom="untouched" value="7"/></data></profile></device_data>"""
        val document = DolbyXmlParser.parse(source)
        val result = DolbyXmlWriter.serialize(document)
        val reparsed = DolbyXmlParser.parse(result)
        assertEquals("keep", reparsed.documentElement.getAttribute("vendor"))
        assertEquals("untouched", reparsed.getElementsByTagName("unknown").item(0).attributes.getNamedItem("custom").nodeValue)
        assertTrue(result.contains("keep-comment"))
    }

    @Test
    fun policyRegistryRetainsLegacyProtectedFieldsAndNeutralizesOthers() {
        assertEquals(ParameterWritePolicy.PRESERVE, ParameterPolicyRegistry.endpointPolicy("include"))
        assertEquals(ParameterWritePolicy.PRESERVE, ParameterPolicyRegistry.tuningPolicy("virtual-bass-hybgains"))
        assertEquals(ParameterWritePolicy.NEUTRALIZE, ParameterPolicyRegistry.endpointPolicy("unknown-existing-field"))
        assertEquals(ParameterWritePolicy.NEUTRALIZE, ParameterPolicyRegistry.tuningPolicy("unknown-existing-field"))
        assertEquals("旧引擎默认分支是归零策略", ParameterWritePolicy.NEUTRALIZE, ParameterPolicyRegistry.tuningPolicy("unknown-existing-field"))
    }
}
