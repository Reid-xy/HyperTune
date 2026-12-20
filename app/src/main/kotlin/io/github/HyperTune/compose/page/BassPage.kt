package io.github.HyperTune.compose.page

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.HyperTune.compose.backend.LOW_FREQ_10
import io.github.HyperTune.compose.backend.LocalTunerSession
import io.github.HyperTune.compose.backend.CapabilitySnapshot
import io.github.HyperTune.compose.component.AppCard
import io.github.HyperTune.compose.component.DetailPage
import io.github.HyperTune.compose.component.ImpactBus
import io.github.HyperTune.compose.component.ImpactCard
import io.github.HyperTune.compose.component.rememberImpactBus
import io.github.HyperTune.compose.component.SectionTitle
import io.github.HyperTune.compose.component.SettingsActionWithArrow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.VolumeUp

/** 低音参数详情页共用的无限制输入法范围（正负都不限）。 */
private val unlimitedInput = -100_000f..100_000f
/** 增益类参数：滑条可到负值，但输入法下限 0。 */
private val nonNegativeUnlimitedInput = 0f..100_000f

private fun CapabilitySnapshot?.hasUiParameter(id: String, fallback: Boolean = false): Boolean =
    this?.hasParameter(id) ?: fallback

/**
 * 低音入口页：低音增强 / 虚拟低音两个 `>` 入口（非开关，点击进详情）。
 * 卡片与调节器一致，均为 HyperIsland 设置页岛分支同款 AppCard。
 */
@Composable
internal fun BassDetailPage(
    state: TunerState,
    onBack: () -> Unit,
    onOpenEnhancer: () -> Unit,
    onOpenVirtualBass: () -> Unit,
) {
    val impactBus = rememberImpactBus()
    val session = LocalTunerSession.current
    val snapshot = session?.capabilitySnapshot
    val showEnhancer = snapshot?.let { it.hasFeature("bass-enhancer") || it.hasFeature("bass-extraction") } ?: false
    val showVirtualBass = snapshot?.hasFeature("virtual-bass") ?: false
    DetailPage(title = "低音", onBack = onBack) {
        if (showEnhancer || showVirtualBass) item {
            SectionTitle("低音")
            ImpactCard(bus = impactBus, cardKey = "低音增强") {
                AppCard(modifier = Modifier.fillMaxWidth()) {
                    if (showEnhancer) SettingsActionWithArrow(
                        title = "低音增强", icon = MiuixIcons.VolumeUp, summary = null, onClick = onOpenEnhancer,
                    )
                    if (showVirtualBass) SettingsActionWithArrow(
                        title = "虚拟低音", summary = null, onClick = onOpenVirtualBass,
                    )
                }
            }
        }
    }
}

/**
 * 低音增强详情页：
 * - 卡片1：低音提取开关（bass-extraction-enable），开启后截止频率才出现；截止频率 10 低频频点，输入法 1200/0。
 * - 卡片2：总增益 boost（滑条 0-100，输入法无限制下限 0）；截止频率 10 低频；宽度 width（滑条 0-40，无输入法）。
 */
