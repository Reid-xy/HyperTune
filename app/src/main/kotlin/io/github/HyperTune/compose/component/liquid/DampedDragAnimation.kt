// Adapted from the compose-miuix-ui LiquidGlassNavigationBar example (Apache-2.0).
// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0

package io.github.HyperTune.compose.component.liquid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    initialValue: Float,
    private val valueRange: ClosedFloatingPointRange<Float>,
    private val onDragStarted: DampedDragAnimation.(Offset) -> Unit,
    private val onDragStopped: DampedDragAnimation.() -> Unit,
    private val onDragCancelled: DampedDragAnimation.() -> Unit,
    private val onDrag: DampedDragAnimation.(Offset) -> Unit,
) {
    private val valueSpec = spring(0.55f, 400f, 0.001f)
    private val valueAnimation = Animatable(initialValue, 0.001f)
    private val pressAnimation = Animatable(0f, 0.001f)
    private var pressJob: Job? = null
    private var releaseJob: Job? = null
    private var valueJob: Job? = null

    var targetValue = initialValue
        private set
    val value: Float get() = valueAnimation.value
    val pressProgress: Float get() = pressAnimation.value
    var isDragging = false
        private set

    val modifier = Modifier.pointerInput(this) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            isDragging = true
            press()
            onDragStarted(down.position)
            var completed = false
            try {
                completed = trackDrag(down.id) { onDrag(it) }
            } finally {
                isDragging = false
                if (completed) onDragStopped() else onDragCancelled()
                release()
            }
        }
    }

    fun updateValue(value: Float) {
        moveTo(value)
    }

    /** HorizontalPager 的进度需要逐帧 1:1 写入，不能再经过一次补间。 */
    fun snapToValue(value: Float) {
        val target = value.coerceIn(valueRange)
        if (target == targetValue && target == this.value) return
        targetValue = target
        valueJob?.cancel()
        valueJob = animationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            valueAnimation.snapTo(target)
        }
    }

    fun animateToValue(value: Float) {
        press()
        moveTo(value)
        release()
    }

    private fun moveTo(value: Float) {
        val target = value.coerceIn(valueRange)
        if (target == targetValue) return
        targetValue = target
        valueJob?.cancel()
        valueJob = animationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            valueAnimation.animateTo(target, valueSpec)
        }
    }

    private fun press() {
        releaseJob?.cancel()
        pressJob?.cancel()
        pressJob = animationScope.launch {
            pressAnimation.animateTo(1f, valueSpec)
        }
    }

    private fun release() {
        releaseJob?.cancel()
        releaseJob = animationScope.launch {
            withFrameMillis { }
            val threshold = ((valueRange.endInclusive - valueRange.start) * 0.025f).coerceAtLeast(0.001f)
            snapshotFlow { abs(value - valueAnimation.targetValue) <= threshold }.first { it }
            pressAnimation.animateTo(0f, valueSpec)
        }
    }
}

private suspend fun AwaitPointerEventScope.trackDrag(
    pointerId: PointerId,
    onDrag: (Offset) -> Unit,
): Boolean {
    var pointer = pointerId
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == pointer } ?: return false
        if (change.isConsumed) return false
        val movement = change.positionChange()
        if (movement != Offset.Zero) {
            onDrag(movement)
            change.consume()
        }
        if (change.changedToUpIgnoreConsumed()) {
            change.consume()
            pointer = event.changes.firstOrNull { it.pressed }?.id ?: return true
        }
    }
}
