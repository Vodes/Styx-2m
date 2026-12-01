package moe.styx.styx2m.misc

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.*

private val DPadEventsKeyCodes = setOf(
    Key.Enter,
    Key.NumPadEnter,
    Key.DirectionCenter,
    Key.DirectionRight,
    Key.DirectionLeft,
    Key.DirectionUp,
    Key.DirectionDown,
    Key.MediaPlayPause,
    Key.MediaPlay,
    Key.Back,
    Key.Escape
)

private class DPadEnterHoldState {
    var downEvents: Int = 0
    var longPressFired: Boolean = false
}

fun Modifier.handleDPadKeyEvents(
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
    onEnter: (() -> Unit)? = null,
    onLongEnter: (() -> Unit)? = null,
    onPlayPause: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null
): Modifier = composed {
    val holdState = remember { DPadEnterHoldState() }
    onPreviewKeyEvent { event ->
        if (event.key !in DPadEventsKeyCodes) return@onPreviewKeyEvent false

        when (event.key) {
            Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                if (onEnter == null && onLongEnter == null) return@onPreviewKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> {
                        holdState.downEvents += 1
                        if (onLongEnter != null && !holdState.longPressFired && holdState.downEvents >= 2) {
                            holdState.longPressFired = true
                            onLongEnter()
                        }
                        true
                    }

                    KeyEventType.KeyUp -> {
                        val wasLongPress = holdState.longPressFired
                        holdState.downEvents = 0
                        holdState.longPressFired = false
                        if (!wasLongPress) {
                            onEnter?.invoke()
                        }
                        true
                    }

                    else -> false
                }
            }

            Key.MediaPlayPause, Key.MediaPlay -> {
                onPlayPause?.let { handler ->
                    if (event.type == KeyEventType.KeyUp) handler()
                    return@onPreviewKeyEvent true
                }
                false
            }

            Key.Back, Key.Escape -> {
                onBack?.let { handler ->
                    if (event.type == KeyEventType.KeyUp) handler()
                    return@onPreviewKeyEvent true
                }
                false
            }

            Key.DirectionLeft -> {
                onLeft?.let { handler ->
                    if (event.type == KeyEventType.KeyUp) handler()
                    return@onPreviewKeyEvent true
                }
                false
            }

            Key.DirectionUp -> {
                onUp?.let { handler ->
                    if (event.type == KeyEventType.KeyUp) handler()
                    return@onPreviewKeyEvent true
                }
                false
            }

            Key.DirectionDown -> {
                onDown?.let { handler ->
                    if (event.type == KeyEventType.KeyUp) handler()
                    return@onPreviewKeyEvent true
                }
                false
            }

            Key.DirectionRight -> {
                onRight?.let { handler ->
                    if (event.type == KeyEventType.KeyUp) handler()
                    return@onPreviewKeyEvent true
                }
                false
            }

            else -> false
        }
    }
}
