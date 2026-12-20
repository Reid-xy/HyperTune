package io.github.HyperTune.compose.backend

import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.roundToInt
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * 只修改 DAX 参数节点，不用正则跨段替换。设备 ID、版本、端点声明、输出路由矩阵保持原样。
 *
 * 维度划分：
 * - 场景级参数（dialog-*、bass-enhancer-enable、virtual-bass-process-enable、
 *   surround-decoder-enable、surround-boost、virtualizer-enable、volmax-boost）按 Profile 独立读写，
 *   写回时只改命中目标 id 的 profile。
 * - Tuning 级参数（bass-boost、虚拟低音细节、环绕角度、EQ）一套写所有 tuning，不跟场景走。
 */
internal object DolbyXmlEngine {
    private val protectedEndpointValues = ParameterPolicyRegistry.protectedEndpointValues
    private val protectedTuningValues = ParameterPolicyRegistry.protectedTuningValues

    /**
     * 首次读取用户原厂配置时的强制改写（仅此一次，结果直接写入原厂备份）：
     * - audio-optimizer-bands：保留原厂频段与增益，用户可在「扬声器校正」中独立调整。
     * - regulator-tuning：每个 band_regulator 的 threshold_low / threshold_high 写 0，
     *   isolated_band 写 false（关闭）。
     * 改写后的 XML 成为原厂备份，因此后续写入工作配置与「恢复原厂」都基于这份值。
     */
    fun forceFirstReadOverrides(xml: String): String {
        val document = DolbyXmlParser.parse(xml)
        val root = document.documentElement
        require(root.tagName == "device_data") { "不是有效的 DAX device_data 配置" }
        root.descendants("band_regulator").forEach { band ->
            if (band.hasAttribute("threshold_low")) band.setAttribute("threshold_low", "0")
            if (band.hasAttribute("threshold_high")) band.setAttribute("threshold_high", "0")
            if (band.hasAttribute("isolated_band")) band.setAttribute("isolated_band", "false")
        }
        applyForcedValues(root)
        return DolbyXmlWriter.serialize(document)
    }

    /**
     * 用户指定的隐藏强制值（UI 不暴露，每次写入都强制覆盖）：
     * - audio-optimizer-enable：强制开启；
     * - complex-equalizer / subband-high-pass-filter / subband-parametric-equalizer /
     *   high-pass-filter 四个 enable：强制关闭；
     * - mix_matrix 下全部 element 的 value：强制写 "0"。
     * 在 apply() 末尾与首次读原厂时各调用一次，保证备份基线与工作配置一致。
     */
    private fun applyForcedValues(root: Element) {
        root.descendants("audio-optimizer-enable").forEach { it.value(true) }
        listOf(
            "complex-equalizer-enable",
            "subband-high-pass-filter-enable",
            "subband-parametric-equalizer-enable",
            "high-pass-filter-enable",
        ).forEach { tag -> root.descendants(tag).forEach { it.value(false) } }
        root.descendants("mix_matrix").forEach { matrix ->
            matrix.elementChildren().forEach { element ->
                if (element.tagName == "element") element.setAttribute("value", "0")
            }
        }
    }

    fun read(xml: String): TuningConfiguration = TuningConfigurationMapper.read(xml)

