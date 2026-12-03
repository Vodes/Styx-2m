package moe.styx.styx2m.views.tv.comp

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.islandtime.DateTime
import io.islandtime.clock.now
import io.kamel.image.KamelImage
import kotlinx.coroutines.delay
import moe.styx.common.compose.extensions.getPainter
import moe.styx.common.compose.extensions.tvClickable
import moe.styx.common.data.Image
import moe.styx.common.extension.padString

internal val TvFocusColorTween = tween<Color>(durationMillis = 100, easing = FastOutSlowInEasing)
internal val TvFocusScaleTween = tween<Float>(durationMillis = 100, easing = FastOutSlowInEasing)

@Composable
internal fun TvM3ProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    activeColor: Color = MaterialTheme.colorScheme.primary
) {
    val clamped = progress.coerceIn(0.02f, 0.98f)
    Row(
        modifier = modifier.height(height),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(clamped)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(activeColor)
        )
        Box(
            modifier = Modifier
                .weight(1f - clamped)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(trackColor)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(height)
                    .clip(CircleShape)
                    .background(activeColor.copy(alpha = 0.65f))
            )
        }
    }
}

private fun formatCurrentClock(): Pair<String, Long> {
    val now = DateTime.now()
    val text = "${now.hour.padString(2)}:${now.minute.padString(2)}"
    val delayMs = ((60 - now.second).coerceIn(1, 60) * 1000L)
    return text to delayMs
}

@Composable
internal fun TvClockText(modifier: Modifier = Modifier) {
    var clockText by remember { mutableStateOf(formatCurrentClock().first) }
    LaunchedEffect(Unit) {
        while (true) {
            val (text, delayMs) = formatCurrentClock()
            clockText = text
            delay(delayMs)
        }
    }
    Text(
        text = clockText,
        style = TextStyle(
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFeatureSettings = "tnum"
        ),
        modifier = modifier
    )
}

@Composable
internal fun TvM3Chip(
    text: String,
    icon: ImageVector? = null,
    selected: Boolean = false,
    useSecondary: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    val bgState = animateColorAsState(
        targetValue = when {
            isFocused -> colors.primaryContainer
            selected && useSecondary -> colors.secondaryContainer
            selected -> colors.tertiaryContainer
            else -> colors.surfaceContainerHigh
        },
        animationSpec = TvFocusColorTween,
        label = "tvChipBg"
    )
    val fg = when {
        isFocused -> colors.onPrimaryContainer
        selected && useSecondary -> colors.onSecondaryContainer
        selected -> colors.onTertiaryContainer
        else -> colors.onSurface
    }
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused) 1.03f else 1f,
        animationSpec = TvFocusScaleTween,
        label = "tvChipScale"
    )

    Box(
        modifier = modifier
            .tvClickable(
                focusRequester = focusRequester,
                onFocusedChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused?.invoke()
                },
                onClick = onClick
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .drawBehind { drawRect(bgState.value) }
            .then(if (isFocused) Modifier.border(1.5.dp, colors.primary, CircleShape) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val leadIcon = when {
                selected && icon == null -> Icons.Default.Check
                else -> icon
            }
            if (leadIcon != null) {
                Icon(
                    imageVector = leadIcon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = fg
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isFocused || selected) FontWeight.SemiBold else FontWeight.Medium,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun TvM3ActionButton(
    icon: ImageVector,
    label: String? = null,
    contentDescription: String? = label,
    primary: Boolean = false,
    secondaryTonal: Boolean = false,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    val bgState = animateColorAsState(
        targetValue = when {
            !enabled -> colors.surfaceContainerHigh.copy(alpha = 0.4f)
            isFocused -> colors.primaryContainer
            primary -> colors.primary
            secondaryTonal -> colors.secondaryContainer
            else -> colors.surfaceContainerHigh
        },
        animationSpec = TvFocusColorTween,
        label = "tvActionBg"
    )
    val fg = when {
        !enabled -> colors.onSurface.copy(alpha = 0.35f)
        isFocused -> colors.onPrimaryContainer
        primary -> colors.onPrimary
        secondaryTonal -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused && enabled) 1.04f else 1f,
        animationSpec = TvFocusScaleTween,
        label = "tvActionScale"
    )

    Box(
        modifier = modifier
            .tvClickable(
                enabled = enabled,
                focusRequester = focusRequester,
                onFocusedChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused?.invoke()
                },
                onClick = onClick
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .drawBehind { drawRect(bgState.value) }
            .then(if (isFocused && enabled) Modifier.border(2.dp, colors.primary, CircleShape) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (label != null) 16.dp else 11.dp,
                vertical = 9.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(icon, contentDescription = contentDescription, tint = fg, modifier = Modifier.size(18.dp))
            if (label != null) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TvPosterFallbackTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(10.dp)
    )
}

@Composable
internal fun TvPosterArtwork(
    title: String,
    image: Image?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp)
) {
    val painter = image?.getPainter()
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        if (painter != null) {
            KamelImage(
                { painter },
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onLoading = {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh))
                },
                onFailure = { TvPosterFallbackTitle(title) }
            )
        } else {
            TvPosterFallbackTitle(title)
        }
    }
}

private val PosterCardShape = RoundedCornerShape(14.dp)

@Composable
internal fun TvPosterCard(
    title: String,
    image: Image?,
    unseenCount: Int = 0,
    progress: Float = 0f,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onOpen: () -> Unit,
    onQuickPlay: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused) 1.035f else 1f,
        animationSpec = TvFocusScaleTween,
        label = "tvPosterScale"
    )

    Column(
        modifier = modifier
            .tvClickable(
                focusRequester = focusRequester,
                onFocusedChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused?.invoke()
                },
                onLongClick = onQuickPlay,
                onPlayPause = onQuickPlay,
                onClick = onOpen
            ),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                }
        ) {
            TvPosterArtwork(
                title = title,
                image = image,
                shape = PosterCardShape,
                modifier = Modifier.fillMaxSize()
            )
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .border(2.5.dp, colors.primary, PosterCardShape)
                )
            }
            if (unseenCount > 0) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    shape = CircleShape,
                    color = colors.secondary
                ) {
                    Text(
                        text = unseenCount.toString(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSecondary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (progress > 0f) {
                TvM3ProgressBar(
                    progress = progress,
                    height = 3.5.dp,
                    trackColor = Color.Black.copy(alpha = 0.58f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(7.dp)
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (isFocused) colors.primary else colors.onSurface.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun TvOverlayDialog(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    widthFraction: Float = 0.56f,
    onDismiss: () -> Unit,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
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
                modifier = Modifier
                    .fillMaxWidth(widthFraction)
                    .heightIn(max = 460.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)),
                tonalElevation = 0.dp,
                shadowElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (icon != null) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (!subtitle.isNullOrBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            headerActions?.invoke(this)
                            TvM3ActionButton(
                                icon = Icons.Default.Close,
                                contentDescription = "Close",
                                onClick = onDismiss
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    content()
                }
            }
        }
    }
}
