package io.github.HyperTune.compose.backend

import org.junit.Assert.assertEquals
import org.junit.Test

class TuningModelsTest {
    @Test
    fun structuredBassModelsRoundTripThroughLegacyCompatibilityModel() {
        val original = TuningParameters(
            bassExtractionEnable = true,
            bassBoost = 3.5,
            bassWidth = 2.25,
            bassEnhancerCutoff = 87.0,
            bassExtractionCutoff = 113.0,
            virtualBassGain = 4.0,
            slopeGain = 1.5,
            harmonic2 = 2.0,
            harmonic3 = 3.0,
            harmonic4 = 4.0,
            harmgains = listOf(1.0, 2.0, 3.0, 4.0, 5.0),
            compressorTuning = listOf(6.0, 7.0, 8.0),
            hybgains = listOf(9.0, 10.0),
            sourceBandLow = 25.0,
            sourceBandHigh = 160.0,
            mixBandLow = 32.0,
            mixBandHigh = 125.0,
            mixFrequencies = listOf(11.0, 12.0),
            rolloffGain = 13.0,
            blendLinearGain = 14.0,
            blendLinearSeparated = listOf(15.0, 16.0),
            virtualBassMode = 4,
        )

        val reconstructed = original
            .withBassEnhancer(original.bassEnhancerModel())
            .withBassExtraction(original.bassExtractionModel())
            .withVirtualBass(original.virtualBassModel())
            .withVirtualBassMix(original.virtualBassMixModel())

        assertEquals(original, reconstructed)
        assertEquals(5, reconstructed.virtualBassModel().harmonicGains.size)
        assertEquals(3, reconstructed.virtualBassModel().compressorTuning.size)
        assertEquals(2, reconstructed.virtualBassMixModel().hybridGains.size)
        assertEquals(FrequencyRange(25.0, 160.0), reconstructed.virtualBassModel().sourceRange)
        assertEquals(FrequencyRange(32.0, 125.0), reconstructed.virtualBassMixModel().mixRange)
    }
}
