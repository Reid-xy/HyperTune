package io.github.hyperisland.compose.page

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import io.github.hyperisland.compose.backend.EqBandConfiguration
import io.github.hyperisland.compose.backend.TuningConfiguration
import io.github.hyperisland.compose.component.GlassOptionPopup
import io.github.hyperisland.compose.component.SettingsItemMargin
import io.github.hyperisland.compose.component.SliderResetAction
import io.github.hyperisland.compose.component.SliderValueInputDialog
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

internal const val EQ_BAND_COUNT = 10
private const val EQ_MIN_DB = -50f
private const val EQ_MAX_DB = 50f
private const val ALPHA_EPSILON = 0.01f

/** 十段默认频率，与参考界面一致。 */
internal val EQ_DEFAULT_FREQS = listOf(
    141f, 234f, 469f, 844f, 1300f,
    2200f, 3700f, 5800f, 9000f, 13800f,
)

internal class EqOutputState {
    val leftDb = mutableStateListOf(*Array(EQ_BAND_COUNT) { 0f })
    val rightDb = mutableStateListOf(*Array(EQ_BAND_COUNT) { 0f })
    val leftFreqs = mutableStateListOf<Float>().apply { addAll(EQ_DEFAULT_FREQS) }
    val rightFreqs = mutableStateListOf<Float>().apply { addAll(EQ_DEFAULT_FREQS) }

    fun load(bands: List<EqBandConfiguration>) {
        require(bands.size == EQ_BAND_COUNT)
        for (index in 0 until EQ_BAND_COUNT) {
            val band = bands[index]
            leftDb[index] = band.gainLeft.toFloat()
            rightDb[index] = band.gainRight.toFloat()
            leftFreqs[index] = band.frequency.toFloat()
            rightFreqs[index] = band.frequency.toFloat()
        }
    }

    fun configuration(): List<EqBandConfiguration> = List(EQ_BAND_COUNT) { index ->
        EqBandConfiguration(
            frequency = leftFreqs[index].toDouble(),
            gainLeft = leftDb[index].toDouble(),
            gainRight = rightDb[index].toDouble(),
        )
    }
}

/** 每个输出各有一套十段参数；频率为左右共用，符合 band_optimizer 的实际 XML 结构。 */
internal class EqState {
    var channelMode by mutableIntStateOf(2)
    var outputMode by mutableIntStateOf(0)
    var selectedBand by mutableIntStateOf(0)
    val speaker = EqOutputState()
    val headphone = EqOutputState()
    private val current: EqOutputState get() = if (outputMode == 0) speaker else headphone
    val leftDb: MutableList<Float> get() = current.leftDb
    val rightDb: MutableList<Float> get() = current.rightDb
    val leftFreqs: MutableList<Float> get() = current.leftFreqs
    val rightFreqs: MutableList<Float> get() = current.rightFreqs

    fun db(index: Int): Float = if (channelMode == 1) rightDb[index] else leftDb[index]
    fun frequency(index: Int): Float = leftFreqs[index]

    fun setDb(index: Int, value: Float) {
        when (channelMode) {
            0 -> leftDb[index] = value
            1 -> rightDb[index] = value
            else -> {
                leftDb[index] = value
                rightDb[index] = value
            }
        }
    }

    fun setFrequency(index: Int, value: Float) {
        leftFreqs[index] = value
        rightFreqs[index] = value
    }

    fun selectChannel(mode: Int) {
        if (mode == 2 && channelMode != 2) {
            for (i in 0 until EQ_BAND_COUNT) {
                if (channelMode == 0) {
                    rightDb[i] = leftDb[i]
                } else {
                    leftDb[i] = rightDb[i]
                }
                rightFreqs[i] = leftFreqs[i]
            }
        }
        channelMode = mode
    }

    fun cycleChannel() = selectChannel((channelMode + 1) % 3)

    fun configuration(): List<EqBandConfiguration> = current.configuration()

    fun apply(configuration: TuningConfiguration) {
        speaker.load(configuration.speakerTuning.eqBands)
        headphone.load(
            if (configuration.globalUnified) configuration.speakerTuning.eqBands
            else configuration.headphoneTuning.eqBands,
        )
    }

