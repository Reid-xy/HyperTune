package io.github.HyperTune.compose.backend

import org.w3c.dom.Element

/** Typed view of the three MBDRC arrays and the two enable flags. */
internal data class MbdrcParameters(
    val fullBandGroup: List<Double>,
    val bassEnabled: Boolean,
    val bassTuning: List<Double>,
    val midTrebleEnabled: Boolean,
    val midTrebleTuning: List<Double>,
)

/** Reads and writes only existing MBDRC elements; it never creates device capabilities. */
internal object DolbyMbdrcXmlCodec {
    fun read(data: Element?): MbdrcParameters {
        fun node(tag: String) = data?.childElements()?.firstOrNull { it.tagName == tag }
        fun values(tag: String) = node(tag)?.getAttribute("value")
            ?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() }.orEmpty()
        fun enabled(tag: String) = node(tag)?.getAttribute("value")?.trim()?.let {
            it.equals("true", ignoreCase = true) || it == "1"
        } ?: false
        return MbdrcParameters(
            fullBandGroup = values("full-mbdrc-band-group"),
            bassEnabled = enabled("bass-mbdrc-enable"),
            bassTuning = values("bass-mbdrc-tuning"),
            midTrebleEnabled = enabled("mid-treble-mbdrc-enable"),
            midTrebleTuning = values("mid-treble-mbdrc-tuning"),
        )
    }

    /** Returns true when [element] is an MBDRC field and has been written. */
    fun write(element: Element, parameters: TuningParameters): Boolean {
        val value = when (element.tagName) {
            "full-mbdrc-band-group" -> parameters.fullMbdrcBandGroup.joinToString(",") { encode(it) }
            "bass-mbdrc-enable" -> parameters.bassMbdrcEnable.toString()
            "bass-mbdrc-tuning" -> parameters.bassMbdrcTuning.joinToString(",") { encode(it) }
            "mid-treble-mbdrc-enable" -> parameters.midTrebleMbdrcEnable.toString()
            "mid-treble-mbdrc-tuning" -> parameters.midTrebleMbdrcTuning.joinToString(",") { encode(it) }
            else -> return false
        }
        element.setAttribute("value", value)
        return true
    }

    private fun encode(value: Double): String {
        require(value.isFinite()) { "MBDRC 参数不能是 NaN 或无穷大" }
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }

    private fun Element.childElements(): List<Element> = buildList {
        for (index in 0 until childNodes.length) {
            val child = childNodes.item(index)
            if (child is Element) add(child)
        }
    }
}
