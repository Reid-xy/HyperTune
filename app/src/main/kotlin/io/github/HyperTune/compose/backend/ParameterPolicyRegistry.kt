package io.github.HyperTune.compose.backend

/** XML 写回策略；未迁移字段继续沿用旧引擎的 neutralize 默认分支。 */
internal enum class ParameterWritePolicy { EDITABLE, PRESERVE, NEUTRALIZE, FORCE_VALUE, READ_ONLY }

/**
 * Dolby XML 写回策略集中表。
 * 这里的集合逐项沿用原 DolbyXmlEngine，拆分本身不改变任何既有字段策略。
 * 注意：当前旧引擎对保护集之外的 endpoint/tuning 子节点执行 neutralizeValue，
 * 因此这里的 fallback 也明确表示 NEUTRALIZE，不擅自改成 PRESERVE。
 */
internal object ParameterPolicyRegistry {
    val protectedEndpointValues: Set<String> = setOf(
        "include", "peak-value",
        "advanced-headphone-virtualizer-rendering-config",
        "advanced-headphone-virtualizer-rendering-config-for-concert-hall",
        "advanced-headphone-virtualizer-rendering-config-for-living-room",
        "advanced-speaker-virtualizer-rendering-config",
        "headphone-virtualizer-mode",
        "surround-decoder-diffuse-relocating-to-front-amount",
        "advanced-headphone-virtualizer-lr-angle",
    )
    val protectedTuningValues: Set<String> = setOf(
        "output-mode", "audio-optimizer-bands",
        "virtual-bass-hybgains", "virtual-bass-slope-gain",
        "advanced-speaker-virtualizer-rendering-config",
    )

    fun endpointPolicy(tag: String): ParameterWritePolicy =
        if (tag in protectedEndpointValues) ParameterWritePolicy.PRESERVE else ParameterWritePolicy.NEUTRALIZE

    fun tuningPolicy(tag: String): ParameterWritePolicy =
        if (tag in protectedTuningValues) ParameterWritePolicy.PRESERVE else ParameterWritePolicy.NEUTRALIZE
}