    /**
     * 扫描设备原厂配置，报告哪些调音项在 XML 里真实存在。
     * 判定粒度与 writeScene / writeTuning 逐字对应：只有节点存在，
     * UI 才展示对应滑块，避免"显示 0 却写不进去"的假开关。
     */
    fun capabilities(xml: String): DolbyCapabilities {
        val root = DolbyXmlParser.parse(xml).documentElement
        require(root.tagName == "device_data") { "不是有效的 DAX device_data 配置" }
        val endpointTags = root.descendants("endpoint_type")
            .flatMap { it.elementChildren().map { child -> child.tagName } }
            .toSet()
        val tuningTags = root.children("tuning")
            .mapNotNull { it.child("data") }
            .flatMap { it.elementChildren().map { child -> child.tagName } }
            .toSet()
        // profile 的 data 直下（非 endpoint_type）也承载参数（如混响抑制）。
        val profileTags = root.children("profile")
            .mapNotNull { it.child("data") }
            .flatMap { it.elementChildren().filterNot { child -> child.tagName == "endpoint_type" } }
            .map { it.tagName }
            .toSet()
        fun anyOf(vararg names: String) = names.any { it in endpointTags || it in tuningTags || it in profileTags }
        return DolbyCapabilities(
            ieq = anyOf("ieq-enable", "ieq-amount") ||
                root.children("preset").any { it.attr("type").equals("ieq", ignoreCase = true) } ||
                root.descendants("include").any { it.hasAttribute("preset") || it.hasAttribute("ieq_preset") },
            hearingProtection = anyOf("hearing-protection-enable"),
            bassEnhancer = anyOf(
                "bass-enhancer-boost", "bass-enhancer-width",
                "bass-enhancer-cutoff-frequency", "bass-extraction-cutoff-frequency",
            ),
            virtualBass = anyOf("virtual-bass-process-enable", "virtual-bass-overall-gain"),
            virtualBassSubgains = anyOf("virtual-bass-subgains"),
            virtualBassHarmgains = anyOf("virtual-bass-harmgains"),
            virtualBassRolloff = anyOf("virtual-bass-rolloff-gain"),
            virtualBassBlendLinear = anyOf("virtual-bass-blend-linear-gain"),
            virtualBassMode = anyOf("virtual-bass-mode"),
            speakerVirtualizerMode = anyOf("speaker-virtualizer-mode"),
            virtualizerAngles = anyOf(
                "virtualizer-front-speaker-angle",
                "virtualizer-height-speaker-angle",
                "virtualizer-surround-speaker-angle",
            ),
            surround = anyOf("surround-decoder-enable", "surround-boost"),
            dialogue = anyOf(
                "dialog-enhancer-enable", "dialog-enhancer-amount", "dialog-enhancer-ducking",
            ),
            volumeBoost = anyOf("volmax-boost"),
            eqBands = anyOf("audio-optimizer-bands"),
            reverbSuppression = anyOf("reverb-suppression-enable", "reverb-suppression-amount"),
            volumeLeveler = anyOf(
                "volume-leveler-enable", "volume-leveler-amount",
                "volume-leveler-in-target", "volume-leveler-out-target",
            ),
            headphoneVirtualizer = anyOf("mi-virtualizer-binaural-steering-enable"),
            headtracking = anyOf("headtracking-enable"),
            sourceDistance = anyOf("headphone-virtualizer-steerer-source-distance"),
            lrAngle = anyOf("advanced-headphone-virtualizer-lr-angle"),
            headphoneReverbGain = anyOf("virtualizer-headphone-reverb-gain"),
            virtualizerStartBand = anyOf("virtualizer-start-band"),
            virtualizerStartBin = anyOf("advanced-speaker-virtualizer-start-bin"),
            speakerBaseAngle = anyOf("virtualizer-speaker-angle"),
            rearSpeakerAngles = anyOf(
                "virtualizer-rear-height-speaker-angle",
                "virtualizer-rear-surround-speaker-angle",
            ),
            fullMbdrcBandGroup = anyOf("full-mbdrc-band-group"),
            bassMbdrcEnable = anyOf("bass-mbdrc-enable"),
            bassMbdrcTuning = anyOf("bass-mbdrc-tuning"),
            midTrebleMbdrcEnable = anyOf("mid-treble-mbdrc-enable"),
            midTrebleMbdrcTuning = anyOf("mid-treble-mbdrc-tuning"),
            // 详情页的主控件是 regulator-enable；子节点单独存在也不能伪造这个开关。
            regulator = anyOf("regulator-enable"),
        )
    }

    fun metadata(xml: String, model: String, fingerprint: String): DeviceMetadata {
        val root = DolbyXmlParser.parse(xml).documentElement
        return DeviceMetadata(
            model = model,
            fingerprint = fingerprint,
            profileIds = root.children("profile").map { profile ->
                "${profile.attr("id")}:${profile.attr("name")}"
            },
            endpointIds = root.children("profile").flatMap { profile ->
                profile.child("data")?.children("endpoint_type").orEmpty().map { endpoint ->
                    "${profile.attr("id")}:${endpoint.attr("id")}"
                }
            }.distinct(),
            tuningNames = root.children("tuning").map { tuning ->
                val ids = tuning.children("device_id").joinToString(",") { device ->
                    "${device.attr("id")}@${device.attr("endpoint_port")}"
                }
                "${tuning.attr("name")}[${ids}]"
            },
        )
    }

