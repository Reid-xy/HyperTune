package io.github.HyperTune.compose.backend

import org.w3c.dom.Element
import org.json.JSONArray
import org.json.JSONObject

/**
 * Capability discovery v1.
 *
 * This layer is intentionally read-only: it never creates XML nodes and never writes a
 * configuration. CapabilitySnapshot is persisted and consumed by UI visibility gates;
 * DolbyCapabilities remains only as a compatibility projection for older page groups.
 */
internal enum class CapabilityStatus {
    AVAILABLE,
    READ_ONLY,
    PARTIAL,
    UNSUPPORTED,
    INVALID_STRUCTURE,
    READ_FAILED,
    UNKNOWN,
}

internal enum class ConfigFileRole {
    PROFILE,
    TUNING,
    PRESET,
    UNKNOWN,
}

internal data class CapabilityConfigFile(
    val configId: String,
    val role: ConfigFileRole,
    val readable: Boolean,
    val parseable: Boolean,
    val fingerprint: String? = null,
    val error: String? = null,
)

internal data class CapabilityDiagnostic(
    val configId: String,
    val parameterId: String?,
    val code: String,
    val message: String,
)

internal data class ParameterCapability(
    val parameterId: String,
    val status: CapabilityStatus,
    val presentConfigIds: Set<String> = emptySet(),
    val missingConfigIds: Set<String> = emptySet(),
    val reason: String? = null,
)

internal data class CapabilitySnapshot(
    val scanId: String,
    val scannedAtEpochMillis: Long,
    val rootAvailable: Boolean,
    val dolbyEnvironmentFound: Boolean,
    val configFiles: List<CapabilityConfigFile>,
    val parameters: Map<String, ParameterCapability>,
    val diagnostics: List<CapabilityDiagnostic>,
) {
    /** A parameter is exposed only when the original configuration contains a valid node. */
    fun hasParameter(id: String): Boolean = parameters[id]?.presentConfigIds?.isNotEmpty() == true

    fun hasFeature(featureId: String): Boolean = ParameterSchemaRegistry.all
        .asSequence().filter { it.featureId == featureId }.any { hasParameter(it.id) }

    fun toJson(): JSONObject = JSONObject().apply {
        put("scanId", scanId)
        put("scannedAt", scannedAtEpochMillis)
        put("rootAvailable", rootAvailable)
        put("dolbyEnvironmentFound", dolbyEnvironmentFound)
        put("configFiles", JSONArray().apply {
            configFiles.forEach { file -> put(JSONObject()
                .put("id", file.configId).put("role", file.role.name)
                .put("readable", file.readable).put("parseable", file.parseable)
                .put("fingerprint", file.fingerprint).put("error", file.error)) }
        })
        put("parameters", JSONObject().apply {
            parameters.forEach { (id, value) -> put(id, JSONObject()
                .put("status", value.status.name)
                .put("present", JSONArray(value.presentConfigIds.toList()))
                .put("missing", JSONArray(value.missingConfigIds.toList()))
                .put("reason", value.reason)) }
        })
        put("diagnostics", JSONArray().apply {
            diagnostics.forEach { item -> put(JSONObject().put("configId", item.configId)
                .put("parameterId", item.parameterId).put("code", item.code).put("message", item.message)) }
        })
    }

    companion object {
        fun fromJson(json: JSONObject?): CapabilitySnapshot? = json?.let { source -> runCatching {
            val files = source.optJSONArray("configFiles") ?: JSONArray()
            val configs = (0 until files.length()).mapNotNull { index -> files.optJSONObject(index)?.let { file ->
                CapabilityConfigFile(file.optString("id"),
                    runCatching { ConfigFileRole.valueOf(file.optString("role")) }.getOrDefault(ConfigFileRole.UNKNOWN),
                    file.optBoolean("readable"), file.optBoolean("parseable"),
                    file.optString("fingerprint").takeIf(String::isNotBlank),
                    file.optString("error").takeIf(String::isNotBlank))
            } }
            val paramsJson = source.optJSONObject("parameters") ?: JSONObject()
            val params = paramsJson.keys().asSequence().mapNotNull { id -> paramsJson.optJSONObject(id)?.let { value ->
                val present = value.optJSONArray("present") ?: JSONArray()
                val missing = value.optJSONArray("missing") ?: JSONArray()
                id to ParameterCapability(id,
                    runCatching { CapabilityStatus.valueOf(value.optString("status")) }.getOrDefault(CapabilityStatus.UNKNOWN),
                    (0 until present.length()).mapNotNull { present.optString(it).takeIf(String::isNotBlank) }.toSet(),
                    (0 until missing.length()).mapNotNull { missing.optString(it).takeIf(String::isNotBlank) }.toSet(),
                    value.optString("reason").takeIf(String::isNotBlank))
            } }.toMap()
            val diagnosticArray = source.optJSONArray("diagnostics") ?: JSONArray()
            val diagnosticItems = (0 until diagnosticArray.length()).mapNotNull { diagnosticArray.optJSONObject(it)?.let { d ->
                CapabilityDiagnostic(d.optString("configId"), d.optString("parameterId").takeIf(String::isNotBlank), d.optString("code"), d.optString("message"))
            } }
            CapabilitySnapshot(source.optString("scanId"), source.optLong("scannedAt"),
                source.optBoolean("rootAvailable"), source.optBoolean("dolbyEnvironmentFound"), configs, params, diagnosticItems)
        }.getOrNull() }
    }
}

