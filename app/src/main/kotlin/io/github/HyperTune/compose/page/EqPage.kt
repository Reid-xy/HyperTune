package io.github.HyperTune.compose.page

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.HyperTune.compose.backend.IeqBandConfiguration
import io.github.HyperTune.compose.backend.IeqPresetConfiguration
import io.github.HyperTune.compose.component.AppActionButton
import io.github.HyperTune.compose.component.AppActionTextButton
import io.github.HyperTune.compose.component.AppDialog
import io.github.HyperTune.compose.component.AppTextField
import io.github.HyperTune.compose.component.clickableWithPressFeedback
import io.github.HyperTune.compose.component.GlassOptionPopup
import io.github.HyperTune.compose.component.SettingsItemMargin
import io.github.HyperTune.compose.component.SliderResetAction
import io.github.HyperTune.compose.component.SliderValueInputDialog
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.ln

internal const val EQ_BAND_COUNT = 10
private const val EQ_MIN_DB = -12f
private const val EQ_MAX_DB = 12f
private const val EQ_GRAPH_MIN_RANGE = 12f
private const val ALPHA_EPSILON = 0.01f

internal val EQ_DEFAULT_FREQS = listOf(
    141f, 234f, 469f, 844f, 1300f,
    2200f, 3700f, 5800f, 9000f, 13800f,
)

/** 均衡器编辑器固定 10 段；原始 IEQ preset 的频段数量由数据层完整保存。 */
internal class EqState {
    val dbValues = mutableStateListOf(*Array(EQ_BAND_COUNT) { 0f })
    val frequencies = mutableStateListOf<Float>().apply { addAll(EQ_DEFAULT_FREQS) }
    var selectedBand by mutableIntStateOf(0)
    var activeBand by mutableIntStateOf(-1)

    fun load(bands: List<IeqBandConfiguration>) {
        val sorted = bands.filter { it.frequency > 0.0 && it.frequency.isFinite() && it.target.isFinite() }
            .sortedBy { it.frequency }
        val hasUiBandLayout = sorted.size == EQ_BAND_COUNT
        for (index in 0 until EQ_BAND_COUNT) {
            val frequency = if (hasUiBandLayout) sorted[index].frequency else EQ_DEFAULT_FREQS[index].toDouble()
            frequencies[index] = frequency.toFloat()
            val db = if (hasUiBandLayout) sorted[index].target / 17.0 else interpolateTarget(sorted, frequency)
            dbValues[index] = db.roundToInt().toFloat()
        }
    }

    private fun interpolateTarget(bands: List<IeqBandConfiguration>, frequency: Double): Double {
        if (bands.isEmpty()) return 0.0
        if (frequency <= bands.first().frequency) return bands.first().target / 17.0
        if (frequency >= bands.last().frequency) return bands.last().target / 17.0
        val upperIndex = bands.indexOfFirst { it.frequency >= frequency }
        val lower = bands[upperIndex - 1]
        val upper = bands[upperIndex]
        if (upper.frequency == lower.frequency) return upper.target / 17.0
        val fraction = (ln(frequency) - ln(lower.frequency)) / (ln(upper.frequency) - ln(lower.frequency))
        return (lower.target + (upper.target - lower.target) * fraction) / 17.0
    }

    fun toBands(): List<IeqBandConfiguration> = List(EQ_BAND_COUNT) { index ->
        IeqBandConfiguration(frequencies[index].toDouble(), dbValues[index].roundToInt().toDouble() * 17.0)
    }

    fun db(index: Int): Float = dbValues[index]
    fun frequency(index: Int): Float = frequencies[index]
    fun setDb(index: Int, value: Float) { dbValues[index] = value.roundToInt().toFloat() }
    fun setFrequency(index: Int, value: Float) { frequencies[index] = value }
    fun resetBands() { for (index in 0 until EQ_BAND_COUNT) dbValues[index] = 0f }
}

@Composable
internal fun EqPage(state: EqState, tunerState: TunerState) {
    val selectedPreset = tunerState.selectedIeqPreset()
    LaunchedEffect(tunerState.outputMode, tunerState.profileIndex, tunerState.ieqPreset, tunerState.ieqPresets) {
        state.load(tunerState.selectedIeqPreset()?.bands.orEmpty())
    }
    PageScaffold(title = "均衡器", largeTitle = "均衡器") {
        item { Spacer(Modifier.height(6.dp)) }
        item { EqGraphCard(state, tunerState, selectedPreset) }
        item { EqParameterCard(state) {
            tunerState.ieqEnable = true
            tunerState.selectedIeqPreset()?.let { tunerState.updateIeqPreset(it.id, state.toBands()) }
        } }
    }
}