    /** 始终从原厂备份重新生成，避免重复净化累积误差。 */
    fun apply(originalXml: String, configuration: TuningConfiguration): String {
        val document = DolbyXmlParser.parse(originalXml)
        val root = document.documentElement
        require(root.tagName == "device_data") { "不是有效的 DAX device_data 配置" }
        val xmlProfiles = root.children("profile")
        val tunings = root.children("tuning")
        require(xmlProfiles.isNotEmpty()) { "XML 中没有 Profile" }

        // IEQ 作为均衡器主数据：按配置中的预设定义更新；未编辑的预设原样保留。
        // GEQ（图形均衡器）预设不参与写回，保持设备原厂内容不变。
        upsertIeqPresets(document, root, configuration.ieqPresets)

        // 全局统一由 UI 层保证：开启时所有 profile 的对应场景写入同一套值，
        // 因此这里始终按 profile id 精确写各自的场景，无需在引擎里做外放/耳机合并。
        // 「动态」那套作为隐藏场景的蓝本：前端隐藏的场景写回时统一跟随它。
        val dynamicScene = configuration.profiles.firstOrNull { profile ->
            profile.name.equals("Dynamic", ignoreCase = true) || profile.name == "动态"
        }
        xmlProfiles.forEach { xmlProfile ->
            val data = xmlProfile.child("data") ?: return@forEach
            // 多套配置合并后 profile id 会跨文件重复，因此优先按 name 精确匹配目标场景；
            // name 缺失或未命中时回退到 id，再回退到第一个，避免留下旧值。
            val xmlName = xmlProfile.attr("name")
            val matched = configuration.profiles.firstOrNull { profile ->
                xmlName.isNotBlank() && profile.name == xmlName
            } ?: configuration.profiles.firstOrNull { it.id == xmlProfile.attr("id") }
                ?: configuration.profiles.first()
            // 隐藏场景不单独调音：写回时改用「动态」那套，保证切到它们时听感一致。
            val scene = if (isHiddenProfile(xmlName) && dynamicScene != null) dynamicScene else matched
            data.elementChildren().filterNot { it.tagName == "endpoint_type" }.forEach { element ->
                when (element.tagName) {
                    // 耳机混响增益仍按场景写（未在干掉名单）。
                    "virtualizer-headphone-reverb-gain" -> element.value(scene.headphoneReverbGain)
                    // 以下 data 直下字段按新规格处理：
                    // 混响抑制启用/强度 —— 干掉归零；左右角度 —— 保持原厂不写；
                    // 4 个导引启用 + 音量建模器 —— 干掉归零（落在 else 的 neutralizeValue 已经归零，这里显式列出便于维护）。
                    "reverb-suppression-enable" -> element.value(false)
                    "reverb-suppression-amount" -> element.value(0.0)
                    "mi-dv-leveler-steering-enable" -> element.value(false)
                    "mi-ieq-steering-enable" -> element.value(false)
                    "mi-surround-compressor-steering-enable" -> element.value(false)
                    "mi-adaptive-virtualizer-steering-enable" -> element.value(false)
                    "volume-modeler-enable" -> element.value(false)
                    // 保持原厂：高级耳机虚拟器左右角度、渲染配置、环绕解码器扩散声前移量、耳机虚拟器模式。
                    "advanced-headphone-virtualizer-lr-angle",
                    "surround-decoder-diffuse-relocating-to-front-amount",
                    "headphone-virtualizer-mode" -> Unit
                    in protectedEndpointValues -> Unit
                    else -> neutralizeValue(element)
                }
            }
            data.children("endpoint_type").forEach { endpoint ->
                when (endpoint.attr("id")) {
                    "speaker" -> writeScene(endpoint, scene.speaker, configuration.ieqNumericIds)
                    "headphone" -> writeScene(endpoint, scene.headphone, configuration.ieqNumericIds)
                    else -> neutralizeEndpoint(endpoint)
                }
            }
        }

        // tuning 与场景无关：外放、耳机各一套参数写入所有同类型 tuning。
        val speakerBass = configuration.profiles.any { it.speaker.bassEnhancement }
        val headphoneBass = configuration.profiles.any { it.headphone.bassEnhancement }
        // 起始 Bin 在部分机型位于 tuning 层、部分位于 endpoint 层；tuning 层随首套场景值写入，
        // 保证"看得见的滑块都能写进去"，不产生假滑块。
        val speakerStartBin = configuration.profiles.firstOrNull()?.speaker?.virtualizerStartBin ?: 0.0
        val headphoneStartBin = configuration.profiles.firstOrNull()?.headphone?.virtualizerStartBin ?: 0.0
        tunings.forEach { tuning ->
            when (tuning.attr("endpoint_type")) {
                "speaker" -> writeTuning(
                    document, tuning, configuration.speakerTuning,
                    isSpeaker = true, bassEnabled = speakerBass, startBin = speakerStartBin,
                )
                "headphone" -> writeTuning(
                    document, tuning, configuration.headphoneTuning,
                    isSpeaker = false, bassEnabled = headphoneBass, startBin = headphoneStartBin,
                )
                else -> neutralizeTuning(
                    document, tuning,
                    configuration.speakerTuning.regulator,
                    configuration.headphoneTuning.regulator,
                    configuration.speakerTuning.dynamicSpeakerOptimizationAmount,
                    configuration.speakerTuning.speakerIntervals,
                    configuration.speakerTuning.fullMbdrcBandGroup,
                    configuration.speakerTuning.bassMbdrcEnable,
                    configuration.speakerTuning.bassMbdrcTuning,
                    configuration.speakerTuning.midTrebleMbdrcEnable,
                    configuration.speakerTuning.midTrebleMbdrcTuning,
                )
            }
        }

        // 图形均衡器强制启用、解除峰值限制：固定硬件调参，不在 UI 暴露，全端点统一。
        // IEQ 开关/深度/link 已改为场景级可控，由 writeScene 按各 profile 写入，不再在此强制。
        root.descendants("endpoint_type").forEach { endpoint ->
            endpoint.child("graphic-equalizer-enable")?.value(true)
            endpoint.child("peak-value")?.value(9999)
        }

        // 「干掉」字段全局归零兜底：这些散落在 data 直下与 endpoint 内，
        // 上面按层级已处理一遍，这里对全部节点再兜底，确保任何位置都不留旧值。
        root.descendants("mi-dv-leveler-steering-enable").forEach { it.value(false) }
        root.descendants("mi-ieq-steering-enable").forEach { it.value(false) }
        root.descendants("mi-surround-compressor-steering-enable").forEach { it.value(false) }
        root.descendants("mi-adaptive-virtualizer-steering-enable").forEach { it.value(false) }
        root.descendants("mi-virtualizer-binaural-steering-enable").forEach { it.value(false) }
        root.descendants("volume-modeler-enable").forEach { it.value(false) }
        root.descendants("reverb-suppression-enable").forEach { it.value(false) }
        root.descendants("reverb-suppression-amount").forEach { it.value(0.0) }
        root.descendants("calibration-boost").forEach { it.value(0.0) }

        // 强制底层参数：节点存在才写、不在 UI 暴露。
        // 耳机虚拟器模式(headphone-virtualizer-mode)已按用户要求「保持原厂」，不再强制。
        // 渲染类配置、扩散声前移量、左右角度均已加入保护集或显式跳过，保持原厂。
        root.descendants("height-filter-mode").forEach { it.value(2) }
        root.descendants("advanced-virtualizer-universal-hrtf-config").forEach { it.value(1) }
        // speaker-virtualizer-mode 已改为 UI 可调（虚拟器模式 0-4），由 writeTuning 按用户选择写入，
        // 不再强制写死为 3。
        root.descendants("orientation").forEach { it.value(2) }
        root.descendants("output_channels").forEach { it.value(2) }

        // 用户指定的隐藏强制值：每次写入都覆盖（audio-optimizer 开启、四个 enable 关闭、mix_matrix 归零）。
        applyForcedValues(root)
        return DolbyXmlWriter.serialize(document)
    }

