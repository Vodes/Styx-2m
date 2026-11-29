package moe.styx.styx2m.components.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.styx.common.compose.components.darkScheme
import moe.styx.common.extension.containsAny
import moe.styx.styx2m.misc.Chapter

data class SeekSegment(
    val title: String,
    val startFraction: Float,
    val endFraction: Float,
    val isSpecial: Boolean
)

fun normalizeChapterSegments(
    chapters: List<Chapter>,
    durationSeconds: Long
): List<SeekSegment> {
    if (durationSeconds <= 0L) {
        return listOf(SeekSegment(title = "", startFraction = 0f, endFraction = 1f, isSpecial = false))
    }

    val safeDuration = durationSeconds.toFloat()
    val validSorted = chapters
        .filter { !it.time.isNaN() && !it.time.isInfinite() && it.time >= 0f && it.time < safeDuration }
        .sortedBy { it.time }

    if (validSorted.isEmpty()) {
        return listOf(SeekSegment(title = "", startFraction = 0f, endFraction = 1f, isSpecial = false))
    }

    val normalized = mutableListOf<Chapter>()
    for (chapter in validSorted) {
        val last = normalized.lastOrNull()
        if (last != null && (chapter.time - last.time) < 1f) {
            // Avoid zero/sub-second duplicate chapter boundaries.
            continue
        }
        normalized += chapter
    }

    if (normalized.isEmpty()) {
        return listOf(SeekSegment(title = "", startFraction = 0f, endFraction = 1f, isSpecial = false))
    }

    if (normalized.first().time > 2f) {
        normalized.add(0, Chapter(title = "", time = 0f))
    } else if (normalized.first().time > 0f) {
        normalized[0] = normalized[0].copy(time = 0f)
    }

    return normalized.mapIndexed { index, chapter ->
        val start = (chapter.time / safeDuration).coerceIn(0f, 1f)
        val end = if (index < normalized.lastIndex) {
            (normalized[index + 1].time / safeDuration).coerceIn(start, 1f)
        } else {
            1f
        }
        SeekSegment(
            title = chapter.title,
            startFraction = start,
            endFraction = end,
            isSpecial = chapter.title.isIntroOrOutroChapter()
        )
    }.filter { it.endFraction > it.startFraction }
        .ifEmpty { listOf(SeekSegment(title = "", startFraction = 0f, endFraction = 1f, isSpecial = false)) }
}

fun activeChapterAt(chapters: List<Chapter>, positionSeconds: Long): Chapter? {
    if (chapters.isEmpty()) return null
    val sorted = chapters
        .filter { !it.time.isNaN() && !it.time.isInfinite() && it.time >= 0f }
        .sortedBy { it.time }
    return sorted.lastOrNull { it.time <= positionSeconds + 0.5f } ?: sorted.firstOrNull()
}

private fun String.isIntroOrOutroChapter(): Boolean {
    if (isBlank()) return false
    return containsAny("op", "opening", "intro", "ed", "ending", "credits", "outro")
}