    /** 重置范围跟随声道选择：双耳全清，单耳只清当前声道。 */
    fun resetBands() {
        when (channelMode) {
            0 -> for (i in 0 until EQ_BAND_COUNT) leftDb[i] = 0f
            1 -> for (i in 0 until EQ_BAND_COUNT) rightDb[i] = 0f
            else -> for (i in 0 until EQ_BAND_COUNT) {
                leftDb[i] = 0f
                rightDb[i] = 0f
            }
        }
    }
}

@Composable
internal fun EqPage(state: EqState) {
    PageScaffold(title = "均衡器", largeTitle = "均衡器") {
        item { Spacer(Modifier.height(6.dp)) }
        item { EqGraphCard(state = state) }
        item { EqParameterCard(state = state) }
    }
}

/** 图形仅展示十段参数；外放/耳机在左下，声道循环切换在右下。 */
@Composable
private fun EqGraphCard(state: EqState) {
    PageCard {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.channelMode == 2) "已联动" else "未联动",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "audio-optimizer 均衡器调节",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Text(
                    text = "重置",
                    fontSize = 15.sp,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { state.resetBands() },
                )
            }
            Spacer(Modifier.height(14.dp))
            EqGraph(values = List(EQ_BAND_COUNT) { state.db(it) })
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                for (index in 0 until EQ_BAND_COUNT) {
                    Text(
                        text = formatFrequency(state.frequency(index)),
                        modifier = Modifier.weight(1f),
                        fontSize = 9.sp,
                        textAlign = TextAlign.Center,
                        color = if (index == state.selectedBand) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                for (index in 0 until EQ_BAND_COUNT) {
                    Text(
                        text = formatSignedNumber(state.db(index)),
                        modifier = Modifier.weight(1f),
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (state.outputMode == 0) "外放" else "耳机",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { state.outputMode = 1 - state.outputMode },
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = when (state.channelMode) {
                        0 -> "左"
                        1 -> "右"
                        else -> "联动"
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { state.cycleChannel() },
                )
            }
        }
    }
}

/** 参考系统均衡器：纯色填充、平顶藏入圆钮、另一端圆角，圆钮与轨道近乎同宽。 */
@Composable
private fun EqGraph(values: List<Float>) {
    val primary = MiuixTheme.colorScheme.primary
    val trackColor = Color(0xFFF4F5F7)
    val baselineColor = Color(0x100B68D5)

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

            val value = rawValue.coerceIn(EQ_MIN_DB, EQ_MAX_DB)
            val fraction = value / EQ_MAX_DB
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
            drawCircle(
                color = Color.White,
                radius = knobRadius,
                center = Offset(x, knobY),
            )
            drawCircle(
                color = primary,
                radius = knobRadius,
                center = Offset(x, knobY),
                style = Stroke(width = knobStroke),
            )
        }
    }
}

/** 左上角数字循环切换当前段；频率使用与源频段上/下限相同的下拉与输入窗口。 */
@Composable
private fun EqParameterCard(state: EqState) {
    val index = state.selectedBand
    PageCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${index + 1}",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(4.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { state.selectedBand = (state.selectedBand + 1) % EQ_BAND_COUNT },
            )
            Text(
                text = " / $EQ_BAND_COUNT",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        EqFrequencyRow(
            value = state.frequency(index),
            onValueChange = { state.setFrequency(index, it) },
        )
        EqGainSlider(
            value = state.db(index),
            onValueChange = { state.setDb(index, it) },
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
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    val range = EQ_MIN_DB..EQ_MAX_DB

    SliderPreference(
        title = "dB 增益",
        value = value.coerceIn(range),
        valueText = null,
        valueRange = range,
        steps = 99,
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
        onValueChange = { onValueChange(it.coerceIn(range)) },
        onValueChangeFinished = {},
    )

    SliderValueInputDialog(
        show = showDialog,
        title = "dB 增益",
        value = value,
        valueRange = -Float.MAX_VALUE..Float.MAX_VALUE,
        steps = 0,
        onDismiss = { showDialog = false },
        onSave = {
            onValueChange(it)
            showDialog = false
        },
        rangeDescription = "任意数字",
        decimalPlaces = 2,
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
