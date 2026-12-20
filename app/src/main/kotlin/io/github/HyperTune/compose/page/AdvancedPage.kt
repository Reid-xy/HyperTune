package io.github.HyperTune.compose.page

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.HyperTune.compose.backend.LocalTunerSession
import io.github.HyperTune.compose.component.AppCard
import io.github.HyperTune.compose.component.DetailPage
import io.github.HyperTune.compose.component.ImpactCard
import io.github.HyperTune.compose.component.PageTabRow
import io.github.HyperTune.compose.component.PreferenceSwitch
import io.github.HyperTune.compose.component.SectionTitle
import io.github.HyperTune.compose.component.SettingsActionWithArrow
import io.github.HyperTune.compose.component.rememberImpactBus
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.icon.extended.VolumeUp

/** 调节器/扬声器页共用的无限制输入法范围。 */
private val signedUnlimitedInput = -100_000f..100_000f
private val nonNegativeUnlimitedInput = 0f..100_000f

/** 虚拟器角度输入法范围 0-360（滑动条仍为 0-100）。 */
private val virtualizerAngleInput = 0f..360f

/**
 * 高级页：位于「音效」与「关于」之间。
 *
 * - 顶部外放/耳机分段：与音效页完全相同的 PageTabRow（复制而来，共用同一 state.outputMode）。
 * - 调节器入口：HyperIsland 设置页「岛分支」同款 SettingsActionWithArrow 卡片，点击进入调节器详情页。
 */
@Composable
internal fun AdvancedPage(
    state: TunerState,
    onOpenRegulator: () -> Unit,
    onOpenBass: () -> Unit,
    onOpenMbdrc: () -> Unit,
    onOpenVirtualizer: () -> Unit,
    onOpenSpeakerCorrection: () -> Unit,
) {
    val hasSpeaker = state.hasEndpoint("speaker")
    val hasHeadphone = state.hasEndpoint("headphone")
    val session = LocalTunerSession.current
    val snapshot = session?.capabilitySnapshot
    val hasBassEnhancer = snapshot?.let { it.hasFeature("bass-enhancer") || it.hasFeature("bass-extraction") } ?: false
    val hasVirtualBass = snapshot?.hasFeature("virtual-bass") ?: false
    val hasRegulator = snapshot?.let { it.hasFeature("regulator") || it.hasFeature("regulator-speaker-distance") || it.hasFeature("regulator-sibilance") || it.hasFeature("regulator-aerophone") } ?: false
    val hasMbdrc = snapshot?.let { snap ->
        listOf("full-mbdrc-band-group", "bass-mbdrc-enable", "bass-mbdrc-tuning", "mid-treble-mbdrc-enable", "mid-treble-mbdrc-tuning")
            .any { id -> snap.hasParameter(id) }
    } ?: false
    // 虚拟器入口：模式或任一角度节点存在即显示（与其他入口一致的能力判定）。
    val hasVirtualizer = snapshot?.hasFeature("speaker-virtualizer") ?: false
    val tabs = buildList {
        if (hasSpeaker) add("外放")
        if (hasHeadphone) add("耳机")
    }
    val modeToTab = buildList {
        if (hasSpeaker) add(0)
        if (hasHeadphone) add(1)
    }
    val selectedTab = modeToTab.indexOf(state.outputMode).coerceAtLeast(0)

    PageScaffold(
        title = "高级",
        largeTitle = "高级",
        bottomContent = {
            PageTabRow(
                tabs = tabs,
                selectedIndex = selectedTab,
                onSelect = { tab -> state.outputMode = modeToTab[tab] },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        },
    ) {
        if (state.optimizerBands.isNotEmpty()) item {
            SectionTitle("设备校正")
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SettingsActionWithArrow(
                    title = "扬声器校正",
                    icon = MiuixIcons.Tune,
                    summary = "${if (state.outputMode == 0) "外放" else "耳机"} · ${state.optimizerBands.size} 段频率校正",
                    onClick = onOpenSpeakerCorrection,
                )
            }
        }
        if (hasRegulator || hasBassEnhancer || hasVirtualBass || hasMbdrc || hasVirtualizer) item {
            SectionTitle("音效增强")
            AppCard(modifier = Modifier.fillMaxWidth()) {
                if (hasRegulator) SettingsActionWithArrow(
                    title = "调节器",
                    icon = MiuixIcons.Tune,
                    summary = null,
                    onClick = onOpenRegulator,
                )
                if (hasBassEnhancer || hasVirtualBass) SettingsActionWithArrow(
                    title = "低音",
                    icon = MiuixIcons.VolumeUp,
                    summary = null,
                    onClick = onOpenBass,
                )
                if (hasMbdrc) SettingsActionWithArrow(
                    title = "多频段动态范围控制",
                    summary = null,
                    onClick = onOpenMbdrc,
                )
                if (hasVirtualizer) SettingsActionWithArrow(
                    title = "虚拟器",
                    icon = MiuixIcons.Music,
                    summary = null,
                    onClick = onOpenVirtualizer,
                )
            }
        }
    }
}