@Composable
internal fun BassEnhancerDetailPage(
    state: TunerState,
    onBack: () -> Unit,
) {
    val impactBus = rememberImpactBus()
    val session = LocalTunerSession.current
    val snapshot = session?.capabilitySnapshot
    val extractionEnable = snapshot.hasUiParameter("bass-extraction-enable")
    val extractionCutoff = snapshot.hasUiParameter("bass-extraction-cutoff-frequency")
    val enhancerBoost = snapshot.hasUiParameter("bass-enhancer-boost")
    val enhancerCutoff = snapshot.hasUiParameter("bass-enhancer-cutoff-frequency")
    val enhancerWidth = snapshot.hasUiParameter("bass-enhancer-width")
    DetailPage(title = "低音增强", onBack = onBack) {
        // 卡片1：标题、开关和截止频率均由实际节点决定。
        if (extractionEnable) item {
            ImpactCard(bus = impactBus, cardKey = "低音提取") {
                TunerGroup(
                    title = "低音提取", summary = null, checked = state.bassExtractionEnable,
                    onCheckedChange = { state.bassExtractionEnable = it; impactBus.emit("低音提取", it) },
                    label = null, impactBus = impactBus, separateCards = true,
                ) {
                    if (extractionCutoff) TunerParameterCard("截止频率") {
                        TunerFrequencyRow(title = "低音提取截止频率", options = LOW_FREQ_10,
                            value = state.bassExtractionCutoff, allowInput = true, inputRange = 0f..1200f,
                            onValueChange = { state.bassExtractionCutoff = it })
                    }
                }
            }
        }
        if (!extractionEnable && extractionCutoff) item {
            TunerParameterCard("低音提取截止频率") {
                TunerFrequencyRow(title = "低音提取截止频率", options = LOW_FREQ_10,
                    value = state.bassExtractionCutoff, allowInput = true, inputRange = 0f..1200f,
                    onValueChange = { state.bassExtractionCutoff = it })
            }
        }
        // 卡片2：总增益 / 增强截止频率 / 宽度。
        if (enhancerBoost || enhancerCutoff || enhancerWidth) item {
            TunerParameterCard("增强参数") {
                if (enhancerBoost) TunerSlider(
                    title = "低音增强总增益",
                    value = state.bassBoost,
                    defaultValue = 0f,
                    range = 0f..100f,
                    inputRangeOverride = nonNegativeUnlimitedInput,
                    onValueChange = { state.bassBoost = it },
                )
                if (enhancerCutoff) TunerFrequencyRow(
                    title = "截止频率",
                    options = LOW_FREQ_10,
                    value = state.bassEnhancerCutoff,
                    allowInput = true,
                    inputRange = 0f..1200f,
                    onValueChange = { state.bassEnhancerCutoff = it },
                )
                if (enhancerWidth) TunerSlider(
                    title = "宽度",
                    value = state.bassWidth,
                    defaultValue = 0f,
                    range = 0f..40f,
                    showInput = false,
                    onValueChange = { state.bassWidth = it },
                )
            }
        }
    }
}

/**
 * 虚拟低音详情页：
 * 卡片1 mode(0-4) + overall/slope/rolloff 三个 0-100 滑条；
 * 卡片2 源频率（上限/下限切换）；卡片3 次增益（二/三/四次）；
 * 卡片4 谐波增益（可变长+添加）；卡片5 压缩器调谐（可变长+添加）；卡片6 虚拟低音混合入口。
 */
