package moe.styx.styx2m.player.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.styx.common.compose.components.darkScheme
import moe.styx.styx2m.components.player.SegmentedSeekBar
import moe.styx.styx2m.components.player.activeChapterAt
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.handleDPadKeyEvents
import moe.styx.styx2m.misc.secondsDurationString

@Composable
internal fun TvSeekPreviewOverlay(
    visible: Boolean,
    delta: Long,
    targetPosition: Long,
    chapterTitle: String? = null,
    modifier: Modifier = Modifier
) {
    if (!visible) return

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = darkScheme.surfaceContainerLow.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, darkScheme.primary.copy(alpha = 0.6f))
    ) {
        val text = buildList {
            when {
                delta > 0 -> add("+${delta.secondsDurationString()}")
                delta < 0 -> add("-${(-delta).secondsDurationString()}")
            }
            add(targetPosition.secondsDurationString())
            if (!chapterTitle.isNullOrBlank()) add(chapterTitle)
        }.joinToString(" · ")

        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            style = TextStyle(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = darkScheme.primary,
                fontFeatureSettings = "tnum"
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun TvPlayerSeekBar(
    progress: Long,
    cacheEnd: Long,
    duration: Long,
    chapters: List<Chapter>,
    previewPosition: Long?,
    focusRequester: FocusRequester,
    retainFocusVisual: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: () -> Unit,
    onFocused: () -> Unit,
    onFocusLost: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    onConfirmSeek: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val visuallyFocused = isFocused || retainFocusVisual
    val displayPosition = previewPosition ?: progress
    val displayDelta = displayPosition - progress
    val remainingSeconds = (duration - displayPosition).coerceAtLeast(0L)
    val activeChapter = activeChapterAt(chapters, displayPosition)

    val trackHeight by animateDpAsState(
        targetValue = if (visuallyFocused) 6.dp else 4.dp,
        animationSpec = tween(150),
        label = "tvSeekHeight"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (visuallyFocused) darkScheme.primary else Color.White,
        animationSpec = tween(150),
        label = "tvSeekThumb"
    )
    val timeColor by animateColorAsState(
        targetValue = if (visuallyFocused) darkScheme.primary else Color.White.copy(alpha = 0.92f),
        animationSpec = tween(150),
        label = "tvSeekTime"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AnimatedVisibility(
            visible = visuallyFocused,
            enter = fadeIn(tween(130)),
            exit = fadeOut(tween(110))
        ) {
            TvSeekPreviewOverlay(
                visible = true,
                delta = displayDelta,
                targetPosition = displayPosition,
                chapterTitle = activeChapter?.title
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged {
                    isFocused = it.isFocused
                    if (it.isFocused) onFocused() else onFocusLost()
                }
                .handleDPadKeyEvents(
                    onLeft = onSeekBackward,
                    onRight = onSeekForward,
                    onUp = onMoveUp,
                    onDown = onMoveDown,
                    onEnter = onConfirmSeek
                )
                .focusable(interactionSource = interactionSource),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = displayPosition.secondsDurationString(),
                style = TextStyle(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = timeColor,
                    fontFeatureSettings = "tnum"
                )
            )

            SegmentedSeekBar(
                progressSeconds = progress,
                durationSeconds = duration,
                cacheEndSeconds = cacheEnd,
                chapters = chapters,
                previewSeconds = previewPosition,
                interactive = false,
                modifier = Modifier.weight(1f),
                trackHeight = trackHeight,
                activeTrackHeight = 6.dp,
                segmentGap = 3.dp,
                touchHeight = 22.dp,
                playedColor = darkScheme.primary,
                unplayedColor = Color.White.copy(alpha = 0.26f),
                specialUnplayedColor = darkScheme.secondary.copy(alpha = 0.55f),
                bufferedColor = Color.White.copy(alpha = 0.36f),
                thumbColor = thumbColor
            )

            Text(
                text = if (duration > 0L) "-${remainingSeconds.secondsDurationString()}" else "00:00",
                style = TextStyle(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.92f),
                    fontFeatureSettings = "tnum"
                )
            )
        }
    }
}