/** An XML payload already read by the repository; I/O and Root remain outside this detector. */
internal data class CapabilityXmlInput(
    val configId: String,
    val role: ConfigFileRole,
    val xml: String?,
    val readError: String? = null,
    val fingerprint: String? = null,
)

internal enum class ParameterValueType { BOOLEAN, INTEGER, NUMBER, FREQUENCY_RANGE, NUMBER_LIST, PAIR }

internal data class ParameterSchema(
    val id: String,
    val xmlTag: String,
    val valueType: ParameterValueType,
    val expectedAttributes: Set<String> = emptySet(),
    val requiredAttributes: Set<String> = emptySet(),
    val featureId: String,
    val editableWhenValid: Boolean = true,
)

/**
 * Registry contains individually addressable controls currently migrated to capability-driven UI.
 * Unknown units and unverified ranges are deliberately not encoded here.
 */
internal object ParameterSchemaRegistry {
    val all: List<ParameterSchema> = listOf(
        ParameterSchema("bass-enhancer-enable", "bass-enhancer-enable", ParameterValueType.BOOLEAN, setOf("value"), setOf("value"), "bass-enhancer"),
        ParameterSchema("bass-extraction-enable", "bass-extraction-enable", ParameterValueType.BOOLEAN, setOf("value"), setOf("value"), "bass-extraction"),
        ParameterSchema("bass-extraction-cutoff-frequency", "bass-extraction-cutoff-frequency", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "bass-extraction"),
        ParameterSchema("bass-enhancer-boost", "bass-enhancer-boost", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "bass-enhancer"),
        ParameterSchema("bass-enhancer-cutoff-frequency", "bass-enhancer-cutoff-frequency", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "bass-enhancer"),
        ParameterSchema("bass-enhancer-width", "bass-enhancer-width", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "bass-enhancer"),
        ParameterSchema("virtual-bass-process-enable", "virtual-bass-process-enable", ParameterValueType.BOOLEAN, setOf("value"), setOf("value"), "virtual-bass"),
        ParameterSchema("virtual-bass-mode", "virtual-bass-mode", ParameterValueType.INTEGER, setOf("value"), setOf("value"), "virtual-bass"),
        ParameterSchema("virtual-bass-overall-gain", "virtual-bass-overall-gain", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "virtual-bass"),
        ParameterSchema("virtual-bass-slope-gain", "virtual-bass-slope-gain", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "virtual-bass"),
        ParameterSchema("virtual-bass-rolloff-gain", "virtual-bass-rolloff-gain", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "virtual-bass"),
        ParameterSchema("virtual-bass-src-freqs", "virtual-bass-src-freqs", ParameterValueType.FREQUENCY_RANGE, setOf("frequency_low", "frequency_high"), setOf("frequency_low", "frequency_high"), "virtual-bass"),
        ParameterSchema("virtual-bass-subgains", "virtual-bass-subgains", ParameterValueType.NUMBER_LIST, setOf("harmonic_2", "harmonic_3", "harmonic_4"), setOf("harmonic_2", "harmonic_3", "harmonic_4"), "virtual-bass"),
        ParameterSchema("virtual-bass-harmgains", "virtual-bass-harmgains", ParameterValueType.NUMBER_LIST, featureId = "virtual-bass"),
        ParameterSchema("virtual-bass-compressor-tuning", "virtual-bass-compressor-tuning", ParameterValueType.NUMBER_LIST, featureId = "virtual-bass"),
        ParameterSchema("virtual-bass-mix-freqs", "virtual-bass-mix-freqs", ParameterValueType.FREQUENCY_RANGE, setOf("frequency_low", "frequency_high"), setOf("frequency_low", "frequency_high"), "virtual-bass-mix"),
        ParameterSchema("virtual-bass-mix-frequency", "virtual-bass-mix-frequency", ParameterValueType.PAIR, setOf("value"), setOf("value"), "virtual-bass-mix"),
        ParameterSchema("virtual-bass-hybgains", "virtual-bass-hybgains", ParameterValueType.NUMBER_LIST, featureId = "virtual-bass-mix"),
        ParameterSchema("virtual-bass-blend-linear-gain", "virtual-bass-blend-linear-gain", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "virtual-bass-mix"),
        ParameterSchema("virtual-bass-blend-linear-gain-separated", "virtual-bass-blend-linear-gain-separated", ParameterValueType.PAIR, setOf("value"), setOf("value"), "virtual-bass-mix"),
        ParameterSchema("volmax-boost", "volmax-boost", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "volume-boost"),
        ParameterSchema("regulator-enable", "regulator-enable", ParameterValueType.BOOLEAN, setOf("value"), setOf("value"), "regulator"),
        ParameterSchema("regulator-speaker-dist-enable", "regulator-speaker-dist-enable", ParameterValueType.BOOLEAN, setOf("value"), setOf("value"), "regulator-speaker-distance"),
        ParameterSchema("regulator-sibilance-suppress-enable", "regulator-sibilance-suppress-enable", ParameterValueType.BOOLEAN, setOf("value"), setOf("value"), "regulator-sibilance"),
        ParameterSchema("regulator-aerophone-suppress-enable", "regulator-aerophone-suppress-enable", ParameterValueType.BOOLEAN, setOf("value"), setOf("value"), "regulator-aerophone"),
        ParameterSchema("regulator-timbre-preservation", "regulator-timbre-preservation", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "regulator"),
        ParameterSchema("regulator-stress-amount", "regulator-stress-amount", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "regulator"),
        ParameterSchema("regulator-distortion-slope", "regulator-distortion-slope", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "regulator"),
        ParameterSchema("regulator-aerophone-suppress-amount", "regulator-aerophone-suppress-amount", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "regulator-aerophone"),
        ParameterSchema("regulator-sibilance-suppress-amounts-left", "regulator-sibilance-suppress-amounts-left", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "regulator-sibilance"),
        ParameterSchema("regulator-sibilance-suppress-amounts-right", "regulator-sibilance-suppress-amounts-right", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "regulator-sibilance"),
        ParameterSchema("regulator-sibilance-suppress-amounts-left-surround", "regulator-sibilance-suppress-amounts-left-surround", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "regulator-sibilance"),
        ParameterSchema("regulator-sibilance-suppress-amounts-right-surround", "regulator-sibilance-suppress-amounts-right-surround", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "regulator-sibilance"),
        ParameterSchema("dynamic-speaker-optimization-amount", "dynamic-speaker-optimization-amount", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "regulator-speaker-distance"),
        ParameterSchema("dynamic-speaker-optimization-speaker-interval", "dynamic-speaker-optimization-speaker-interval", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "regulator-speaker-distance"),
        // 虚拟器（tuning 级）：模式 + 五个扬声器角度，统一挂 speaker-virtualizer feature。
        ParameterSchema("speaker-virtualizer-mode", "speaker-virtualizer-mode", ParameterValueType.INTEGER, setOf("value"), setOf("value"), "speaker-virtualizer"),
        ParameterSchema("virtualizer-front-speaker-angle", "virtualizer-front-speaker-angle", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "speaker-virtualizer"),
        ParameterSchema("virtualizer-height-speaker-angle", "virtualizer-height-speaker-angle", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "speaker-virtualizer"),
        ParameterSchema("virtualizer-rear-height-speaker-angle", "virtualizer-rear-height-speaker-angle", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "speaker-virtualizer"),
        ParameterSchema("virtualizer-surround-speaker-angle", "virtualizer-surround-speaker-angle", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "speaker-virtualizer"),
        ParameterSchema("virtualizer-rear-surround-speaker-angle", "virtualizer-rear-surround-speaker-angle", ParameterValueType.NUMBER, setOf("value"), setOf("value"), "speaker-virtualizer"),
        ParameterSchema("full-mbdrc-band-group", "full-mbdrc-band-group", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "mbdrc-full"),
        ParameterSchema("bass-mbdrc-enable", "bass-mbdrc-enable", ParameterValueType.BOOLEAN, setOf("value"), setOf("value"), "mbdrc-bass"),
        ParameterSchema("bass-mbdrc-tuning", "bass-mbdrc-tuning", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "mbdrc-bass"),
        ParameterSchema("mid-treble-mbdrc-enable", "mid-treble-mbdrc-enable", ParameterValueType.BOOLEAN, setOf("value"), setOf("value"), "mbdrc-mid-treble"),
        ParameterSchema("mid-treble-mbdrc-tuning", "mid-treble-mbdrc-tuning", ParameterValueType.NUMBER_LIST, setOf("value"), setOf("value"), "mbdrc-mid-treble"),
    )