    private fun writeScene(endpoint: Element, scene: SceneParameters, numericIds: Boolean) {
        endpoint.elementChildren().forEach { element ->
            when (element.tagName) {
                "ieq-enable" -> element.value(scene.ieqEnable)
                "ieq-amount" -> element.value(scene.ieqAmount)
                "include" -> if (element.hasAttribute("ieq_preset") || element.hasAttribute("preset")) {
                    writeIeqInclude(element, scene.ieqPreset, numericIds)
                }
                "dialog-enhancer-enable" -> element.value(scene.dialogueEnhancement)
                "dialog-enhancer-amount" -> element.value(scene.vocalEnhancement)
                "dialog-enhancer-ducking" -> element.value(scene.dialogueDucking)
                "bass-enhancer-enable" -> element.value(scene.bassEnhancement)
                "virtual-bass-process-enable" -> element.value(scene.virtualBass)
                "surround-decoder-enable" -> element.value(scene.surroundEnhancement)
                "surround-boost" -> element.value(scene.surroundStrength)
                "virtualizer-enable" -> element.value(scene.virtualSurround)
                // volmax-boost 现在是纯 0-100 滑条，无独立开关，直接写值。
                "volmax-boost" -> element.value(scene.maxLoudness)
                "volume-leveler-enable" -> element.value(scene.volumeLevelerEnabled)
                "volume-leveler-amount" -> element.value(scene.volumeLevelerAmount)
                "volume-leveler-in-target" -> element.value(scene.volumeLevelerInTarget)
                "volume-leveler-out-target" -> element.value(scene.volumeLevelerOutTarget)
                // 听力保护：开关 + 4 个子参数，场景级。
                "hearing-protection-enable" -> element.value(scene.hearingProtectionEnable)
                "hearing-protection-rms-averaging-time-win-len" -> element.value(scene.hearingProtectionRmsAveraging)
                "hearing-protection-rms-attenuation-target" -> element.value(scene.hearingProtectionRmsAttenuation)
                "hearing-protection-attenuation-attack-time" -> element.value(scene.hearingProtectionAttack)
                "hearing-protection-attenuation-release-time" -> element.value(scene.hearingProtectionRelease)
                // 耳机虚拟器场景级参数：这些滑块在 UI 暴露，必须写回，否则落入 else 被 neutralizeValue 归零。
                "headtracking-enable" -> element.value(scene.headtrackingEnabled)
                "headphone-virtualizer-steerer-source-distance" -> element.value(scene.sourceDistance)
                "virtualizer-start-band" -> element.value(scene.virtualizerStartBand)
                // 以下按用户新规格「干掉」：归零禁用（不再跟随 UI 值）。
                "mi-virtualizer-binaural-steering-enable" -> element.value(false)
                // 「保持原厂不显示」的字段落入 protectedEndpointValues，不写。
                in protectedEndpointValues -> Unit
                else -> neutralizeValue(element)
            }
        }
        val hasIeqInclude = endpoint.children("include").any {
            it.hasAttribute("ieq_preset") || it.hasAttribute("preset")
        }
        if (!hasIeqInclude && scene.ieqPreset.isNotBlank()) {
            val include = endpoint.ownerDocument.createElement("include")
            writeIeqInclude(include, scene.ieqPreset, numericIds)
            endpoint.appendChild(include)
        }
    }

