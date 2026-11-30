package moe.styx.styx2m.player.tv

import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.common.compose.extensions.clickableNoIndicator
import moe.styx.styx2m.components.player.SpecialChapterBadge
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.handleDPadKeyEvents
import moe.styx.styx2m.misc.secondsDurationString
import moe.styx.styx2m.player.activeChapterIndexAt
import moe.styx.styx2m.player.isIntroOrOutroChapter

@Composable
internal fun TvModalOverlayScaffold(
    icon: ImageVector,
    title: String,
    closeContentDescription: String,
    onDismiss: () -> Unit,
    surfaceModifier: Modifier = Modifier.fillMaxWidth(0.50f),
    contentSpacing: androidx.compose.ui.unit.Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyUp && (it.key == Key.Back || it.key == Key.Escape)) {
                    onDismiss()
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = surfaceModifier,
            shape = AppShapes.extraLarge,
            color = darkScheme.surfaceContainerLow,
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(contentSpacing)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(icon, contentDescription = null, tint = darkScheme.primary, modifier = Modifier.size(20.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = darkScheme.onSurface
                        )
                    }
                    TvPlayerCompactButton(
                        icon = Icons.Default.Close,
                        contentDescription = closeContentDescription,
                        onClick = onDismiss
                    )
                }

                HorizontalDivider(color = darkScheme.outlineVariant.copy(alpha = 0.4f))
                content()
            }
        }
    }
}

private val TvHudPillShape = RoundedCornerShape(24.dp)
private val TvHudPrimaryShape = RoundedCornerShape(16.dp)
private val TvFocusColorSpec = tween<Color>(durationMillis = 100, easing = FastOutSlowInEasing)
private val TvFocusScaleSpec = tween<Float>(durationMillis = 100, easing = FastOutSlowInEasing)