/**
 * 虚拟器详情页：
 * - 第一个卡片：虚拟器模式（speaker-virtualizer-mode），选择组件 0-4，无输入法。
 * - 第二个卡片：五个扬声器角度，滑动条 0-100、输入法 0-360。
 * - 卡片外框、ImpactCard 弹簧动画与文案逻辑均与调节器/多频段详情页一致。
 */
@Composable
internal fun VirtualizerDetailPage(
    state: TunerState,
    onBack: () -> Unit,
) {
    val impactBus = rememberImpactBus()
    val snapshot = LocalTunerSession.current?.capabilitySnapshot
    fun has(id: String) = snapshot?.hasParameter(id) ?: false
    val showMode = has("speaker-virtualizer-mode")
    val showFront = has("virtualizer-front-speaker-angle")
    val showHeight = has("virtualizer-height-speaker-angle")
    val showRearHeight = has("virtualizer-rear-height-speaker-angle")
    val showSurround = has("virtualizer-surround-speaker-angle")
    val showRearSurround = has("virtualizer-rear-surround-speaker-angle")
    DetailPage(title = "虚拟器", onBack = onBack) {
        if (showMode) item {
            ImpactCard(bus = impactBus, cardKey = "虚拟器模式") {
                TunerParameterCard("虚拟器模式") {
                    TunerChoiceRow(
                        title = "虚拟器模式",
                        value = state.speakerVirtualizerMode,
                        options = (0..4).toList(),
                        onValueChange = { state.speakerVirtualizerMode = it },
                    )
                }
            }
        }
        if (showFront || showHeight || showRearHeight || showSurround || showRearSurround) item {
            ImpactCard(bus = impactBus, cardKey = "扬声器角度") {
                TunerParameterCard("扬声器角度") {
                    if (showFront) TunerSlider(
                        title = "前置角度",
                        value = state.frontAngle,
                        defaultValue = 0f,
                        range = 0f..100f,
                        inputRangeOverride = virtualizerAngleInput,
                        onValueChange = { state.frontAngle = it },
                    )
                    if (showHeight) TunerSlider(
                        title = "高度角度",
                        value = state.heightAngle,
                        defaultValue = 0f,
                        range = 0f..100f,
                        inputRangeOverride = virtualizerAngleInput,
                        onValueChange = { state.heightAngle = it },
                    )
                    if (showRearHeight) TunerSlider(
                        title = "后高度角度",
                        value = state.rearHeightAngle,
                        defaultValue = 0f,
                        range = 0f..100f,
                        inputRangeOverride = virtualizerAngleInput,
                        onValueChange = { state.rearHeightAngle = it },
                    )
                    if (showSurround) TunerSlider(
                        title = "环绕角度",
                        value = state.surroundAngle,
                        defaultValue = 0f,
                        range = 0f..100f,
                        inputRangeOverride = virtualizerAngleInput,
                        onValueChange = { state.surroundAngle = it },
                    )
                    if (showRearSurround) TunerSlider(
                        title = "后环绕角度",
                        value = state.rearSurroundAngle,
                        defaultValue = 0f,
                        range = 0f..100f,
                        inputRangeOverride = virtualizerAngleInput,
                        onValueChange = { state.rearSurroundAngle = it },
                    )
                }
            }
        }
    }
}

/**
 * 调节器详情页：
 * - regulator-enable 总开关；开启时强制三个子项全开（联动在 TuningTunerState.setter）。
 * - 总开关关闭时隐藏子项；开启后显示三个 SettingsActionWithArrow 入口，点击进入各自的三级详情页。
 * - 第三个卡片：音色保留 / 压力量（可变长声道）/ 失真斜率。
 */