    private fun writeIeqInclude(include: Element, presetId: String, numericIds: Boolean) {
        val useNewReference = include.hasAttribute("ieq_preset") ||
            (!include.hasAttribute("preset") && numericIds)
        if (useNewReference) {
            include.removeAttribute("preset")
            include.setAttribute("ieq_preset", presetId)
        } else {
            include.removeAttribute("ieq_preset")
            include.setAttribute("preset", presetId)
        }
    }

    private fun upsertIeqPresets(
        document: Document,
        root: Element,
        presets: List<IeqPresetConfiguration>,
    ) {
        val existing = root.children("preset").filter { it.attr("type").equals("ieq", true) }
            .associateBy { it.attr("id") }
        // 原厂结构：IEQ preset 在前、GEQ preset 在后、profile 最后。
        // 新建 IEQ preset 必须插到第一个 GEQ preset 之前，不能插到 profile 之前
        // （那样会跑到 geq 后面），也不能 appendChild 到根末尾。
        val firstGeq = root.children("preset").firstOrNull { it.attr("type").equals("geq", true) }
        val insertAnchor = firstGeq ?: root.children("profile").firstOrNull()
        // 新建节点先构造好、不立即插入；全部处理完再统一插入，才能在 root 层
        // 正确补齐换行文本节点，避免多个 preset 之间变成 </preset><preset 挤一行。
        val newPresets = mutableListOf<Element>()
        presets.forEach { preset ->
            require(preset.id.isNotBlank()) { "IEQ 预设 ID 不能为空" }
            require(preset.bands.all { it.frequency.isFinite() && it.frequency >= 0.0 && it.target.isFinite() }) {
                "IEQ 预设包含无效频段"
            }
            val node = existing[preset.id] ?: document.createElement("preset").also { created ->
                created.setAttribute("id", preset.id)
                created.setAttribute("type", "ieq")
                // 不写 name 属性：id 已含名字（ieq_告别黄昏），与原厂 preset 结构一致。
                // preset 内部按原厂缩进搭好：<preset>\n    <data>\n      <ieq-bands>...
                created.appendChild(document.createTextNode("\n    "))
                val data = document.createElement("data")
                data.appendChild(document.createTextNode("\n      "))
                val bandsNode = document.createElement("ieq-bands")
                data.appendChild(bandsNode)
                data.appendChild(document.createTextNode("\n    "))
                created.appendChild(data)
                created.appendChild(document.createTextNode("\n  "))
                newPresets += created
            }
            node.setAttribute("type", "ieq")
            // 不写 name 属性：id 已含名字，与原厂 preset 结构一致。
            val data = node.child("data") ?: document.createElement("data").also(node::appendChild)
            val bandsNode = data.child("ieq-bands") ?: document.createElement("ieq-bands").also(data::appendChild)
            rebuildIeqBands(document, bandsNode, preset.bands)
        }
        // 统一插入到锚点前。锚点前原厂已有一个 \n  文本节点，作为第一个新 preset 的前导换行；
        // 每插入一个 preset 紧跟一个 \n  ，供下一个 preset 和锚点各自换行。
        if (insertAnchor != null) {
            newPresets.forEach { created ->
                root.insertBefore(created, insertAnchor)
                root.insertBefore(document.createTextNode("\n  "), insertAnchor)
            }
        } else if (newPresets.isNotEmpty()) {
            newPresets.forEach { created ->
                root.appendChild(document.createTextNode("\n  "))
                root.appendChild(created)
            }
            root.appendChild(document.createTextNode("\n  "))
        }
    }

