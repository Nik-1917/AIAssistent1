package com.example.aiassistent1.presentation.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private val MinPageSwipeDistance = 64.dp
private const val HorizontalDominance = 1.5f

/** Commit one adjacent page on release. AnimatedContent handles the transition. */
internal fun Modifier.pageSwipe(
    onSwipeLeft: (() -> Unit)? = null,
    onSwipeRight: (() -> Unit)? = null,
): Modifier = pointerInput(onSwipeLeft, onSwipeRight) {
    val minDistance = MinPageSwipeDistance.toPx()
    awaitEachGesture {
        // Tappable messages and calendar dates can consume the initial down.
        val down = awaitFirstDown(requireUnconsumed = false)
        var horizontal = false
        while (true) {
            val change = awaitPointerEvent().changes.singleOrNull() ?: return@awaitEachGesture
            if (change.id != down.id || change.isConsumed) return@awaitEachGesture
            val delta = change.position - down.position
            if (!horizontal) {
                if (!change.pressed ||
                    change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
                ) return@awaitEachGesture
                if (delta.getDistance() < viewConfiguration.touchSlop) continue
                if (abs(delta.x) < abs(delta.y) * HorizontalDominance) return@awaitEachGesture
                horizontal = true
            }
            if (change.changedToUp()) {
                if (abs(delta.x) >= minDistance && abs(delta.x) >= abs(delta.y) * HorizontalDominance) {
                    if (delta.x < 0) onSwipeLeft?.invoke() else onSwipeRight?.invoke()
                }
                return@awaitEachGesture
            }
            change.consume()
        }
    }
}
