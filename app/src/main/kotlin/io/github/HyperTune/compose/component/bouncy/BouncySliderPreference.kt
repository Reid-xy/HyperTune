package io.github.HyperTune.compose.component.bouncy

import androidx.annotation.IntRange
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentColors
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 与 Miuix 原生 SliderPreference 完全同款样式/交互的本地版本，
 * 唯一差别：内部 Slider 使用 [BouncySliderCore] 的放大白点动画（按下放大到 1.5 倍、
 * spring(0.6, 987) 回弹，和开关同款节奏）。绘制、间距、颜色、箭头全部照抄原生，未改样式。
 */
@Composable
fun BouncySliderPreference(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    titleColor: BasicComponentColors = BasicComponentDefaults.titleColor(),
    summary: String? = null,
    summaryColor: BasicComponentColors = BasicComponentDefaults.summaryColor(),
    startAction: @Composable (() -> Unit)? = null,
    valueText: String? = null,
    endActions: @Composable (RowScope.() -> Unit)? = null,
    bottomAction: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    holdDownState: Boolean = false,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    @IntRange(from = 0) steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    reverseDirection: Boolean = false,
    sliderHeight: Dp = SliderDefaults.MinHeight,
    sliderColors: SliderColors = SliderDefaults.sliderColors(),
    hapticEffect: SliderDefaults.SliderHapticEffect = SliderDefaults.DefaultHapticEffect,
    showKeyPoints: Boolean = false,
    keyPoints: List<Float>? = null,
    magnetThreshold: Float = 0.02f,
    insideMargin: PaddingValues = BasicComponentDefaults.InsideMargin,
) {
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val stableOnValueChange = remember { { v: Float -> currentOnValueChange(v) } }
    val showArrow = onClick != null
    val showEndArea = valueText != null || endActions != null || showArrow

    BasicComponent(
        modifier = modifier,
        insideMargin = insideMargin,
        title = title,
        titleColor = titleColor,
        summary = summary,
        summaryColor = summaryColor,
        startAction = startAction,
        endActions = if (showEndArea) {
            {
                Row(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .align(Alignment.CenterVertically)
                        .weight(1f, fill = false),
                ) {
                    if (valueText != null) {
                        Text(
                            text = valueText,
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = if (enabled) MiuixTheme.colorScheme.onSurfaceVariantActions else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
                        )
                    }
                    endActions?.invoke(this)
                }
                if (showArrow) {
                    SliderPreferenceArrowIcon(enabled = enabled)
                }
            }
        } else {
            null
        },
        bottomAction = {
            if (bottomAction != null) {
                Column {
                    bottomAction.invoke()
                    Slider(
                        value = value,
                        onValueChange = stableOnValueChange,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = enabled,
                        valueRange = valueRange,
                        steps = steps,
                        onValueChangeFinished = onValueChangeFinished,
                        reverseDirection = reverseDirection,
                        height = sliderHeight,
                        colors = sliderColors,
                        hapticEffect = hapticEffect,
                        showKeyPoints = showKeyPoints,
                        keyPoints = keyPoints,
                        magnetThreshold = magnetThreshold,
                    )
                }
            } else {
                Slider(
                    value = value,
                    onValueChange = stableOnValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled,
                    valueRange = valueRange,
                    steps = steps,
                    onValueChangeFinished = onValueChangeFinished,
                    reverseDirection = reverseDirection,
                    height = sliderHeight,
                    colors = sliderColors,
                    hapticEffect = hapticEffect,
                    showKeyPoints = showKeyPoints,
                    keyPoints = keyPoints,
                    magnetThreshold = magnetThreshold,
                )
            }
        },
        onClick = onClick,
        holdDownState = holdDownState,
        enabled = enabled,
    )
}

@Composable
private fun RowScope.SliderPreferenceArrowIcon(enabled: Boolean) {
    // 与 Miuix ArrowPreferenceDefaults 完全同款取色，避免跨模块访问其 internal color()。
    val tint = if (enabled) {
        MiuixTheme.colorScheme.onSurfaceVariantActions
    } else {
        MiuixTheme.colorScheme.disabledOnSecondaryVariant
    }
    val tintFilter = remember(tint) { ColorFilter.tint(tint) }
    val layoutDirection = LocalLayoutDirection.current
    val flipModifier = if (layoutDirection == LayoutDirection.Rtl) RtlFlipModifier else Modifier
    Image(
        modifier = Modifier
            .size(width = 10.dp, height = 16.dp)
            .then(flipModifier)
            .align(Alignment.CenterVertically),
        imageVector = MiuixIcons.Basic.ArrowRight,
        contentDescription = null,
        colorFilter = tintFilter,
    )
}

private val RtlFlipModifier = Modifier.graphicsLayer { scaleX = -1f }