    /**
     * 重建 IEQ 频段：保留「清空重建」以支持任意频段数量（1/5/10/50 段），
     * 但必须还原原厂的分行缩进。DAX 侧按行解析每个 <band_ieq>，若被压成一行则参数读不到。
     * 缩进模板从原节点自带的空白文本节点提取，提取不到时回退到原厂的 8/6 空格。
     */
    private fun rebuildIeqBands(
        document: Document,
        bandsNode: Element,
        bands: List<IeqBandConfiguration>,
    ) {
        val templates = (0 until bandsNode.childNodes.length).mapNotNull { index ->
            val node = bandsNode.childNodes.item(index)
            if (node.nodeType == Node.TEXT_NODE && node.nodeValue?.contains('\n') == true) {
                node.nodeValue
            } else {
                null
            }
        }
        val itemIndent = templates.firstOrNull() ?: "\n        "
        val tailIndent = templates.lastOrNull() ?: "\n      "
        while (bandsNode.firstChild != null) bandsNode.removeChild(bandsNode.firstChild)
        bands.forEach { band ->
            bandsNode.appendChild(document.createTextNode(itemIndent))
            val element = document.createElement("band_ieq")
            band.attributes.forEach { (name, value) -> element.setAttribute(name, value) }
            element.setAttribute("frequency", number(band.frequency))
            element.setAttribute("target", number(band.target))
            bandsNode.appendChild(element)
        }
        bandsNode.appendChild(document.createTextNode(tailIndent))
    }

    private fun neutralizeEndpoint(endpoint: Element) {
        endpoint.elementChildren().forEach { element ->
            if (element.tagName !in protectedEndpointValues) neutralizeValue(element)
        }
    }

    private fun writeTuning(
        document: Document,
        tuning: Element,
        parameters: TuningParameters,
        isSpeaker: Boolean,
        bassEnabled: Boolean,
        startBin: Double,
    ) {
        val data = tuning.child("data") ?: return
        // 总开关开启时强制三个子项全开（写入层兜底，与 UI 联动一致）。
        val reg = parameters.regulator
        val regEnabled = reg.regulatorEnable
        val distOn = regEnabled || reg.speakerDistEnable
        val sibOn = regEnabled || reg.sibilanceSuppressEnable
        val aeroOn = regEnabled || reg.aerophoneSuppressEnable
        data.elementChildren().forEach { element ->
            if (DolbyBassTuningXmlCodec.write(element, parameters)) return@forEach
            if (DolbyMbdrcXmlCodec.write(element, parameters)) return@forEach
            when (element.tagName) {
                // audio-optimizer 是高级「扬声器校正」，与主 IEQ 预设独立。
                "audio-optimizer-bands" -> writeOptimizerBands(element, parameters.eqBands)
                "audio-optimizer-enable" -> element.value(true)
                "regulator-enable" -> element.value(regEnabled)
                "regulator-speaker-dist-enable" -> element.value(distOn)
                "regulator-sibilance-suppress-enable" -> element.value(sibOn)
                "regulator-aerophone-suppress-enable" -> element.value(aeroOn)
                in SIBILANCE_AMOUNT_TAGS -> {
                    // 齿音抑制四声道六段量：按当前输出模式那套原样写回（整数原样，避免浮点尾数）。
                    val index = SIBILANCE_AMOUNT_TAGS.indexOf(element.tagName)
                    element.value(encodeAmounts(reg.sibilanceAmounts.channel(index)))
                }
                "regulator-timbre-preservation" -> element.value(reg.timbrePreservation)
                "regulator-stress-amount" -> element.value(encodeVariableAmounts(reg.stressAmounts))
                "regulator-distortion-slope" -> element.value(reg.distortionSlope)
                "regulator-aerophone-suppress-amount" -> element.value(encodeVariableAmounts(reg.aerophoneAmounts))
                "dynamic-speaker-optimization-amount" -> element.value(parameters.dynamicSpeakerOptimizationAmount)
                "dynamic-speaker-optimization-speaker-interval" -> element.value(
                    encodeVariableAmounts(parameters.speakerIntervals),
                )
                "speaker-virtualizer-mode" -> element.value(parameters.speakerVirtualizerMode)
                "virtualizer-front-speaker-angle" -> element.value(parameters.frontAngle)
                "virtualizer-height-speaker-angle" -> element.value(parameters.heightAngle)
                "virtualizer-surround-speaker-angle" -> element.value(parameters.surroundAngle)
                "virtualizer-speaker-angle" -> element.value(parameters.speakerBaseAngle)
                "virtualizer-rear-height-speaker-angle" -> element.value(parameters.rearHeightAngle)
                "virtualizer-rear-surround-speaker-angle" -> element.value(parameters.rearSurroundAngle)
                "advanced-speaker-virtualizer-start-bin" -> element.value(startBin)
                in protectedTuningValues -> Unit
                else -> neutralizeValue(element)
            }
        }
    }