@Composable
private fun EqGraphCard(
    state: EqState,
    tunerState: TunerState,
    selectedPreset: IeqPresetConfiguration?,
) {
    val expanded = remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = rememberGlassPopupAnchor()
    PageCard {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f)
                        .onGloballyPositioned { bounds = it.boundsInWindow() }
                        .glassPopupAnchorValue(anchor)
                        .clickableWithPressFeedback { expanded.value = true },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = selectedPreset?.let(::presetDisplayName) ?: "选择预设",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = MiuixIcons.Basic.ArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(width = 9.dp, height = 13.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                Text(
                    text = "重置",
                    fontSize = 15.sp,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.clickableWithPressFeedback {
                        state.resetBands()
                        tunerState.ieqEnable = true
                        tunerState.selectedIeqPreset()?.let { tunerState.updateIeqPreset(it.id, state.toBands()) }
                    },
                )
            }
            Spacer(Modifier.height(14.dp))
            EqGraph(values = List(EQ_BAND_COUNT) { state.db(it) }, activeBand = state.activeBand)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                for (index in 0 until EQ_BAND_COUNT) {
                    Text(
                        text = formatFrequency(state.frequency(index)), modifier = Modifier.weight(1f),
                        fontSize = 9.sp, textAlign = TextAlign.Center,
                        color = if (index == state.selectedBand) MiuixTheme.colorScheme.primary
                        else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                for (index in 0 until EQ_BAND_COUNT) {
                    Text(
                        text = formatSignedNumber(state.db(index)), modifier = Modifier.weight(1f),
                        fontSize = 10.sp, textAlign = TextAlign.Center,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
    GlassOptionPopup(expanded, bounds, anchor) {
        tunerState.ieqPresets.forEach { preset ->
            GlassPopupItem(
                text = presetDisplayName(preset),
                selected = preset.id == tunerState.ieqPreset,
                onClick = {
                    expanded.value = false
                    tunerState.ieqPreset = preset.id
                    tunerState.ieqEnable = true
                    state.load(preset.bands)
                },
            )
        }
        GlassPopupItem(
            text = "＋ 新建预设",
            selected = false,
            onClick = {
                expanded.value = false
                newPresetName = ""
                showCreateDialog = true
            },
        )
    }
    AppDialog(show = showCreateDialog, title = "新建预设", onDismissRequest = { showCreateDialog = false }) {
        Column {
            AppTextField(
                value = newPresetName,
                onValueChange = { newPresetName = it.take(40) },
                modifier = Modifier.fillMaxWidth(),
                label = "名称",
                singleLine = true,
            )
            Spacer(Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                AppActionTextButton(
                    text = "取消", onClick = { showCreateDialog = false }, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                AppActionButton(
                    onClick = {
                        val createdId = tunerState.createIeqPreset(newPresetName, state.toBands())
                        tunerState.ieqPreset = createdId
                        tunerState.ieqEnable = true
                        showCreateDialog = false
                    },
                    enabled = newPresetName.isNotBlank(), modifier = Modifier.weight(1f),
                ) { Text("创建") }
            }
        }
    }
}

private fun presetDisplayName(preset: IeqPresetConfiguration): String {
    if (preset.name.isNotBlank()) return preset.name
    val suffix = preset.id.removePrefix("ieq_").replace('_', ' ').trim()
    return suffix.ifBlank { preset.id }
}

@Composable
internal fun EqGraph(values: List<Float>, activeBand: Int) {
    val primary = MiuixTheme.colorScheme.primary
    val trackColor = Color(0xFFF4F5F7)
    val baselineColor = Color(0x100B68D5)

    // 视图量程 = 当前十段增益的最大绝对值，但下限固定为 12：
    // 低数值时曲线不再随微小增益频繁跳动；超出 12 才动态扩展量程，不顶满。
    val targetRange = (values.maxOfOrNull { abs(it) } ?: 0f).coerceAtLeast(EQ_GRAPH_MIN_RANGE)
    val animatedRange by animateFloatAsState(
        targetValue = targetRange,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
        label = "eqGraphRange",
    )

    // 每根竖条顶端的小白点独立缩放：正在拖动的段放大到 1.2 倍，松手弹回 1 倍。
    val knobScales = remember { List(EQ_BAND_COUNT) { Animatable(1f) } }
    LaunchedEffect(activeBand) {
        knobScales.forEachIndexed { index, anim ->
            launch {
                anim.animateTo(
                    targetValue = if (index == activeBand) 1.2f else 1f,
                    animationSpec = spring(dampingRatio = 0.65f, stiffness = 340f),
                )
            }
        }
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(116.dp),
    ) {
        val columnWidth = size.width / EQ_BAND_COUNT
        val barWidth = (columnWidth * 0.50f).coerceIn(8.dp.toPx(), 16.dp.toPx())
        val centerY = size.height / 2f
        val radius = barWidth / 2f
        val corner = CornerRadius(radius, radius)
        val knobRadius = barWidth * 0.42f
        val knobStroke = 2.dp.toPx()
        val edgePadding = knobRadius + knobStroke

        drawLine(
            color = baselineColor,
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = 0.7.dp.toPx(),
        )

        values.forEachIndexed { index, rawValue ->
            val x = columnWidth * (index + 0.5f)
            val left = x - radius
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(left, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = corner,
            )

            val fraction = (rawValue / animatedRange).coerceIn(-1f, 1f)
            val targetY = centerY - fraction * (size.height / 2f - edgePadding)
            val top = minOf(centerY, targetY)
            val barHeight = abs(targetY - centerY)
            if (barHeight >= 1.dp.toPx()) {
                drawRoundRect(
                    color = primary,
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner,
                )
                // 圆钮所在的一端必须是平顶，不能露出第二个半圆形“头”。
                val squareHeight = minOf(radius, barHeight)
                val squareTop = if (targetY < centerY) top else top + barHeight - squareHeight
                drawRect(
                    color = primary,
                    topLeft = Offset(left, squareTop),
                    size = Size(barWidth, squareHeight),
                )
            }

            val knobY = targetY.coerceIn(edgePadding, size.height - edgePadding)
            val r = knobRadius * knobScales[index].value
            drawCircle(
                color = Color.White,
                radius = r,
                center = Offset(x, knobY),
            )
            drawCircle(
                color = primary,
                radius = r,
                center = Offset(x, knobY),
                style = Stroke(width = knobStroke),
            )
        }
    }
}

@Composable
private fun EqParameterCard(state: EqState, onChanged: () -> Unit) {
    val index = state.selectedBand
    PageCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${index + 1}", fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier.padding(4.dp).clickableWithPressFeedback {
                    state.selectedBand = (state.selectedBand + 1) % EQ_BAND_COUNT
                },
            )
            Text(text = " / $EQ_BAND_COUNT", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        EqFrequencyRow(value = state.frequency(index), onValueChange = { state.setFrequency(index, it); onChanged() })
        EqGainSlider(
            index = index, value = state.db(index),
            onValueChange = { state.setDb(index, it); onChanged() },
            onDragStart = { state.activeBand = index }, onDragEnd = { state.activeBand = -1 },
        )
    }
}

@Composable
private fun EqFrequencyRow(
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    val expanded = remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = rememberGlassPopupAnchor()
    var showDialog by remember { mutableStateOf(false) }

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
                    text = formatFrequency(value),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = MiuixIcons.Basic.ArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(width = 10.dp, height = 16.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        },
        insideMargin = SettingsItemMargin,
        onClick = { expanded.value = true },
    )

    GlassOptionPopup(expanded, bounds, anchor) {
        EQ_DEFAULT_FREQS.forEach { hz ->
            GlassPopupItem(
                text = formatFrequency(hz),
                selected = abs(value - hz) < 0.5f,
                onClick = {
                    expanded.value = false
                    onValueChange(hz)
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
        valueRange = 0f..99900f,
        steps = 99899,
        onDismiss = { showDialog = false },
        onSave = {
            onValueChange(it)
            showDialog = false
        },
        decimalPlaces = 0,
    )
}

@Composable
private fun EqGainSlider(
    index: Int,
    value: Float,
    onValueChange: (Float) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    // 增益滑动条范围固定 ±12；超出范围的增益走输入框（无限制）设置，图形量程会动态跟随。
    val range = EQ_MIN_DB..EQ_MAX_DB

    SliderPreference(
        title = "dB 增益",
        value = value.coerceIn(range),
        valueText = null,
        valueRange = range,
        steps = 23,
        endActions = {
            SliderResetAction(
                valueText = "${formatSignedNumber(value)} dB",
                visible = abs(value) > ALPHA_EPSILON,
                onClick = { onValueChange(0f) },
            )
        },
        hapticEffect = SliderDefaults.SliderHapticEffect.None,
        insideMargin = SettingsItemMargin,
        onClick = { showDialog = true },
        onValueChange = {
            onDragStart()
            onValueChange(it.roundToInt().toFloat().coerceIn(range))
        },
        onValueChangeFinished = { onDragEnd() },
    )

    SliderValueInputDialog(
        show = showDialog,
        title = "dB 增益",
        value = value,
        valueRange = -Float.MAX_VALUE..Float.MAX_VALUE,
        steps = 0,
        onDismiss = { showDialog = false },
        onSave = {
            onValueChange(it.roundToInt().toFloat())
            showDialog = false
        },
        rangeDescription = "任意整数",
        decimalPlaces = 0,
    )
}

private fun formatFrequency(hz: Float): String {
    if (hz < 1000f) return formatNumber(hz)
    val value = String.format(Locale.US, "%.1f", hz / 1000f)
        .trimEnd('0')
        .trimEnd('.')
    return if (hz < 10000f) "${value}K" else "${value}k"
}

private fun formatNumber(value: Float): String = if (value == value.roundToInt().toFloat()) {
    value.roundToInt().toString()
} else {
    String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
}

private fun formatSignedNumber(value: Float): String = if (value > 0f) {
    "+${formatNumber(value)}"
} else {
    formatNumber(value)
}