@Composable
internal fun TvHudActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    isPrimary: Boolean = false,
    highlighted: Boolean = false,
    loading: Boolean = false,
    animateIcon: Boolean = false,
    retainFocusVisual: Boolean = false,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)? = null,
    onMoveRight: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val baseModifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier

    val visuallyFocused = enabled && (isFocused || retainFocusVisual)
    val cornerRadiusDp = if (isPrimary) 16.dp else 24.dp
    val buttonShape = if (isPrimary) TvHudPrimaryShape else TvHudPillShape

    val scaleState = animateFloatAsState(
        targetValue = if (visuallyFocused) 1.03f else 1.0f,
        animationSpec = TvFocusScaleSpec,
        label = "tvBtnScale"
    )
    val bgColorState = animateColorAsState(
        targetValue = when {
            !enabled -> Color.Transparent
            visuallyFocused -> darkScheme.primaryContainer
            isPrimary -> darkScheme.surfaceContainerHigh.copy(alpha = 0.85f)
            else -> Color.Transparent
        },
        animationSpec = TvFocusColorSpec,
        label = "tvBtnBg"
    )
    val borderColorState = animateColorAsState(
        targetValue = if (visuallyFocused) darkScheme.primary else Color.Transparent,
        animationSpec = TvFocusColorSpec,
        label = "tvBtnBorder"
    )
    val contentColor = when {
        !enabled -> Color.White.copy(alpha = 0.28f)
        visuallyFocused -> darkScheme.onPrimaryContainer
        highlighted -> darkScheme.primary
        else -> Color.White.copy(alpha = 0.90f)
    }

    Box(
        modifier = baseModifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(buttonShape)
            .drawBehind {
                val cornerPx = minOf(cornerRadiusDp.toPx(), size.minDimension / 2f)
                val cr = CornerRadius(cornerPx, cornerPx)
                val bg = bgColorState.value
                if (bg.alpha > 0.005f) {
                    drawRoundRect(color = bg, cornerRadius = cr)
                }
                val border = borderColorState.value
                if (border.alpha > 0.01f) {
                    val strokePx = 1.5.dp.toPx()
                    val inset = strokePx / 2f
                    drawRoundRect(
                        color = border,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(0f)),
                        style = Stroke(width = strokePx)
                    )
                }
            }
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            }
            .handleDPadKeyEvents(
                onUp = onMoveUp,
                onDown = onMoveDown,
                onLeft = onMoveLeft,
                onRight = onMoveRight,
                onEnter = { if (enabled) onClick() }
            )
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .clickableNoIndicator(enabled = enabled) { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (isPrimary) 11.dp else 9.dp,
                vertical = if (isPrimary) 8.dp else 7.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = if (visuallyFocused) darkScheme.onPrimaryContainer else darkScheme.primary,
                    strokeWidth = 2.dp
                )
            } else if (animateIcon) {
                AnimatedContent(
                    targetState = icon,
                    transitionSpec = {
                        fadeIn(tween(90)).togetherWith(fadeOut(tween(75)))
                    },
                    label = "tvBtnIcon"
                ) { targetIcon ->
                    Icon(
                        imageVector = targetIcon,
                        contentDescription = label,
                        tint = contentColor,
                        modifier = Modifier.size(if (isPrimary) 22.dp else 20.dp)
                    )
                }
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(if (isPrimary) 22.dp else 20.dp)
                )
            }
            AnimatedVisibility(
                visible = visuallyFocused,
                enter = fadeIn(tween(80)) + expandHorizontally(tween(100, easing = FastOutSlowInEasing), expandFrom = Alignment.Start),
                exit = fadeOut(tween(65)) + shrinkHorizontally(tween(85, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Start)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
internal fun TvChaptersStrip(
    chapters: List<Chapter>,
    currentPositionSeconds: Long,
    onSelectChapter: (Chapter) -> Unit,
    onMoveUp: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    previewFocusedIndex: Int? = null
) {
    val activeIndex = remember(chapters, currentPositionSeconds) {
        chapters.activeChapterIndexAt(currentPositionSeconds).coerceAtLeast(0)
    }
    val focusRequesters = remember(chapters.size) { List(chapters.size) { FocusRequester() } }
    val listState = rememberLazyListState()

    LaunchedEffect(chapters.size, previewFocusedIndex) {
        if (previewFocusedIndex == null && chapters.isNotEmpty()) {
            val target = activeIndex.coerceIn(0, chapters.lastIndex)
            listState.scrollToItem(target)
            delay(48)
            runCatching { focusRequesters[target].requestFocus() }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowUp,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Chapters",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.82f)
            )
        }

        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(chapters, key = { index, chapter -> "$index-${chapter.time}" }) { index, chapter ->
                val isCurrent = index == activeIndex
                TvChapterCard(
                    chapter = chapter,
                    fallbackTitle = "Chapter ${index + 1}",
                    isCurrent = isCurrent,
                    previewFocused = previewFocusedIndex == index,
                    focusRequester = focusRequesters[index],
                    onMoveUp = onMoveUp,
                    onMoveLeft = if (index > 0) {
                        { runCatching { focusRequesters[index - 1].requestFocus() } }
                    } else null,
                    onMoveRight = if (index < chapters.lastIndex) {
                        { runCatching { focusRequesters[index + 1].requestFocus() } }
                    } else null,
                    onFocused = onFocused,
                    onClick = { onSelectChapter(chapter) }
                )
            }
        }
    }
}

