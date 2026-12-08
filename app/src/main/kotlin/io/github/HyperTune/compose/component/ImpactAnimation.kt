package io.github.HyperTune.compose.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 一次「撞击」事件。由开关卡片在 toggle 时发出，广播给页面内所有登记过的卡片。
 * [sourceKey] 标识发起卡片，[sourceTop] 是它在屏幕上的纵向位置，用于判断谁在它下方。
 */
internal data class ImpactEvent(
    val sourceKey: String,
    val expanding: Boolean,
    val sourceTop: Float,
    val seq: Long,
)

/**
 * 跨卡片的撞击事件总线。页面级 remember 一份，所有 [ImpactCard] 共享。
 * 每张卡片把自己登记进来（key -> 屏幕 y），emit 时记录发起者位置，
 * 其它卡片据此判断自己在上方还是下方，以及是否在屏幕外。
 */
internal class ImpactBus {
    var event by mutableStateOf<ImpactEvent?>(null)
        private set
    private var seq = 0L
    val positions = mutableMapOf<String, Float>()

    fun emit(sourceKey: String, expanding: Boolean) {
        seq += 1
        event = ImpactEvent(sourceKey, expanding, positions[sourceKey] ?: 0f, seq)
    }
}

@Composable
internal fun rememberImpactBus(): ImpactBus = remember { ImpactBus() }

/**
 * 给一张卡片附加「被撞击」的物理位移。
 *
 * 原理：用带初速度的弹簧，从 0 冲出去再被拉回，形成「顶一下 + 逐次减弱的回弹」。
 * - 展开：下方卡片被小卡片顶开（向下），弹回两下。
 * - 收回：下方卡片向上飞起顶前面的卡片，随后回落弹回；被顶的发起卡片自身也抖一下。
 * - 屏幕外的卡片不做撞击动画，随布局直接归位，避免低端机卡顿。
 */
@Composable
internal fun ImpactCard(
    bus: ImpactBus,
    cardKey: String,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val screenHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }

    val offset = remember { Animatable(0f) }
    var visible by remember { mutableStateOf(true) }
    var myTop by remember { mutableFloatStateOf(0f) }

    // 登记自己的纵向位置与可见性，供总线判断相对关系与是否需要跳过动画。
    LaunchedEffect(cardKey) {
        bus.positions[cardKey] = myTop
    }

    Box(
        modifier = Modifier
            .onGloballyPositioned { coords ->
                val bounds: Rect = coords.boundsInWindow()
                myTop = bounds.top
                bus.positions[cardKey] = bounds.top
                visible = bounds.bottom > 0f && bounds.top < screenHeightPx
            }
            .graphicsLayer { translationY = offset.value },
    ) {
        content()
    }

    LaunchedEffect(bus.event?.seq) {
        val ev = bus.event ?: return@LaunchedEffect
        // 屏幕外：直接归位，不参与撞击动画。
        if (!visible) {
            offset.snapTo(0f)
            return@LaunchedEffect
        }

        // 被顶的发起卡片：收回时自身抖动（向下被压再弹回），展开时不动。
        if (ev.sourceKey == cardKey) {
            if (!ev.expanding) {
                offset.snapTo(0f)
                offset.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.24f,
                        stiffness = 340f,
                        visibilityThreshold = 0.05f,
                    ),
                    initialVelocity = 620f,
                )
            }
            return@LaunchedEffect
        }

        // 只处理位于发起卡片下方的卡片。
        if (myTop <= ev.sourceTop + 1f) return@LaunchedEffect

        // 距离越远，起跳越晚一点点，形成从上到下的连锁传递。
        val distance = (myTop - ev.sourceTop).roundToInt()
        val delayMs = (distance / 26).coerceIn(0, 90)
        delay(delayMs.toLong())

        // 展开→被小卡片顶开（正方向/向下）；收回→向上飞起顶前面的卡片（负方向/向上）。
        val direction = if (ev.expanding) 1f else -1f
        val velocity = direction * 1500f
        offset.snapTo(0f)
        offset.animateTo(
            targetValue = 0f,
            animationSpec = spring(
                dampingRatio = 0.28f,
                stiffness = 300f,
                visibilityThreshold = 0.05f,
            ),
            initialVelocity = velocity,
        )
    }
}