@Composable
internal fun RegulatorDetailPage(
    state: TunerState,
    onBack: () -> Unit,
    onOpenChild: (RegulatorChild) -> Unit,
) {
    val session = LocalTunerSession.current
    val snapshot = session?.capabilitySnapshot
    val regulatorSupported = snapshot?.hasParameter("regulator-enable") ?: false
    val showSpeakerDistance = snapshot?.hasFeature("regulator-speaker-distance") ?: false
    val showSibilance = snapshot?.hasFeature("regulator-sibilance") ?: false
    val showAerophone = snapshot?.hasFeature("regulator-aerophone") ?: false
    val showTimbre = snapshot?.hasParameter("regulator-timbre-preservation") ?: false
    val showStress = snapshot?.hasParameter("regulator-stress-amount") ?: false
    val showSlope = snapshot?.hasParameter("regulator-distortion-slope") ?: false
    val impactBus = rememberImpactBus()
    DetailPage(title = "调节器", onBack = onBack) {
        if (regulatorSupported) item {
            // Reuse the same spring reveal used by other master-switch groups.
            // The branch card grows directly from the master-switch card instead of appearing abruptly.
            ImpactCard(bus = impactBus, cardKey = "调节器总开关") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        PreferenceSwitch(
                            title = "调节器总开关",
                            summary = null,
                            icon = MiuixIcons.Tune,
                            checked = state.regulatorEnable,
                            enabled = regulatorSupported,
                            onCheckedChange = {
                                state.regulatorEnable = it
                                impactBus.emit("调节器总开关", it)
                            },
                        )
                    }
                    VocalReveal(visible = state.regulatorEnable && (showSpeakerDistance || showSibilance || showAerophone)) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            SectionTitle("调节器分支")
                            AppCard(modifier = Modifier.fillMaxWidth()) {
                                if (showSpeakerDistance) SettingsActionWithArrow(title = "扬声器距离", summary = null,
                                    onClick = { onOpenChild(RegulatorChild.SPEAKER_DIST) })
                                if (showSibilance) SettingsActionWithArrow(title = "齿音抑制", summary = null,
                                    onClick = { onOpenChild(RegulatorChild.SIBILANCE) })
                                if (showAerophone) SettingsActionWithArrow(title = "管乐器抑制", summary = null,
                                    onClick = { onOpenChild(RegulatorChild.AEROPHONE) })
                            }
                        }
                    }
                }
            }
        }
        if (!regulatorSupported && (showSpeakerDistance || showSibilance || showAerophone)) item {
            SectionTitle("调节器分支")
            AppCard(modifier = Modifier.fillMaxWidth()) {
                if (showSpeakerDistance) SettingsActionWithArrow(title = "扬声器距离", summary = null,
                    onClick = { onOpenChild(RegulatorChild.SPEAKER_DIST) })
                if (showSibilance) SettingsActionWithArrow(title = "齿音抑制", summary = null,
                    onClick = { onOpenChild(RegulatorChild.SIBILANCE) })
                if (showAerophone) SettingsActionWithArrow(title = "管乐器抑制", summary = null,
                    onClick = { onOpenChild(RegulatorChild.AEROPHONE) })
            }
        }
        // 第三个卡片：音色保留 / 压力量 / 失真斜率（tuning 级）。
        if (showTimbre || showStress || showSlope) item {
            ImpactCard(bus = impactBus, cardKey = "调节器参数") {
                TunerParameterCard("调节器参数") {
                    if (showTimbre) TunerSlider(
                        title = "音色保留",
                        value = state.timbrePreservation,
                        defaultValue = 0f,
                        range = 0f..30f,
                        showInput = false,
                        onValueChange = { state.timbrePreservation = it },
                    )
                    if (showStress) ChannelArrayContent(title = "压力量", tag = "stress_amounts", state = state)
                    if (showSlope) TunerSlider(
                        title = "失真斜率",
                        value = state.distortionSlope,
                        defaultValue = 0f,
                        range = 0f..100f,
                        inputRangeOverride = nonNegativeUnlimitedInput,
                        onValueChange = { state.distortionSlope = it },
                    )
                }
            }
        }
    }
}

/**
 * 可变长声道数组内容：读取到几个值就显示几个声道，下拉切换编辑哪个声道，
 * 选中声道的滑条带弹簧显隐动画，底部「添加」按钮追加一个声道并自动选中。
 */
@Composable
private fun ChannelArrayContent(title: String, tag: String, state: TunerState) {
    val size = state.regulatorArraySize(tag)
    var selected by remember { mutableIntStateOf(0) }
    val current = selected.coerceIn(0, (size - 1).coerceAtLeast(0))
    DraggableChoiceRow(
        title = title,
        labels = (0 until size).map { "第${it + 1}声道" },
        selected = current,
        onSelect = { selected = it },
        onAdd = {
            state.appendRegulatorArray(tag)
            selected = state.regulatorArraySize(tag) - 1
        },
        onRemove = { index ->
            val previouslySelected = selected
            state.removeRegulatorArray(tag, index)
            val remaining = state.regulatorArraySize(tag)
            selected = when {
                remaining == 0 -> 0
                index < previouslySelected -> previouslySelected - 1
                index == previouslySelected -> index.coerceAtMost(remaining - 1)
                else -> previouslySelected
            }
        },
    )
    if (size > 0) key(current) {
        AnimatedVisibility(
            visible = true,
            enter = expandVertically(animationSpec = spring()),
            exit = shrinkVertically(animationSpec = spring()),
        ) {
            TunerSlider(
                title = "第${current + 1}声道",
                value = state.regulatorArray(tag, current),
                defaultValue = 0f,
                range = -50f..50f,
                inputRangeOverride = signedUnlimitedInput,
                onValueChange = { state.setRegulatorArray(tag, current, it) },
            )
        }
    }
}

