package io.github.HyperTune.compose.page

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.HyperTune.compose.component.DetailPage
import io.github.HyperTune.compose.component.GlassOptionPopup
import io.github.HyperTune.compose.component.PageTabRow
import io.github.HyperTune.compose.component.SettingsItemMargin
import io.github.HyperTune.compose.component.SliderResetAction
import io.github.HyperTune.compose.component.SliderValueInputDialog
import io.github.HyperTune.compose.component.clickableWithPressFeedback
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import io.github.HyperTune.compose.component.bouncy.SliderDefaults
import io.github.HyperTune.compose.component.bouncy.BouncySliderPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.abs

private const val OPTIMIZER_PAGE_SIZE = 10
private val OPTIMIZER_GAIN_RANGE = -12f..12f

/**
 * audio-optimizer 独立调音页。
 * 当前输出端在进入详情页时由 AdvancedPage 决定；此处只切换同一端的前/后十段。
 */
@Composable
internal fun SpeakerCorrectionPage(
    state: TunerState,
    onBack: () -> Unit,
) {
    var half by remember { mutableIntStateOf(0) }
    var selectedLocalBand by remember { mutableIntStateOf(0) }
    var activeBand by remember { mutableIntStateOf(-1) }
    // 与旧 audio-optimizer 均衡器保持一致：左 / 右 / 联动。
    var channelMode by remember { mutableIntStateOf(2) }
    val bands = state.optimizerBands
    val start = half * OPTIMIZER_PAGE_SIZE
    val visibleBands = bands.drop(start).take(OPTIMIZER_PAGE_SIZE)
    val selectedIndex = (start + selectedLocalBand).coerceAtMost((bands.size - 1).coerceAtLeast(0))
    val selectedBand = bands.getOrNull(selectedIndex)
    val endpointName = if (state.outputMode == 0) "外放" else "耳机"
    val selectedGain = when (channelMode) {
        1 -> selectedBand?.gainRight
        else -> selectedBand?.gainLeft
    }

    fun updateSelectedGain(value: Double) {
        when (channelMode) {
            0 -> state.updateOptimizerBand(selectedIndex, gainLeft = value)
            1 -> state.updateOptimizerBand(selectedIndex, gainRight = value)
            else -> state.updateOptimizerBand(
                selectedIndex,
                gainLeft = value,
                gainRight = value,
            )
        }
    }

    fun selectChannel(mode: Int) {
        if (mode == 2 && channelMode != 2) {
            // 从单声道切换到联动时，以当前选中的声道为准同步全部 20 段。
            for (index in bands.indices) {
                val band = bands[index]
                if (channelMode == 0) {
                    state.updateOptimizerBand(index, gainRight = band.gainLeft)
                } else {
                    state.updateOptimizerBand(index, gainLeft = band.gainRight)
                }
            }
        }
        channelMode = mode
    }

    fun cycleChannel() = selectChannel((channelMode + 1) % 3)

    DetailPage(
        title = "扬声器校正",
        onBack = onBack,
        topBarContent = {
            PageTabRow(
                tabs = listOf("前 10 段", "后 10 段"),
                selectedIndex = half,
                onSelect = {
                    half = it
                    selectedLocalBand = 0
                    activeBand = -1
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        },
    ) {
        item {
            PageCard {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = endpointName,
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 17.sp,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "重置本页",
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 14.sp,
                            modifier = Modifier.clickableWithPressFeedback {
                                val from = start.coerceAtMost(bands.size)
                                val to = (start + OPTIMIZER_PAGE_SIZE).coerceAtMost(bands.size)
                                for (index in from until to) {
                                    when (channelMode) {
                                        0 -> state.updateOptimizerBand(index, gainLeft = 0.0)
                                        1 -> state.updateOptimizerBand(index, gainRight = 0.0)
                                        else -> state.updateOptimizerBand(index, gainLeft = 0.0, gainRight = 0.0)
                                    }
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    if (visibleBands.isNotEmpty()) {
                        EqGraph(
                            values = visibleBands.map {
                                (if (channelMode == 1) it.gainRight else it.gainLeft).toFloat()
                            },
                            activeBand = activeBand,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth()) {
                            visibleBands.forEachIndexed { index, band ->
                                Text(
                                    text = formatOptimizerFrequency(band.frequency),
                                    modifier = Modifier.weight(1f),
                                    fontSize = 9.sp,
                                    color = if (index == selectedLocalBand) MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "声道模式",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 14.sp,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = when (channelMode) {
                                    0 -> "左声道"
                                    1 -> "右声道"
                                    else -> "左右联动"
                                },
                                color = MiuixTheme.colorScheme.primary,
                                fontSize = 15.sp,
                                modifier = Modifier.clickableWithPressFeedback { cycleChannel() },
                            )
                        }
                    } else {
                        Text(
                            text = "当前输出端没有 audio-optimizer 频段数据。",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 14.sp,
                        )
                    }
                }
            }
        }
        if (selectedBand != null) item {
            PageCard {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${selectedLocalBand + 1}",
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 20.sp,
                            modifier = Modifier.clickableWithPressFeedback {
                                selectedLocalBand = (selectedLocalBand + 1) % visibleBands.size
                            }.padding(4.dp),
                        )
                        Text(
                            text = " / ${visibleBands.size}",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.weight(1f))
                    }
                    OptimizerFrequencyRow(
                        value = selectedBand.frequency.toFloat(),
                        availableFrequencies = bands.map { it.frequency.toFloat() },
                        onValueChange = { state.updateOptimizerBand(selectedIndex, frequency = it.toDouble()) },
                    )
                    OptimizerGainSlider(
                        title = when (channelMode) {
                            0 -> "左声道 dB 增益"
                            1 -> "右声道 dB 增益"
                            else -> "左右声道 dB 增益"
                        },
                        value = (selectedGain ?: 0.0).toFloat(),
                        onValueChange = { updateSelectedGain(it.toDouble()) },
                        onDragStart = { activeBand = selectedLocalBand },
                        onDragEnd = { activeBand = -1 },
                    )
                }
            }
        }
    }
}

@Composable
private fun OptimizerFrequencyRow(
    value: Float,
    availableFrequencies: List<Float>,
    onValueChange: (Float) -> Unit,
) {
    val expanded = remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var showDialog by remember { mutableStateOf(false) }
    val anchor = rememberGlassPopupAnchor()

    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() },
        title = "频率",
        endActions = {
            Row(
                modifier = Modifier.glassPopupAnchorValue(anchor),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatOptimizerFrequency(value.toDouble()),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = MiuixIcons.Basic.ArrowRight,
                    contentDescription = null,
                    modifier = Modifier.width(10.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        },
        insideMargin = SettingsItemMargin,
        onClick = { expanded.value = true },
    )

    GlassOptionPopup(expanded, bounds, anchor) {
        availableFrequencies.distinct().forEach { frequency ->
            GlassPopupItem(
                text = formatOptimizerFrequency(frequency.toDouble()),
                selected = abs(value - frequency) < 0.5f,
                onClick = {
                    expanded.value = false
                    onValueChange(frequency)
                },
            )
        }
        GlassPopupItem(
            text = "手动输入…",
            selected = false,
            onClick = {
                expanded.value = false
                showDialog = true
            },
        )
    }

    SliderValueInputDialog(
        show = showDialog,
        title = "频率",
        value = value,
        valueRange = 1f..99900f,
        steps = 99898,
        onDismiss = { showDialog = false },
        onSave = {
            onValueChange(it)
            showDialog = false
        },
        decimalPlaces = 0,
    )
}

@Composable
private fun OptimizerGainSlider(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    val range = OPTIMIZER_GAIN_RANGE

    BouncySliderPreference(
        title = title,
        value = value.coerceIn(range),
        valueText = null,
        valueRange = range,
        steps = 23,
        endActions = {
            SliderResetAction(
                valueText = "${if (value > 0f) "+" else ""}${String.format(Locale.US, "%.0f", value)} dB",
                visible = abs(value) > 0.01f,
                onClick = { onValueChange(0f) },
            )
        },
        hapticEffect = SliderDefaults.SliderHapticEffect.None,
        insideMargin = SettingsItemMargin,
        onClick = { showDialog = true },
        onValueChange = {
            onDragStart()
            onValueChange(it.coerceIn(range))
        },
        onValueChangeFinished = onDragEnd,
    )
    SliderValueInputDialog(
        show = showDialog,
        title = "dB 增益",
        value = value,
        valueRange = -Float.MAX_VALUE..Float.MAX_VALUE,
        steps = 0,
        onDismiss = { showDialog = false },
        onSave = {
            onValueChange(it.toInt().toFloat())
            showDialog = false
        },
        rangeDescription = "任意整数",
        decimalPlaces = 0,
    )
}

private fun formatOptimizerFrequency(frequency: Double): String {
    if (frequency < 1000.0) return String.format(Locale.US, "%.0f", frequency)
    val value = String.format(Locale.US, "%.1f", frequency / 1000.0)
        .trimEnd('0')
        .trimEnd('.')
    return if (frequency < 10000.0) "${value}K" else "${value}k"
}
