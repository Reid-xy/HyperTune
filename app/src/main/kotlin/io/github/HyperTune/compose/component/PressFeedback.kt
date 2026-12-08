package io.github.HyperTune.compose.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch

/**
 * 统一的点击回弹反馈：按下先缩到 0.88，再用低阻尼弹簧弹回并轻微过冲，
 * 节奏与场景 chip、Miuix 开关一致（spring damping 0.42 / stiffness 420）。
 *
 * 只作用于交互反馈（graphicsLayer 缩放），不改组件任何视觉样式、颜色、圆角。
 * 用于那些 indication=null 的裸文字点击（重置、外放/耳机、左/右/联动、频段号等），
 * 让它们拥有和其它控件一致的点击回弹手感。
 */
internal fun Modifier.clickableWithPressFeedback(
    onClick: () -> Unit,
): Modifier = composed {
    val press = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val interactionSource = remember { MutableInteractionSource() }
    this
        .graphicsLayer {
            val s = press.value
            scaleX = s
            scaleY = s
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
        ) {
            scope.launch {
                press.snapTo(0.88f)
                press.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.42f, stiffness = 420f),
                )
            }
            onClick()
        }
}