@Composable
internal fun VirtualBassDetailPage(
    state: TunerState,
    onBack: () -> Unit,
    onOpenMix: () -> Unit,
) {
    val session = LocalTunerSession.current
    val snapshot = session?.capabilitySnapshot
    fun has(id: String) = snapshot.hasUiParameter(id)
    val hasMode = has("virtual-bass-mode")
    val hasGain = has("virtual-bass-overall-gain")
    val hasSlope = has("virtual-bass-slope-gain")
    val hasRolloff = has("virtual-bass-rolloff-gain")
    val hasSourceRange = has("virtual-bass-src-freqs")
    val hasSubgains = has("virtual-bass-subgains")
    val hasHarmgains = has("virtual-bass-harmgains")
    val hasCompressor = has("virtual-bass-compressor-tuning")
    val hasMixFeature = snapshot?.hasFeature("virtual-bass-mix") ?: false
    val impactBus = rememberImpactBus()
    DetailPage(title = "虚拟低音", onBack = onBack) {
        if (hasMode || hasGain || hasSlope || hasRolloff) item {
            TunerParameterCard("虚拟低音") {
                if (hasMode) TunerChoiceRow(title = "虚拟低音模式", value = state.virtualBassMode,
                    options = (0..4).toList(), onValueChange = { state.virtualBassMode = it })
                if (hasGain) TunerSlider(title = "总增益", value = state.virtualBassGain,
                    defaultValue = 0f, range = 0f..100f, inputRangeOverride = nonNegativeUnlimitedInput,
                    onValueChange = { state.virtualBassGain = it })
                if (hasSlope) TunerSlider(title = "斜率增益", value = state.slopeGain,
                    defaultValue = 0f, range = 0f..100f, inputRangeOverride = nonNegativeUnlimitedInput,
                    onValueChange = { state.slopeGain = it })
                if (hasRolloff) TunerSlider(title = "滚降增益", value = state.rolloffGain,
                    defaultValue = 0f, range = 0f..100f, inputRangeOverride = nonNegativeUnlimitedInput,
                    onValueChange = { state.rolloffGain = it })
            }
        }
        if (hasSourceRange) item {
            TunerParameterCard("源频率") {
                var selected by remember { mutableIntStateOf(0) }
                TunerChoiceRow(title = "源频率", value = selected, options = listOf(0, 1),
                    labels = listOf("上限", "下限"), onValueChange = { selected = it })
                AnimatedVisibility(visible = selected == 0, enter = expandVertically(animationSpec = spring()),
                    exit = shrinkVertically(animationSpec = spring())) {
                    TunerFrequencyRow(title = "上限", options = LOW_FREQ_10, value = state.srcBandHigh,
                        allowInput = true, inputRange = 0f..1200f, onValueChange = { state.srcBandHigh = it })
                }
                AnimatedVisibility(visible = selected == 1, enter = expandVertically(animationSpec = spring()),
                    exit = shrinkVertically(animationSpec = spring())) {
                    TunerFrequencyRow(title = "下限", options = LOW_FREQ_10, value = state.srcBandLow,
                        allowInput = true, inputRange = 0f..1200f, onValueChange = { state.srcBandLow = it })
                }
            }
        }
        if (hasSubgains) item {
            TunerParameterCard("次增益") {
                var selected by remember { mutableIntStateOf(0) }
                TunerChoiceRow(title = "次增益", value = selected, options = listOf(0, 1, 2),
                    labels = listOf("二次", "三次", "四次"), onValueChange = { selected = it })
                AnimatedVisibility(visible = selected == 0, enter = expandVertically(animationSpec = spring()), exit = shrinkVertically(animationSpec = spring())) { BassSignedSlider(state, "二次", "harmonic_2") }
                AnimatedVisibility(visible = selected == 1, enter = expandVertically(animationSpec = spring()), exit = shrinkVertically(animationSpec = spring())) { BassSignedSlider(state, "三次", "harmonic_3") }
                AnimatedVisibility(visible = selected == 2, enter = expandVertically(animationSpec = spring()), exit = shrinkVertically(animationSpec = spring())) { BassSignedSlider(state, "四次", "harmonic_4") }
            }
        }
        if (hasHarmgains) item { DynamicArrayCard(title = "谐波增益", tag = "harmgains", state = state) }
        if (hasCompressor) item { DynamicArrayCard(title = "压缩器调谐", tag = "compressor_tuning", state = state) }
        if (hasMixFeature) item {
            ImpactCard(bus = impactBus, cardKey = "虚拟低音混合") {
                AppCard(modifier = Modifier.fillMaxWidth()) {
                    SettingsActionWithArrow(title = "虚拟低音混合", summary = null, onClick = onOpenMix)
                }
            }
        }
    }
}

/** 次增益单个 -50~50 滑条（输入法无限制）。index 仅用于区分 harmonic_2/3/4 的读取。 */
@Composable
private fun BassSignedSlider(state: TunerState, title: String, tag: String) {
    val value = when (tag) {
        "harmonic_2" -> state.harmonic2
        "harmonic_3" -> state.harmonic3
        else -> state.harmonic4
    }
    TunerSlider(
        title = title,
        value = value,
        defaultValue = 0f,
        range = -50f..50f,
        inputRangeOverride = unlimitedInput,
        onValueChange = {
            when (tag) {
                "harmonic_2" -> state.harmonic2 = it
                "harmonic_3" -> state.harmonic3 = it
                else -> state.harmonic4 = it
            }
        },
    )
}

/**
 * 可变长数组卡片：读取到几个值就显示几个「第N值」滑条（-50~50，输入法无限制），
 * 右侧下拉切换编辑哪个值，底部「添加」按钮追加一个新值。
 */