    /**
     * 按原厂 band_optimizer 顺序写入频率和左右声道增益。
     * 保留频段数量及其他原厂属性；仅更新 UI 暴露的 frequency / gain 字段。
     * XML gain 的单位为 1/17 dB，与 TuningConfigurationMapper.scaleToDb 对应。
     */
    private fun writeOptimizerBands(node: Element, bands: List<EqBandConfiguration>) {
        if (bands.isEmpty()) return
        val xmlBands = node.children("band_optimizer")
        xmlBands.forEachIndexed { index, xmlBand ->
            val configured = bands.getOrNull(index) ?: return@forEachIndexed
            if (xmlBand.hasAttribute("frequency")) {
                xmlBand.setAttribute("frequency", configured.frequency.roundToInt().toString())
            }
            if (xmlBand.hasAttribute("gain_left")) {
                xmlBand.setAttribute("gain_left", (configured.gainLeft * 17.0).roundToInt().toString())
            }
            if (xmlBand.hasAttribute("gain_right")) {
                xmlBand.setAttribute("gain_right", (configured.gainRight * 17.0).roundToInt().toString())
            }
        }
    }

    private fun neutralizeTuning(
        document: Document,
        tuning: Element,
        speakerReg: RegulatorParameters,
        headphoneReg: RegulatorParameters,
        speakerDynamicOptimizationAmount: Double,
        speakerSpeakerIntervals: List<Double>,
        speakerFullMbdrcBandGroup: List<Double>,
        speakerBassMbdrcEnable: Boolean,
        speakerBassMbdrcTuning: List<Double>,
        speakerMidTrebleMbdrcEnable: Boolean,
        speakerMidTrebleMbdrcTuning: List<Double>,
    ) {
        val data = tuning.child("data") ?: return
        // 调节器四开关是"一套写所有 tuning"的 tune 级参数，other 等端点也按外放那套写入，
        // 不能被 neutralizeValue 归零（否则 other tuning 的总开关永远 false）。
        fun anyReg(pick: (RegulatorParameters) -> Boolean): Boolean =
            pick(speakerReg) || pick(headphoneReg)
        val regEnabled = anyReg { it.regulatorEnable }
        data.elementChildren().forEach { element ->
            when (element.tagName) {
                "audio-optimizer-bands" -> Unit
                "audio-optimizer-enable" -> element.value(false)
                "regulator-enable" -> element.value(regEnabled)
                "regulator-speaker-dist-enable" -> element.value(regEnabled || anyReg { it.speakerDistEnable })
                "regulator-sibilance-suppress-enable" -> element.value(regEnabled || anyReg { it.sibilanceSuppressEnable })
                "regulator-aerophone-suppress-enable" -> element.value(regEnabled || anyReg { it.aerophoneSuppressEnable })
                in SIBILANCE_AMOUNT_TAGS -> {
                    // other 等非外放/耳机端点跟随外放那套齿音抑制量，不能被归零。
                    val index = SIBILANCE_AMOUNT_TAGS.indexOf(element.tagName)
                    element.value(encodeAmounts(speakerReg.sibilanceAmounts.channel(index)))
                }
                // 调节器新增参数：other 端点跟随外放那套，不能被归零。
                "regulator-timbre-preservation" -> element.value(speakerReg.timbrePreservation)
                "regulator-stress-amount" -> element.value(encodeVariableAmounts(speakerReg.stressAmounts))
                "regulator-distortion-slope" -> element.value(speakerReg.distortionSlope)
                "regulator-aerophone-suppress-amount" -> element.value(encodeVariableAmounts(speakerReg.aerophoneAmounts))
                "dynamic-speaker-optimization-amount" -> element.value(speakerDynamicOptimizationAmount)
                "dynamic-speaker-optimization-speaker-interval" -> element.value(encodeVariableAmounts(speakerSpeakerIntervals))
                // MBDrc 多频段动态范围控制：other 端点跟随外放那套，不能被归零。
                "full-mbdrc-band-group" -> element.value(encodeVariableAmounts(speakerFullMbdrcBandGroup))
                "bass-mbdrc-enable" -> element.value(speakerBassMbdrcEnable)
                "bass-mbdrc-tuning" -> element.value(encodeVariableAmounts(speakerBassMbdrcTuning))
                "mid-treble-mbdrc-enable" -> element.value(speakerMidTrebleMbdrcEnable)
                "mid-treble-mbdrc-tuning" -> element.value(encodeVariableAmounts(speakerMidTrebleMbdrcTuning))
                in protectedTuningValues -> Unit
                else -> neutralizeValue(element)
            }
        }
    }

