package moe.styx.styx2m.player.touch

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class SwipeGestureType {
    BRIGHTNESS,
    VOLUME
}

fun Modifier.touchPlayerGestures(
    scope: CoroutineScope,
    isLocked: Boolean,
    onSingleTap: () -> Unit,
    onDoubleTapLeft: () -> Unit,
    onDoubleTapRight: () -> Unit,
    onSpeedBoostStart: () -> Unit,
    onSpeedBoostEnd: () -> Unit,
    onVerticalSwipeStart: (SwipeGestureType) -> Unit,
    onVerticalSwipeDelta: (SwipeGestureType, Float) -> Unit,
    onVerticalSwipeEnd: () -> Unit,
    onHorizontalSwipeStart: () -> Unit = {},
    onHorizontalSwipeDelta: (Float) -> Unit = {},
    onHorizontalSwipeEnd: (Boolean) -> Unit = {}
): Modifier = pointerInput(isLocked) {
    val touchSlop = viewConfiguration.touchSlop
    val longPressTimeoutMs = 380L
    val doubleTapTimeoutMs = 230L
    val verticalDeadzonePx = 36.dp.toPx()
    val horizontalEdgeDeadzonePx = 32.dp.toPx()

    var pendingSingleTapJob: Job? = null
    var lastTapTimeMs = 0L
    var lastTapWasLeft = false

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val downPos = down.position
        val width = size.width.toFloat().coerceAtLeast(1f)
        val height = size.height.toFloat().coerceAtLeast(1f)
        val isLeftSide = downPos.x < (width / 2f)
        val inVerticalDeadzone = downPos.y < verticalDeadzonePx || downPos.y > (height - verticalDeadzonePx)
        val inHorizontalEdgeDeadzone = downPos.x < horizontalEdgeDeadzonePx || downPos.x > (width - horizontalEdgeDeadzonePx)

        if (isLocked) {
            var moved = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    if (!moved) {
                        onSingleTap()
                    }
                    break
                }
                if ((change.position - downPos).getDistance() > touchSlop) {
                    moved = true
                }
            }
            return@awaitEachGesture
        }

        var mode = GestureMode.PENDING
        var swipeType: SwipeGestureType? = null
        var speedBoostActive = false
        var horizontalCancelled = false
        var totalDx = 0f
        var totalDy = 0f

        val longPressJob = scope.launch {
            delay(longPressTimeoutMs)
            if (mode == GestureMode.PENDING) {
                mode = GestureMode.SPEED_BOOST
                speedBoostActive = true
                pendingSingleTapJob?.cancel()
                pendingSingleTapJob = null
                onSpeedBoostStart()
            }
        }

        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) {
                    break
                }

                // Multi-touch cancels single-finger gesture detection cleanly.
                if (event.changes.count { it.pressed } > 1) {
                    longPressJob.cancel()
                    if (mode == GestureMode.HORIZONTAL_SEEK) {
                        horizontalCancelled = true
                    }
                    if (mode == GestureMode.PENDING) {
                        mode = GestureMode.CANCELLED
                    }
                    continue
                }

                val delta = change.positionChange()
                totalDx += delta.x
                totalDy += delta.y

                when (mode) {
                    GestureMode.PENDING -> {
                        if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.2f && !inVerticalDeadzone) {
                            longPressJob.cancel()
                            pendingSingleTapJob?.cancel()
                            pendingSingleTapJob = null
                            mode = GestureMode.VERTICAL_SWIPE
                            val type = if (isLeftSide) SwipeGestureType.BRIGHTNESS else SwipeGestureType.VOLUME
                            swipeType = type
                            onVerticalSwipeStart(type)
                            val normalizedDelta = (-delta.y) / (height * 0.65f).coerceAtLeast(1f)
                            onVerticalSwipeDelta(type, normalizedDelta)
                            change.consume()
                        } else if (
                            abs(totalDx) > touchSlop &&
                            abs(totalDx) > abs(totalDy) * 1.2f &&
                            !inVerticalDeadzone &&
                            !inHorizontalEdgeDeadzone
                        ) {
                            longPressJob.cancel()
                            pendingSingleTapJob?.cancel()
                            pendingSingleTapJob = null
                            mode = GestureMode.HORIZONTAL_SEEK
                            onHorizontalSwipeStart()
                            onHorizontalSwipeDelta(totalDx / width)
                            change.consume()
                        } else if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                            longPressJob.cancel()
                            mode = GestureMode.CANCELLED
                        }
                    }

                    GestureMode.VERTICAL_SWIPE -> {
                        val type = swipeType
                        if (type != null && delta.y != 0f) {
                            val normalizedDelta = (-delta.y) / (height * 0.65f).coerceAtLeast(1f)
                            onVerticalSwipeDelta(type, normalizedDelta)
                        }
                        change.consume()
                    }

                    GestureMode.HORIZONTAL_SEEK -> {
                        if (!horizontalCancelled && delta.x != 0f) {
                            onHorizontalSwipeDelta(delta.x / width)
                        }
                        change.consume()
                    }

                    GestureMode.SPEED_BOOST -> {
                        change.consume()
                    }

                    GestureMode.CANCELLED -> Unit
                }
            }
        } finally {
            longPressJob.cancel()
            if (speedBoostActive) {
                onSpeedBoostEnd()
            }
            if (mode == GestureMode.VERTICAL_SWIPE) {
                onVerticalSwipeEnd()
            }
            if (mode == GestureMode.HORIZONTAL_SEEK) {
                onHorizontalSwipeEnd(horizontalCancelled)
            }
        }

        if (mode == GestureMode.PENDING) {
            val nowMs = down.uptimeMillis
            val isDoubleTap = pendingSingleTapJob?.isActive == true &&
                    (nowMs - lastTapTimeMs) <= doubleTapTimeoutMs &&
                    lastTapWasLeft == isLeftSide

            if (isDoubleTap) {
                pendingSingleTapJob?.cancel()
                pendingSingleTapJob = null
                lastTapTimeMs = 0L
                if (isLeftSide) onDoubleTapLeft() else onDoubleTapRight()
            } else {
                lastTapTimeMs = nowMs
                lastTapWasLeft = isLeftSide
                pendingSingleTapJob?.cancel()
                pendingSingleTapJob = scope.launch {
                    delay(doubleTapTimeoutMs)
                    onSingleTap()
                }
            }
        }
    }
}

private enum class GestureMode {
    PENDING,
    VERTICAL_SWIPE,
    HORIZONTAL_SEEK,
    SPEED_BOOST,
    CANCELLED
}