@Composable
private fun DynamicArrayCard(
    title: String,
    tag: String,
    state: TunerState,
) {
    val size = state.bassArraySize(tag)
    var selected by remember { mutableIntStateOf(0) }
    val current = selected.coerceIn(0, (size - 1).coerceAtLeast(0))
    TunerParameterCard(title) {
        DraggableChoiceRow(
            title = title,
            labels = (0 until size).map { "第${it + 1}值" },
            selected = current,
            onSelect = { selected = it },
            onAdd = {
                state.appendBassArray(tag)
                selected = state.bassArraySize(tag) - 1
            },
            onRemove = { index ->
                val previouslySelected = selected
                state.removeBassArray(tag, index)
                val remaining = state.bassArraySize(tag)
                selected = when {
                    remaining == 0 -> 0
                    index < previouslySelected -> previouslySelected - 1
                    index == previouslySelected -> index.coerceAtMost(remaining - 1)
                    else -> previouslySelected
                }
            },
        )
        if (size > 0) {
            AnimatedVisibility(
                visible = true,
                enter = expandVertically(animationSpec = spring()),
                exit = shrinkVertically(animationSpec = spring()),
            ) {
                TunerSlider(
                    title = "第${current + 1}值",
                    value = state.bassArray(tag, current),
                    defaultValue = 0f,
                    range = -50f..50f,
                    inputRangeOverride = unlimitedInput,
                    onValueChange = { state.setBassArray(tag, current, it) },
                )
            }
        }
    }
}

/**
 * 虚拟低音混合详情页：
 * 卡片1 mix-freqs（上限/下限）+ mix-frequency（第一值/第二值，可变长）；
 * 卡片2 hybgains（可变长 + 添加）；
 * 卡片3 blend-linear-gain（滑条 0-100 输入无限制）+ blend-linear-separated（第一值/第二值，可变长）。
 */
@Composable
internal fun VirtualBassMixDetailPage(
    state: TunerState,
    onBack: () -> Unit,
) {
    val session = LocalTunerSession.current
    val snapshot = session?.capabilitySnapshot
    val hasMixRange = snapshot.hasUiParameter("virtual-bass-mix-freqs")
    val hasMixFrequency = snapshot.hasUiParameter("virtual-bass-mix-frequency")
    val hasHybridGains = snapshot.hasUiParameter("virtual-bass-hybgains")
    val hasBlendGain = snapshot.hasUiParameter("virtual-bass-blend-linear-gain")
    val hasBlendSeparated = snapshot.hasUiParameter("virtual-bass-blend-linear-gain-separated")
    DetailPage(
        title = "虚拟低音混合",
        onBack = onBack,
        // 第三级导航已处于父级 BarBlurHost 内，复用父级捕获层，避免重复创建 LayerBackdrop。
        captureBackdrop = false,
    ) {
        // 卡片1：混合频率（上限/下限）+ 混合频率数值（第一值/第二值，可变长）。
        if (hasMixRange) item {
            TunerParameterCard("混合频率") {
                var selected by remember { mutableIntStateOf(0) } // 0 上限 1 下限
                TunerChoiceRow(
                    title = "混合频率",
                    value = selected,
                    options = listOf(0, 1),
                    labels = listOf("上限", "下限"),
                    onValueChange = { selected = it },
                )
                AnimatedVisibility(
                    visible = selected == 0,
                    enter = expandVertically(animationSpec = spring()),
                    exit = shrinkVertically(animationSpec = spring()),
                ) {
                    TunerFrequencyRow(
                        title = "上限",
                        options = LOW_FREQ_10,
                        value = state.mixBandHigh,
                        allowInput = true,
                        inputRange = 0f..1200f,
                        onValueChange = { state.mixBandHigh = it },
                    )
                }
                AnimatedVisibility(
                    visible = selected == 1,
                    enter = expandVertically(animationSpec = spring()),
                    exit = shrinkVertically(animationSpec = spring()),
                ) {
                    TunerFrequencyRow(
                        title = "下限",
                        options = LOW_FREQ_10,
                        value = state.mixBandLow,
                        allowInput = true,
                        inputRange = 0f..1200f,
                        onValueChange = { state.mixBandLow = it },
                    )
                }
            }
        }
        if (hasMixFrequency) item {
            DynamicArrayCard(title = "混合频率数值", tag = "mix_frequencies", state = state)
        }
        if (hasHybridGains) item {
            DynamicArrayCard(title = "混合增益", tag = "hybgains", state = state)
        }
        if (hasBlendGain) item {
            TunerParameterCard("线性混合") {
                TunerSlider(
                    title = "线性混合增益",
                    value = state.blendLinearGain,
                    defaultValue = 0f,
                    range = 0f..100f,
                    inputRangeOverride = nonNegativeUnlimitedInput,
                    onValueChange = { state.blendLinearGain = it },
                )
            }
        }
        if (hasBlendSeparated) item {
            DynamicArrayCard(title = "线性混合增益分离", tag = "blend_linear_separated", state = state)
        }
    }
}
