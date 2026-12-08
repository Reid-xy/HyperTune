package io.github.HyperTune.compose.backend

import java.math.BigDecimal
import org.w3c.dom.Element

/** Low-frequency tuning XML codec. It never creates missing source nodes. */
internal data class BassTuningXmlValues(
    val enhancer: BassEnhancerParameters,
    val extraction: BassExtractionParameters,
    val virtualBass: VirtualBassParameters,
    val virtualBassMix: VirtualBassMixParameters,
)

internal object DolbyBassTuningXmlCodec {
    fun read(data: Element?): BassTuningXmlValues {
        fun node(tag: String) = data?.elementChildren()?.firstOrNull { it.tagName == tag }
        fun value(tag: String, fallback: Double = 0.0) =
            node(tag)?.getAttribute("value")?.toDoubleOrNull() ?: fallback
        fun flag(tag: String) = node(tag)?.getAttribute("value")?.let {
            it.equals("true", true) || it == "1"
        } ?: false
        fun list(tag: String) = node(tag)?.getAttribute("value")?.split(',')
            ?.mapNotNull { it.trim().toDoubleOrNull() }.orEmpty()
        fun attr(tag: String, name: String, fallback: Double) =
            node(tag)?.getAttribute(name)?.toDoubleOrNull() ?: fallback

        val subgains = node("virtual-bass-subgains")
        return BassTuningXmlValues(
            enhancer = BassEnhancerParameters(
                boost = value("bass-enhancer-boost"),
                width = value("bass-enhancer-width"),
                cutoff = value("bass-enhancer-cutoff-frequency", 100.0),
            ),
            extraction = BassExtractionParameters(
                enabled = flag("bass-extraction-enable"),
                cutoff = value("bass-extraction-cutoff-frequency", 120.0),
            ),
            virtualBass = VirtualBassParameters(
                mode = value("virtual-bass-mode", 3.0).toInt().coerceIn(0, 4),
                gain = value("virtual-bass-overall-gain"),
                slopeGain = value("virtual-bass-slope-gain"),
                subgains = listOf("harmonic_2", "harmonic_3", "harmonic_4")
                    .map { subgains?.getAttribute(it)?.toDoubleOrNull() ?: 0.0 },
                harmonicGains = list("virtual-bass-harmgains"),
                compressorTuning = list("virtual-bass-compressor-tuning"),
                rolloffGain = value("virtual-bass-rolloff-gain"),
                sourceRange = FrequencyRange(
                    attr("virtual-bass-src-freqs", "frequency_low", 20.0),
                    attr("virtual-bass-src-freqs", "frequency_high", 120.0),
                ),
            ),
            virtualBassMix = VirtualBassMixParameters(
                mixRange = FrequencyRange(
                    attr("virtual-bass-mix-freqs", "frequency_low", 20.0),
                    attr("virtual-bass-mix-freqs", "frequency_high", 120.0),
                ),
                mixFrequencies = list("virtual-bass-mix-frequency"),
                hybridGains = list("virtual-bass-hybgains"),
                blendLinearGain = value("virtual-bass-blend-linear-gain"),
                blendLinearSeparated = list("virtual-bass-blend-linear-gain-separated"),
            ),
        )
    }

    /** Returns true only for nodes owned by this codec. */
    fun write(element: Element, parameters: TuningParameters): Boolean {
        val enhancer = parameters.bassEnhancerModel()
        val extraction = parameters.bassExtractionModel()
        val virtualBass = parameters.virtualBassModel()
        val mix = parameters.virtualBassMixModel()
        when (element.tagName) {
            "bass-enhancer-boost" -> element.put(enhancer.boost)
            "bass-enhancer-width" -> element.put(enhancer.width)
            "bass-enhancer-cutoff-frequency" -> element.put(enhancer.cutoff)
            "bass-extraction-cutoff-frequency" -> element.put(extraction.cutoff)
            "bass-extraction-enable" -> element.put(extraction.enabled)
            "virtual-bass-mode" -> element.put(virtualBass.mode)
            "virtual-bass-overall-gain" -> element.put(virtualBass.gain)
            "virtual-bass-slope-gain" -> element.put(virtualBass.slopeGain)
            "virtual-bass-src-freqs" -> {
                element.setAttribute("frequency_low", encode(virtualBass.sourceRange.low))
                element.setAttribute("frequency_high", encode(virtualBass.sourceRange.high))
            }
            "virtual-bass-mix-freqs" -> {
                element.setAttribute("frequency_low", encode(mix.mixRange.low))
                element.setAttribute("frequency_high", encode(mix.mixRange.high))
            }
            "virtual-bass-subgains" -> listOf("harmonic_2", "harmonic_3", "harmonic_4")
                .forEachIndexed { index, key ->
                    virtualBass.subgains.getOrNull(index)?.let { element.setAttribute(key, encode(it)) }
                }
            "virtual-bass-harmgains" -> element.put(virtualBass.harmonicGains)
            "virtual-bass-compressor-tuning" -> element.put(virtualBass.compressorTuning)
            "virtual-bass-hybgains" -> element.put(mix.hybridGains)
            "virtual-bass-rolloff-gain" -> element.put(virtualBass.rolloffGain)
            "virtual-bass-blend-linear-gain" -> element.put(mix.blendLinearGain)
            "virtual-bass-blend-linear-gain-separated" -> element.put(mix.blendLinearSeparated)
            "virtual-bass-mix-frequency" -> element.put(mix.mixFrequencies)
            else -> return false
        }
        return true
    }

    private fun encode(value: Double): String {
        require(value.isFinite()) { "XML 参数不能是 NaN 或无穷大" }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }
    private fun Element.put(value: Boolean) = setAttribute("value", if (value) "true" else "false")
    private fun Element.put(value: Int) = setAttribute("value", value.toString())
    private fun Element.put(value: Double) = setAttribute("value", encode(value))
    private fun Element.put(values: List<Double>) = setAttribute("value", values.joinToString(",") { encode(it) })
    private fun Element.elementChildren(): List<Element> = buildList {
        for (index in 0 until childNodes.length) (childNodes.item(index) as? Element)?.let(::add)
    }
}
