package com.zhouyp.justdid.ui.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Observe a real finger gesture on the report list without consuming its touch
 * events. LazyColumn keeps its own drag and fling, including short/empty lists.
 * Only motion starting at a content boundary contributes to the date gesture;
 * a move that reaches the edge is left to the list, subsequent moves qualify.
 */
@Composable
internal fun Modifier.weekReportBoundarySwipe(
    listState: LazyListState,
    gestureKey: Any?,
    ready: () -> Boolean,
    onFeedback: (WeekReportSwipeDirection?) -> Unit,
    onSwitch: (WeekReportSwipeDirection) -> Unit
): Modifier {
    val currentReady = rememberUpdatedState(ready)
    val currentFeedback = rememberUpdatedState(onFeedback)
    val currentSwitch = rememberUpdatedState(onSwitch)
    return pointerInput(listState, gestureKey) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val gesture = WeekReportSwipeGesture(34.dp.toPx(), viewConfiguration.touchSlop)
            // Touching to stop an earlier fling must not immediately turn it
            // into a date switch. Restrict this to an actual touch gesture.
            var permitted = (down.type == PointerType.Touch || down.type == PointerType.Stylus) &&
                !down.isConsumed && currentReady.value() && !listState.isScrollInProgress
            if (!permitted) gesture.cancel()
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || event.changes.count { it.pressed || it.previousPressed } > 1) {
                        gesture.cancel()
                        permitted = false
                        break
                    }
                    // Initial precedes the child list's Main-pass consumption.
                    // An already consumed change belongs to another recognizer,
                    // or is a synthesized cancellation; never turn it into a jump.
                    if (change.isConsumed || !currentReady.value()) {
                        permitted = false
                        gesture.cancel()
                        currentFeedback.value(null)
                    }
                    if (!change.pressed) {
                        val direction = if (permitted && change.previousPressed &&
                            event.type == PointerEventType.Release) gesture.finish() else null
                        // Let the list handle its own genuine pointer-up first.
                        // No nested-scroll fling callbacks can invoke this path.
                        awaitPointerEvent(PointerEventPass.Final)
                        if (direction != null && currentReady.value()) currentSwitch.value(direction)
                        break
                    }
                    if (permitted) {
                        val delta = change.position - change.previousPosition
                        // This is a reverse-layout LazyColumn: negative physical
                        // Y moves towards its visual bottom / smaller indices.
                        val atBoundary = when {
                            delta.y < 0f -> !listState.canScrollBackward
                            delta.y > 0f -> !listState.canScrollForward
                            else -> true // No vertical movement: preserve accumulated edge travel.
                        }
                        currentFeedback.value(gesture.move(delta.x, delta.y, atBoundary))
                    }
                    // Observe only; no consume(), no synthetic scroll and no
                    // interference with the child's ordinary tap/drag/fling.
                    awaitPointerEvent(PointerEventPass.Final)
                }
            } finally {
                gesture.cancel()
                currentFeedback.value(null)
            }
        }
    }
}