/** 调节器三个子项；三级详情页全部实现。 */
internal enum class RegulatorChild {
    SPEAKER_DIST, SIBILANCE, AEROPHONE,
}

/** 调节器子项详情页分发。 */
@Composable
internal fun RegulatorChildDetailPage(
    child: RegulatorChild,
    state: TunerState,
    onBack: () -> Unit,
) {
    when (child) {
        RegulatorChild.SIBILANCE -> SibilanceDetailPage(state = state, onBack = onBack)
        RegulatorChild.SPEAKER_DIST -> SpeakerDistanceDetailPage(state = state, onBack = onBack)
        RegulatorChild.AEROPHONE -> AerophoneDetailPage(state = state, onBack = onBack)
    }
}

/**
 * 扬声器距离详情页：
 * - 动态扬声器优化量：滑条 0-100，输入法无限制下限 0。
 * - 动态扬声器优化扬声器间隔：左 / 右各 0-100，输入法无限制下限 0（读取配置到几个显示几个）。
 */
@Composable
internal fun SpeakerDistanceDetailPage(
    state: TunerState,
    onBack: () -> Unit,
) {
    val snapshot = LocalTunerSession.current?.capabilitySnapshot
    val showAmount = snapshot?.hasParameter("dynamic-speaker-optimization-amount") ?: false
    val showIntervals = snapshot?.hasParameter("dynamic-speaker-optimization-speaker-interval") ?: false
    DetailPage(title = "扬声器距离", onBack = onBack) {
        if (showAmount) item {
            TunerParameterCard("动态扬声器优化量") {
                TunerSlider(
                    title = "动态扬声器优化量",
                    value = state.dynamicSpeakerOptimizationAmount,
                    defaultValue = 0f,
                    range = 0f..100f,
                    inputRangeOverride = nonNegativeUnlimitedInput,
                    onValueChange = { state.dynamicSpeakerOptimizationAmount = it },
                )
            }
        }
        if (showIntervals) item {
            TunerParameterCard("动态扬声器优化扬声器间隔") {
                val size = state.regulatorArraySize("speaker_intervals")
                val labels = listOf("左", "右")
                repeat(size) { index ->
                    TunerSlider(
                        title = labels.getOrNull(index) ?: "第${index + 1}声道",
                        value = state.regulatorArray("speaker_intervals", index),
                        defaultValue = 0f,
                        range = 0f..100f,
                        inputRangeOverride = nonNegativeUnlimitedInput,
                        onValueChange = { state.setRegulatorArray("speaker_intervals", index, it) },
                    )
                }
            }
        }
    }
}

/** 管乐器抑制详情页：管乐器抑制量，可变长声道数组，滑条 -50~50，输入法无限制。 */
@Composable
internal fun AerophoneDetailPage(
    state: TunerState,
    onBack: () -> Unit,
) {
    val showAerophoneAmount = LocalTunerSession.current?.capabilitySnapshot?.hasParameter("regulator-aerophone-suppress-amount") == true
    DetailPage(title = "管乐器抑制", onBack = onBack) {
        if (showAerophoneAmount) item {
            TunerParameterCard("管乐器抑制量") {
                ChannelArrayContent(title = "管乐器抑制量", tag = "aerophone_amounts", state = state)
            }
        }
    }
}

/**
 * 多频段动态范围控制详情页（MBDrc）：
 * - 全频段、低音、中高频分别使用独立卡片。
 * - 每个开关和数组均按原厂 XML 对应节点独立显隐；缺失节点不显示占位卡片或空选择器。
 * 数组均为「读几个显示几个 + 底部添加 + 选中切换」，滑条 -50~50，输入法无限制。
 */