    private fun neutralizeValue(element: Element) {
        if (!element.hasAttribute("value")) return
        val original = element.getAttribute("value")
        val neutral = when {
            element.tagName.endsWith("-enable") || original.equals("true", true) -> "false"
            original.equals("false", true) -> "false"
            original.contains(',') -> original.split(',').joinToString(",") { part ->
                if (part.trim().toDoubleOrNull() != null) "0" else part
            }
            else -> "0"
        }
        element.setAttribute("value", neutral)
    }

    private fun number(value: Double): String {
        require(value.isFinite()) { "XML 参数不能是 NaN 或无穷大" }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }

    /** 齿音抑制一段量序列化：整数原样写（与原厂 value 格式一致），恒 6 段。 */
    private fun encodeAmounts(values: List<Double>): String =
        List(SIBILANCE_BAND_COUNT) { i -> values.getOrNull(i) ?: 0.0 }
            .joinToString(",") { number(it) }

    /** 可变长声道数组序列化：段数完全跟随用户配置/添加，整数原样写。 */
    private fun encodeVariableAmounts(values: List<Double>): String =
        values.joinToString(",") { number(it) }

    private fun Element.value(value: Boolean) = setAttribute("value", if (value) "true" else "false")
    private fun Element.value(value: Int) = setAttribute("value", value.toString())
    private fun Element.value(value: Double) = setAttribute("value", number(value))
    private fun Element.value(value: String) = setAttribute("value", value)
    private fun Element.attr(name: String): String = getAttribute(name)
    private fun Element.attributesMap(): Map<String, String> = buildMap {
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            put(attribute.nodeName, attribute.nodeValue)
        }
    }
    private fun Element.numberAttr(name: String): Double = getAttribute(name).toDoubleOrNull() ?: 0.0
    /** 读取逗号分隔的 value 列表，例如 harmgains="32,104,32,-48"。 */
    private fun Element.valueList(): List<Double> = getAttribute("value")
        .split(',')
        .mapNotNull { it.trim().toDoubleOrNull() }
    private fun Element.booleanAttr(name: String): Boolean {
        val value = getAttribute(name).trim()
        return value.equals("true", true) || value == "1"
    }

    private fun Element.child(name: String): Element? = elementChildren().firstOrNull { it.tagName == name }
    private fun Element.children(name: String): List<Element> = elementChildren().filter { it.tagName == name }
    private fun Element.elementChildren(): List<Element> {
        val result = mutableListOf<Element>()
        val nodes = childNodes
        for (index in 0 until nodes.length) {
            val node = nodes.item(index)
            if (node.nodeType == Node.ELEMENT_NODE) result += node as Element
        }
        return result
    }

    private fun Element.descendants(name: String): List<Element> {
        val nodes = getElementsByTagName(name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }
}