    private val byId = all.associateBy { it.id }
    fun get(id: String): ParameterSchema? = byId[id]
}

internal object DolbyCapabilityDetector {
    private data class ParsedInput(val input: CapabilityXmlInput, val root: Element)

    fun detect(
        inputs: List<CapabilityXmlInput>,
        rootAvailable: Boolean,
        nowEpochMillis: Long = System.currentTimeMillis(),
        scanId: String = java.util.UUID.randomUUID().toString(),
    ): CapabilitySnapshot {
        val diagnostics = mutableListOf<CapabilityDiagnostic>()
        val parsed = mutableListOf<ParsedInput>()
        val fileStates = inputs.map { input ->
            when {
                input.xml == null -> {
                    diagnostics += CapabilityDiagnostic(input.configId, null, "READ_FAILED", input.readError ?: "配置文件读取失败")
                    CapabilityConfigFile(input.configId, input.role, false, false, input.fingerprint, input.readError)
                }
                else -> runCatching { parse(input.xml) }.fold(
                    onSuccess = { root ->
                        parsed += ParsedInput(input, root)
                        CapabilityConfigFile(input.configId, input.role, true, true, input.fingerprint)
                    },
                    onFailure = { error ->
                        val message = error.message ?: error.javaClass.simpleName
                        diagnostics += CapabilityDiagnostic(input.configId, null, "XML_PARSE_FAILED", message)
                        CapabilityConfigFile(input.configId, input.role, true, false, input.fingerprint, message)
                    },
                )
            }
        }

        val parameters = ParameterSchemaRegistry.all.associate { schema ->
            val found = mutableSetOf<String>()
            val absent = mutableSetOf<String>()
            var invalid = false
            parsed.forEach { item ->
                val matches = item.root.getElementsByTagName(schema.xmlTag)
                if (matches.length == 0) {
                    absent += item.input.configId
                } else {
                    val valid = (0 until matches.length).all { index ->
                        val node = matches.item(index)
                        node is Element && isValid(node, schema)
                    }
                    if (valid) found += item.input.configId else {
                        invalid = true
                        diagnostics += CapabilityDiagnostic(
                            item.input.configId, schema.id, "INVALID_STRUCTURE",
                            "节点 ${schema.xmlTag} 存在，但数据结构或数值格式不符合 schema",
                        )
                    }
                }
            }
            val failedIds = fileStates.filter { !it.readable || !it.parseable }.map { it.configId }.toSet()
            val status = when {
                !rootAvailable -> CapabilityStatus.UNKNOWN
                parsed.isEmpty() && failedIds.isNotEmpty() -> CapabilityStatus.READ_FAILED
                invalid -> CapabilityStatus.INVALID_STRUCTURE
                found.isEmpty() && failedIds.isNotEmpty() -> CapabilityStatus.UNKNOWN
                found.isEmpty() -> CapabilityStatus.UNSUPPORTED
                absent.isNotEmpty() || failedIds.isNotEmpty() -> CapabilityStatus.PARTIAL
                !schema.editableWhenValid -> CapabilityStatus.READ_ONLY
                else -> CapabilityStatus.AVAILABLE
            }
            schema.id to ParameterCapability(
                parameterId = schema.id,
                status = status,
                presentConfigIds = found,
                missingConfigIds = absent + failedIds,
                reason = when (status) {
                    CapabilityStatus.PARTIAL -> "仅部分配置文件具备该参数"
                    CapabilityStatus.INVALID_STRUCTURE -> "节点存在但结构无效"
                    CapabilityStatus.READ_FAILED -> "配置文件读取或解析失败，不能判定为不支持"
                    CapabilityStatus.UNKNOWN -> if (!rootAvailable) "Root 不可用，尚未读取配置文件" else "检测证据不足"
                    else -> null
                },
            )
        }

        return CapabilitySnapshot(
            scanId = scanId,
            scannedAtEpochMillis = nowEpochMillis,
            rootAvailable = rootAvailable,
            dolbyEnvironmentFound = parsed.isNotEmpty(),
            configFiles = fileStates,
            parameters = parameters,
            diagnostics = diagnostics,
        )
    }

