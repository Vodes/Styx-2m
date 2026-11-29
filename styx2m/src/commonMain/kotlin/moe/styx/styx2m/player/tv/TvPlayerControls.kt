package moe.styx.styx2m.player.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.common.compose.extensions.clickableNoIndicator
import moe.styx.common.extension.containsAny
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.handleDPadKeyEvents
import moe.styx.styx2m.misc.secondsDurationString

@Composable
internal fun TvHudActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    isPrimary: Boolean = false,
    highlighted: Boolean = false,
    loading: Boolean = false,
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

    val cornerRadius by animateDpAsState(
        targetValue = if (isPrimary && !visuallyFocused) 14.dp else 24.dp,
        animationSpec = tween(160),
        label = "tvBtnCorner"
    )
    val horizontalPadding by animateDpAsState(
        targetValue = if (visuallyFocused) 12.dp else if (isPrimary) 10.dp else 8.dp,
        animationSpec = tween(160),
        label = "tvBtnPadH"
    )
    val scale by animateFloatAsState(
        targetValue = if (visuallyFocused) 1.04f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "tvBtnScale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            !enabled -> Color.Transparent
            visuallyFocused -> darkScheme.primaryContainer
            isPrimary -> darkScheme.surfaceContainerHigh.copy(alpha = 0.85f)
            else -> Color.Transparent
        },
        animationSpec = tween(150),
        label = "tvBtnBg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> Color.White.copy(alpha = 0.28f)
            visuallyFocused -> darkScheme.onPrimaryContainer
            highlighted -> darkScheme.primary
            else -> Color.White.copy(alpha = 0.90f)
        },
        animationSpec = tween(150),
        label = "tvBtnContent"
    )
    val borderColor by animateColorAsState(
        targetValue = if (visuallyFocused) darkScheme.primary else Color.Transparent,
        animationSpec = tween(150),
        label = "tvBtnBorder"
    )

    Surface(
        modifier = baseModifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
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
            .clickableNoIndicator(enabled = enabled) { onClick() },
        shape = RoundedCornerShape(cornerRadius),
        color = bgColor,
        border = if (borderColor.alpha > 0.01f) BorderStroke(1.5.dp, borderColor) else null
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = horizontalPadding,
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
            } else {
                AnimatedContent(
                    targetState = icon,
                    transitionSpec = {
                        (fadeIn(tween(130)) + scaleIn(initialScale = 0.84f, animationSpec = tween(130)))
                            .togetherWith(fadeOut(tween(100)) + scaleOut(targetScale = 0.84f, animationSpec = tween(100)))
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
            }
            AnimatedVisibility(
                visible = visuallyFocused,
                enter = fadeIn(tween(120)) + expandHorizontally(tween(160), expandFrom = Alignment.Start),
                exit = fadeOut(tween(90)) + shrinkHorizontally(tween(130), shrinkTowards = Alignment.Start)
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
    modifier: Modifier = Modifier
) {
    val activeIndex = remember(chapters, currentPositionSeconds) {
        chapters.indexOfLast { it.time <= currentPositionSeconds + 0.5f }.coerceAtLeast(0)
    }
    val focusRequesters = remember(chapters.size) { List(chapters.size) { FocusRequester() } }
    val listState = rememberLazyListState()

    LaunchedEffect(chapters.size) {
        if (chapters.isNotEmpty()) {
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
            itemsIndexed(chapters) { index, chapter ->
                val isCurrent = index == activeIndex
                TvChapterCard(
                    chapter = chapter,
                    fallbackTitle = "Chapter ${index + 1}",
                    isCurrent = isCurrent,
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
    focusRequester: FocusRequester,
    onMoveUp: () -> Unit,
    onMoveLeft: (() -> Unit)?,
    onMoveRight: (() -> Unit)?,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val isSpecial = chapter.title.containsAny("op", "opening", "intro", "ed", "ending", "credits", "outro")

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.03f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "tvChapterScale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            isFocused -> darkScheme.primaryContainer.copy(alpha = 0.26f)
            isCurrent -> darkScheme.surfaceContainerHigh.copy(alpha = 0.85f)
            else -> darkScheme.surfaceContainerLow.copy(alpha = 0.78f)
        },
        animationSpec = tween(150),
        label = "tvChapterBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isFocused -> darkScheme.primary
            isCurrent -> darkScheme.primary.copy(alpha = 0.45f)
            else -> darkScheme.outlineVariant.copy(alpha = 0.28f)
        },
        animationSpec = tween(150),
        label = "tvChapterBorder"
    )

    Surface(
        modifier = Modifier
            .width(176.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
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
            .clickableNoIndicator(onClick = onClick),
        shape = AppShapes.large,
        color = bgColor,
        border = BorderStroke(if (isFocused) 1.5.dp else 1.dp, borderColor)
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
                        color = if (isFocused || isCurrent) darkScheme.primary else darkScheme.onSurfaceVariant,
                        fontFeatureSettings = "tnum"
                    )
                )
                if (isSpecial) {
                    Surface(
                        color = darkScheme.secondary.copy(alpha = 0.22f),
                        shape = AppShapes.small
                    ) {
                        Text(
                            text = "OP/ED",
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            style = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = darkScheme.secondary)
                        )
                    }
                }
            }
            Text(
                text = chapter.title.ifBlank { fallbackTitle },
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (isFocused || isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isFocused) Color.White else darkScheme.onSurface,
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
                highlighted || isFocused -> MaterialTheme.colorScheme.primary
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

    val scale by animateFloatAsState(
        targetValue = if (isFocused && enabled) 1.015f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "tvSurfaceScale"
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            !enabled -> darkScheme.surface.copy(alpha = 0.44f)
            isFocused -> darkScheme.primaryContainer.copy(alpha = 0.22f)
            highlighted -> darkScheme.primary.copy(alpha = 0.10f)
            else -> darkScheme.surface.copy(alpha = 0.72f)
        },
        animationSpec = tween(140),
        label = "tvSurfaceBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> darkScheme.outline.copy(alpha = 0.2f)
            isFocused -> darkScheme.primary
            highlighted -> darkScheme.primary.copy(alpha = 0.55f)
            else -> darkScheme.outline.copy(alpha = 0.24f)
        },
        animationSpec = tween(140),
        label = "tvSurfaceBorder"
    )

    Surface(
        modifier = baseModifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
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
            .clickableNoIndicator(enabled = enabled) { onClick() }
            .border(1.25.dp, borderColor, AppShapes.large),
        shape = AppShapes.large,
        color = bgColor,
        tonalElevation = if (isFocused) 3.dp else 1.dp
    ) {
        Box(
            modifier = if (fillWidth) Modifier.fillMaxWidth().padding(horizontal = 1.dp) else Modifier.wrapContentSize(),
            contentAlignment = Alignment.Center
        ) {
            content(isFocused)
        }
    }
}
