package io.github.HyperTune.compose.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class DolbyCapabilityDiscoveryTest {
    @Test
    fun detectsAvailableParametersFromRealDaxSample() {
        val xml = java.io.File("dax-default(2).xml").takeIf { it.exists() }?.readText()
            ?: """<device_data><profile id="0"><data>
                <bass-extraction-enable value="false"/>
                <virtual-bass-mode value="4"/>
                <virtual-bass-src-freqs frequency_low="35" frequency_high="160"/>
                <virtual-bass-harmgains value="1,2,3"/>
                <virtual-bass-mix-frequency value="30,1000"/>
            </data></profile></device_data>"""
        val result = DolbyCapabilityDetector.detect(
            listOf(CapabilityXmlInput("main", ConfigFileRole.PROFILE, xml)),
            rootAvailable = true,
            nowEpochMillis = 123L,
            scanId = "test",
        )
        assertEquals("test", result.scanId)
        assertEquals(CapabilityStatus.AVAILABLE, result.parameters.getValue("virtual-bass-mode").status)
        assertEquals(CapabilityStatus.AVAILABLE, result.parameters.getValue("virtual-bass-src-freqs").status)
        assertEquals(CapabilityStatus.AVAILABLE, result.parameters.getValue("virtual-bass-harmgains").status)
    }

    @Test
    fun detectsMbdrcControlsIndividuallyAndOmitsMissingOnes() {
        val xml = """<device_data><profile><data>
            <bass-mbdrc-enable value="true"/>
            <bass-mbdrc-tuning value="1,2,3"/>
        </data></profile></device_data>"""
        val result = DolbyCapabilityDetector.detect(
            listOf(CapabilityXmlInput("main", ConfigFileRole.PROFILE, xml)),
            rootAvailable = true,
        )
        assertEquals(CapabilityStatus.AVAILABLE, result.parameters.getValue("bass-mbdrc-enable").status)
        assertEquals(CapabilityStatus.AVAILABLE, result.parameters.getValue("bass-mbdrc-tuning").status)
        assertEquals(CapabilityStatus.UNSUPPORTED, result.parameters.getValue("full-mbdrc-band-group").status)
        assertEquals(CapabilityStatus.UNSUPPORTED, result.parameters.getValue("mid-treble-mbdrc-enable").status)
    }

    @Test
    fun doesNotTreatReadFailureAsUnsupported() {
        val result = DolbyCapabilityDetector.detect(
            listOf(CapabilityXmlInput("broken", ConfigFileRole.UNKNOWN, null, "permission denied")),
            rootAvailable = true,
        )
        assertEquals(CapabilityStatus.READ_FAILED, result.parameters.getValue("virtual-bass-mode").status)
        assertTrue(result.diagnostics.any { it.code == "READ_FAILED" })
    }

    @Test
    fun marksPartialWhenParameterIsMissingFromOneConfig() {
        val withParameter = """<device_data><profile><data><bass-enhancer-width value="16"/></data></profile></device_data>"""
        val withoutParameter = """<device_data><profile><data/></profile></device_data>"""
        val result = DolbyCapabilityDetector.detect(
            listOf(
                CapabilityXmlInput("a", ConfigFileRole.PROFILE, withParameter),
                CapabilityXmlInput("b", ConfigFileRole.PROFILE, withoutParameter),
            ),
            rootAvailable = true,
        )
        val capability = result.parameters.getValue("bass-enhancer-width")
        assertEquals(CapabilityStatus.PARTIAL, capability.status)
        assertEquals(setOf("a"), capability.presentConfigIds)
        assertEquals(setOf("b"), capability.missingConfigIds)
    }

    @Test
    fun capabilitySnapshotPersistsAndRestoresUiVisibilityEvidence() {
        val xml = """<device_data><profile><data>
            <bass-enhancer-boost value="12"/>
            <bass-mbdrc-enable value="true"/>
            <bass-mbdrc-tuning value="1,2,3"/>
        </data></profile></device_data>"""
        val original = DolbyCapabilityDetector.detect(
            listOf(CapabilityXmlInput("original", ConfigFileRole.PROFILE, xml)),
            rootAvailable = true,
            scanId = "persisted-test",
        )
        val restored = CapabilitySnapshot.fromJson(original.toJson())!!
        assertTrue(restored.hasFeature("bass-enhancer"))
        assertTrue(restored.hasParameter("bass-mbdrc-enable"))
        assertTrue(restored.hasParameter("bass-mbdrc-tuning"))
        assertTrue(!restored.hasParameter("mid-treble-mbdrc-enable"))
        assertEquals(original.scanId, restored.scanId)
    }

    @Test
    fun rejectsInvalidFrequencyRangeWithoutRepairingIt() {
        val xml = """<device_data><profile><data>
            <virtual-bass-src-freqs frequency_low="160" frequency_high="35"/>
        </data></profile></device_data>"""
        val result = DolbyCapabilityDetector.detect(
            listOf(CapabilityXmlInput("a", ConfigFileRole.PROFILE, xml)),
            rootAvailable = true,
        )
        assertEquals(CapabilityStatus.INVALID_STRUCTURE, result.parameters.getValue("virtual-bass-src-freqs").status)
    }
}