@Composable
internal fun MbdrcDetailPage(
    state: TunerState,
    onBack: () -> Unit,
) {
    val impactBus = rememberImpactBus()
    val session = LocalTunerSession.current
    val caps = session?.capabilities ?: io.github.HyperTune.compose.backend.DolbyCapabilities()
    val snapshot = session?.capabilitySnapshot
    fun has(id: String, fallback: Boolean) = snapshot?.hasParameter(id) ?: fallback
    val showFull = has("full-mbdrc-band-group", caps.fullMbdrcBandGroup)
    val bassEnable = has("bass-mbdrc-enable", caps.bassMbdrcEnable)
    val bassTuning = has("bass-mbdrc-tuning", caps.bassMbdrcTuning)
    val midEnable = has("mid-treble-mbdrc-enable", caps.midTrebleMbdrcEnable)
    val midTuning = has("mid-treble-mbdrc-tuning", caps.midTrebleMbdrcTuning)
    val showBass = bassEnable || bassTuning
    val showMidTreble = midEnable || midTuning
    DetailPage(title = "多频段动态范围控制", onBack = onBack) {
        if (showFull) item {
            ImpactCard(bus = impactBus, cardKey = "全频段动态范围控制") {
                TunerParameterCard("全频段动态范围控制") {
                    MbdrcArrayContent(title = "全频段动态范围控制", tag = "full_band_group", state = state)
                }
            }
        }
        if (showBass) item {
            ImpactCard(bus = impactBus, cardKey = "低音动态范围控制") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 主卡片：开关
                    if (bassEnable) AppCard(modifier = Modifier.fillMaxWidth()) {
                        PreferenceSwitch(
                            title = "低音动态范围控制", summary = null, icon = null,
                            checked = state.bassMbdrcEnable,
                            onCheckedChange = { state.bassMbdrcEnable = it },
                        )
                    }
                    // 子卡片：值选择 + 滑条，与其他分组同款 VocalReveal 展开动画
                    if (bassTuning) VocalReveal(visible = !bassEnable || state.bassMbdrcEnable) {
                        TunerParameterCard("低音动态范围控制") {
                            MbdrcArrayContent(title = "低音动态范围控制", tag = "bass_tuning", state = state)
                        }
                    }
                }
            }
        }
        if (showMidTreble) item {
            ImpactCard(bus = impactBus, cardKey = "中高频动态范围控制") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 主卡片：开关
                    if (midEnable) AppCard(modifier = Modifier.fillMaxWidth()) {
                        PreferenceSwitch(
                            title = "中高频动态范围控制", summary = null, icon = null,
                            checked = state.midTrebleMbdrcEnable,
                            onCheckedChange = { state.midTrebleMbdrcEnable = it },
                        )
                    }
                    // 子卡片：值选择 + 滑条，与其他分组同款 VocalReveal 展开动画
                    if (midTuning) VocalReveal(visible = !midEnable || state.midTrebleMbdrcEnable) {
                        TunerParameterCard("中高频动态范围控制") {
                            MbdrcArrayContent(title = "中高频动态范围控制", tag = "mid_treble_tuning", state = state)
                        }
                    }
                }
            }
        }
    }
}

/**
 * MBDrc 可变长数组内容：读取到几个值就显示几个值，下拉切换编辑哪个，
 * 选中值的滑条带弹簧显隐动画，底部「添加」按钮追加一个值并自动选中。
 * 滑条 -50~50，输入法无限制。
 */
@Composable
private fun MbdrcArrayContent(title: String, tag: String, state: TunerState) {
    val size = state.mbdrcArraySize(tag)
    var selected by remember { mutableIntStateOf(0) }
    val current = selected.coerceIn(0, (size - 1).coerceAtLeast(0))
    DraggableChoiceRow(
        // 与 ChannelArrayContent / DynamicArrayCard 一致，使用参数本身作为选择行标题。
        title = title,
        labels = (0 until size).map { "第${it + 1}值" },
        selected = current,
        onSelect = { selected = it },
        onAdd = {
            state.appendMbdrcArray(tag)
            selected = state.mbdrcArraySize(tag) - 1
        },
        onRemove = { index ->
            val previouslySelected = selected
            state.removeMbdrcArray(tag, index)
            val remaining = state.mbdrcArraySize(tag)
            selected = when {
                remaining == 0 -> 0
                index < previouslySelected -> previouslySelected - 1
                index == previouslySelected -> index.coerceAtMost(remaining - 1)
                else -> previouslySelected
            }
        },
    )
    if (size > 0) key(current) {
        TunerSlider(
            title = "第${current + 1}值",
            value = state.mbdrcArray(tag, current),
            defaultValue = 0f,
            range = -50f..50f,
            inputRangeOverride = signedUnlimitedInput,
            onValueChange = { state.setMbdrcArray(tag, current, it) },
        )
    }
}