@Composable
private fun TvChapterCard(
    chapter: Chapter,
    fallbackTitle: String,
    isCurrent: Boolean,
    previewFocused: Boolean = false,
    focusRequester: FocusRequester,
    onMoveUp: () -> Unit,
    onMoveLeft: (() -> Unit)?,
    onMoveRight: (() -> Unit)?,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val visuallyFocused = isFocused || previewFocused

    val scaleState = animateFloatAsState(
        targetValue = if (visuallyFocused) 1.025f else 1.0f,
        animationSpec = TvFocusScaleSpec,
        label = "tvChapterScale"
    )
    val bgColorState = animateColorAsState(
        targetValue = when {
            visuallyFocused -> darkScheme.primaryContainer.copy(alpha = 0.26f)
            isCurrent -> darkScheme.surfaceContainerHigh.copy(alpha = 0.85f)
            else -> darkScheme.surfaceContainerLow.copy(alpha = 0.78f)
        },
        animationSpec = TvFocusColorSpec,
        label = "tvChapterBg"
    )
    val borderColorState = animateColorAsState(
        targetValue = when {
            visuallyFocused -> darkScheme.primary
            isCurrent -> darkScheme.primary.copy(alpha = 0.45f)
            else -> darkScheme.outlineVariant.copy(alpha = 0.28f)
        },
        animationSpec = TvFocusColorSpec,
        label = "tvChapterBorder"
    )

    Box(
        modifier = Modifier
            .width(176.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(AppShapes.large)
            .drawBehind {
                val cornerPx = minOf(16.dp.toPx(), size.minDimension / 2f)
                val cr = CornerRadius(cornerPx, cornerPx)
                drawRoundRect(color = bgColorState.value, cornerRadius = cr)
                val strokePx = 1.5.dp.toPx()
                val inset = strokePx / 2f
                drawRoundRect(
                    color = borderColorState.value,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(0f)),
                    style = Stroke(width = strokePx)
                )
            }
            .focusRequester(focusRequester)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .handleDPadKeyEvents(
                onUp = onMoveUp,
                onLeft = onMoveLeft,
                onRight = onMoveRight,
                onEnter = onClick
            )
            .focusable(interactionSource = interactionSource)
            .clickableNoIndicator(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = chapter.time.toLong().secondsDurationString(),
                    style = TextStyle(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (visuallyFocused || isCurrent) darkScheme.primary else darkScheme.onSurfaceVariant,
                        fontFeatureSettings = "tnum"
                    )
                )
                if (chapter.title.isIntroOrOutroChapter()) {
                    SpecialChapterBadge(compact = true)
                }
            }
            Text(
                text = chapter.title.ifBlank { fallbackTitle },
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (visuallyFocused || isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = if (visuallyFocused) Color.White else darkScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun TvPlayerCompactButton(
    icon: ImageVector,
    contentDescription: String,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    onMoveDown: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    TvPlayerActionSurface(
        modifier = Modifier.sizeIn(minWidth = 34.dp, minHeight = 34.dp),
        enabled = enabled,
        highlighted = highlighted,
        focusRequester = focusRequester,
        onDown = onMoveDown,
        onFocused = onFocused,
        fillWidth = false,
        onClick = onClick
    ) { isFocused ->
        Icon(
            icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(16.dp),
            tint = when {
                !enabled -> darkScheme.onSurface.copy(alpha = 0.35f)
                isFocused -> darkScheme.onPrimaryContainer
                highlighted -> darkScheme.primary
                else -> darkScheme.onSurface
            }
        )
    }
}

@Composable
internal fun TvPlayerActionSurface(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    focusRequester: FocusRequester? = null,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    fillWidth: Boolean = true,
    onClick: () -> Unit,
    content: @Composable (Boolean) -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val baseModifier = if (focusRequester != null) modifier.focusRequester(focusRequester) else modifier

    val scaleState = animateFloatAsState(
        targetValue = if (isFocused && enabled) 1.02f else 1.0f,
        animationSpec = TvFocusScaleSpec,
        label = "tvSurfaceScale"
    )
    val bgColorState = animateColorAsState(
        targetValue = when {
            !enabled -> darkScheme.surface.copy(alpha = 0.44f)
            isFocused -> darkScheme.primaryContainer
            highlighted -> darkScheme.surfaceContainerHigh.copy(alpha = 0.78f)
            else -> darkScheme.surface.copy(alpha = 0.55f)
        },
        animationSpec = TvFocusColorSpec,
        label = "tvSurfaceBg"
    )
    val borderColorState = animateColorAsState(
        targetValue = when {
            !enabled -> darkScheme.outline.copy(alpha = 0.18f)
            isFocused -> darkScheme.primary
            highlighted -> darkScheme.outlineVariant.copy(alpha = 0.42f)
            else -> darkScheme.outline.copy(alpha = 0.20f)
        },
        animationSpec = TvFocusColorSpec,
        label = "tvSurfaceBorder"
    )

    Box(
        modifier = baseModifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(AppShapes.large)
            .drawBehind {
                val cornerPx = minOf(16.dp.toPx(), size.minDimension / 2f)
                val cr = CornerRadius(cornerPx, cornerPx)
                drawRoundRect(color = bgColorState.value, cornerRadius = cr)
                val strokePx = 1.5.dp.toPx()
                val inset = strokePx / 2f
                drawRoundRect(
                    color = borderColorState.value,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(0f)),
                    style = Stroke(width = strokePx)
                )
            }
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            }
            .handleDPadKeyEvents(
                onUp = onUp,
                onDown = onDown,
                onLeft = onLeft,
                onRight = onRight,
                onEnter = { if (enabled) onClick() }
            )
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .clickableNoIndicator(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = if (fillWidth) Modifier.fillMaxWidth().padding(horizontal = 1.dp) else Modifier.wrapContentSize(),
            contentAlignment = Alignment.Center
        ) {
            content(isFocused)
        }
    }
}