    private fun isValid(element: Element, schema: ParameterSchema): Boolean {
        if (schema.requiredAttributes.any { !element.hasAttribute(it) }) return false
        return when (schema.valueType) {
            ParameterValueType.BOOLEAN -> element.getAttribute("value").lowercase() in setOf("true", "false", "1", "0")
            ParameterValueType.INTEGER -> element.getAttribute("value").toIntOrNull() != null
            ParameterValueType.NUMBER -> element.getAttribute("value").toDoubleOrNull()?.isFinite() == true
            ParameterValueType.FREQUENCY_RANGE -> {
                val low = element.getAttribute("frequency_low").toDoubleOrNull()
                val high = element.getAttribute("frequency_high").toDoubleOrNull()
                low?.isFinite() == true && high?.isFinite() == true && low <= high
            }
            ParameterValueType.NUMBER_LIST -> {
                if (element.hasAttribute("value")) {
                    val raw = element.getAttribute("value")
                    raw.isNotBlank() && raw.split(',').all { it.trim().toDoubleOrNull()?.isFinite() == true }
                } else {
                    schema.requiredAttributes.all { element.hasAttribute(it) } &&
                        schema.requiredAttributes.all { element.getAttribute(it).toDoubleOrNull()?.isFinite() == true }
                }
            }
            ParameterValueType.PAIR -> {
                val raw = element.getAttribute("value")
                raw.split(',').size == 2 && raw.split(',').all { it.trim().toDoubleOrNull()?.isFinite() == true }
            }
        }
    }

    private fun parse(xml: String): Element {
        // 复用项目统一的 DolbyXmlParser：它的 setFeature / setXIncludeAware 全部包在 runCatching 中，
        // 兼容 Android 的 DocumentBuilderFactory（不支持 setXIncludeAware，裸调用会抛异常导致解析 100% 失败）。
        // 切勿在此重复 newInstance + 裸 setFeature —— 那会让能力快照在真机上恒为空。
        val root = DolbyXmlParser.parse(xml).documentElement
        require(root.tagName == "device_data") { "不是有效的 DAX device_data 配置" }
        return root
    }
}