@Composable
fun SegmentedSeekBar(
    progressSeconds: Long,
    durationSeconds: Long,
    cacheEndSeconds: Long = 0L,
    chapters: List<Chapter> = emptyList(),
    previewSeconds: Long? = null,
    interactive: Boolean = true,
    onScrubStart: () -> Unit = {},
    onScrubChange: (Long) -> Unit = {},
    onScrubFinish: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
    trackHeight: Dp = 4.dp,
    activeTrackHeight: Dp = 6.dp,
    segmentGap: Dp = 3.dp,
    touchHeight: Dp = 34.dp,
    playedColor: Color = darkScheme.primary,
    unplayedColor: Color = Color.White.copy(alpha = 0.26f),
    specialUnplayedColor: Color = darkScheme.secondary.copy(alpha = 0.55f),
    bufferedColor: Color = Color.White.copy(alpha = 0.36f),
    thumbColor: Color = Color.White
) {
    val safeDuration = durationSeconds.coerceAtLeast(0L)
    val segments = remember(chapters, safeDuration) {
        normalizeChapterSegments(chapters, safeDuration)
    }

    var isDragging by remember { mutableStateOf(false) }
    var dragSeconds by remember { mutableFloatStateOf(progressSeconds.toFloat()) }
    var widthPx by remember { mutableFloatStateOf(1f) }

    val latestDuration by rememberUpdatedState(safeDuration)
    val latestOnScrubStart by rememberUpdatedState(onScrubStart)
    val latestOnScrubChange by rememberUpdatedState(onScrubChange)
    val latestOnScrubFinish by rememberUpdatedState(onScrubFinish)

    val displayedSeconds = when {
        isDragging -> dragSeconds
        previewSeconds != null -> previewSeconds.toFloat()
        else -> progressSeconds.toFloat()
    }.coerceIn(0f, safeDuration.toFloat().coerceAtLeast(1f))

    val progressFraction = if (safeDuration > 0L) (displayedSeconds / safeDuration.toFloat()).coerceIn(0f, 1f) else 0f
    val bufferFraction = if (safeDuration > 0L) (cacheEndSeconds.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) else 0f

    val animatedBarHeight by animateDpAsState(
        targetValue = if (isDragging) activeTrackHeight else trackHeight,
        label = "seekbarHeight"
    )
    val animatedThumbHeight by animateDpAsState(
        targetValue = if (isDragging) 20.dp else 15.dp,
        label = "seekbarThumbHeight"
    )
    val animatedThumbWidth by animateDpAsState(
        targetValue = if (isDragging) 4.5.dp else 3.dp,
        label = "seekbarThumbWidth"
    )

    fun xToSeconds(x: Float): Long {
        if (latestDuration <= 0L) return 0L
        val fraction = (x / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        return (fraction * latestDuration).toLong().coerceIn(0L, (latestDuration - 1L).coerceAtLeast(0L))
    }

    val gestureModifier = if (interactive && safeDuration > 0L) {
        Modifier
            .pointerInput(safeDuration) {
                detectTapGestures { offset ->
                    val target = xToSeconds(offset.x)
                    latestOnScrubStart()
                    latestOnScrubChange(target)
                    latestOnScrubFinish(target)
                }
            }
            .pointerInput(safeDuration) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        val target = xToSeconds(offset.x)
                        dragSeconds = target.toFloat()
                        latestOnScrubStart()
                        latestOnScrubChange(target)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val target = xToSeconds(change.position.x)
                        dragSeconds = target.toFloat()
                        latestOnScrubChange(target)
                    },
                    onDragEnd = {
                        val finalTarget = dragSeconds.toLong().coerceIn(0L, (latestDuration - 1L).coerceAtLeast(0L))
                        isDragging = false
                        latestOnScrubFinish(finalTarget)
                    },
                    onDragCancel = {
                        isDragging = false
                    }
                )
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(touchHeight)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .then(gestureModifier),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(touchHeight)
        ) {
            val totalWidth = size.width
            if (totalWidth <= 0f) return@Canvas

            val barHeightPx = animatedBarHeight.toPx()
            val barTop = (size.height - barHeightPx) / 2f
            val cornerRadius = CornerRadius(barHeightPx / 2f, barHeightPx / 2f)
            val gapPx = if (segments.size > 1) segmentGap.toPx() else 0f
            val halfGap = gapPx / 2f

            val progressX = (progressFraction * totalWidth).coerceIn(0f, totalWidth)
            val bufferX = (bufferFraction * totalWidth).coerceIn(0f, totalWidth)

            segments.forEachIndexed { index, segment ->
                val rawStart = segment.startFraction * totalWidth
                val rawEnd = segment.endFraction * totalWidth
                val segLeft = if (index == 0) rawStart else (rawStart + halfGap)
                val segRight = if (index == segments.lastIndex) rawEnd else (rawEnd - halfGap)
                val segWidth = (segRight - segLeft).coerceAtLeast(2f)
                val clampedRight = (segLeft + segWidth).coerceAtMost(totalWidth)

                val segRect = Rect(
                    left = segLeft,
                    top = barTop,
                    right = clampedRight,
                    bottom = barTop + barHeightPx
                )

                val segPath = Path().apply {
                    addRoundRect(RoundRect(segRect, cornerRadius))
                }

                clipPath(segPath) {
                    // Base unplayed segment
                    drawRect(
                        color = if (segment.isSpecial) specialUnplayedColor else unplayedColor,
                        topLeft = Offset(segRect.left, segRect.top),
                        size = Size(segRect.width, segRect.height)
                    )

                    // Buffered / read-ahead overlay
                    if (bufferX > segRect.left) {
                        val bufferedRight = bufferX.coerceAtMost(segRect.right)
                        if (bufferedRight > segRect.left) {
                            drawRect(
                                color = bufferedColor,
                                topLeft = Offset(segRect.left, segRect.top),
                                size = Size(bufferedRight - segRect.left, segRect.height)
                            )
                        }
                    }

                    // Played progress fill
                    if (progressX > segRect.left) {
                        val playedRight = progressX.coerceAtMost(segRect.right)
                        if (playedRight > segRect.left) {
                            drawRect(
                                color = playedColor,
                                topLeft = Offset(segRect.left, segRect.top),
                                size = Size(playedRight - segRect.left, segRect.height)
                            )
                        }
                    }
                }
            }

            // Crisp vertical pill thumb (Plezy style)
            val thumbW = animatedThumbWidth.toPx()
            val thumbH = animatedThumbHeight.toPx()
            val thumbCenterX = progressX.coerceIn(thumbW / 2f, (totalWidth - thumbW / 2f).coerceAtLeast(thumbW / 2f))
            val thumbTop = (size.height - thumbH) / 2f

            // Subtle dark halo so the pill stays sharp over bright scenes
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = Offset(thumbCenterX - thumbW / 2f - 1.dp.toPx(), thumbTop - 1.dp.toPx()),
                size = Size(thumbW + 2.dp.toPx(), thumbH + 2.dp.toPx()),
                cornerRadius = CornerRadius((thumbW + 2.dp.toPx()) / 2f, (thumbW + 2.dp.toPx()) / 2f)
            )
            drawRoundRect(
                color = thumbColor,
                topLeft = Offset(thumbCenterX - thumbW / 2f, thumbTop),
                size = Size(thumbW, thumbH),
                cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f)
            )
        }
    }
}
