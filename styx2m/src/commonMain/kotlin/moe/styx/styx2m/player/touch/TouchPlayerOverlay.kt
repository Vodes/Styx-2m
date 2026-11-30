package moe.styx.styx2m.player.touch

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.StateFlow
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.styx2m.components.player.PlayerPerformanceOverlay
import moe.styx.styx2m.components.player.SegmentedSeekBar
import moe.styx.styx2m.components.player.bottomPlayerScrimBrush
import moe.styx.styx2m.components.player.topPlayerScrimBrush
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.secondsDurationString
import moe.styx.styx2m.player.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.TimeSource

data class SeekFeedbackState(
    val deltaSeconds: Long,
    val isForward: Boolean
)

data class SwipeIndicatorState(
    val type: SwipeGestureType,
    val level: Float
)

data class HorizontalSeekState(
    val targetSeconds: Long,
    val deltaSeconds: Long,
    val chapterTitle: String? = null
)

data class TouchPlayerUiState(
    val title: String,
    val subtitle: String? = null,
    val playbackStatus: PlaybackStatus = PlaybackStatus.Playing,
    val progressSeconds: Long = 0L,
    val durationSeconds: Long = 0L,
    val cacheEndSeconds: Long = 0L,
    val chapters: List<Chapter> = emptyList(),
    val hasTracks: Boolean = false,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val controlsVisible: Boolean = true,
    val isLocked: Boolean = false,
    val showUnlockButton: Boolean = false,
    val isRotationLocked: Boolean = false,
    val showPerformanceOverlay: Boolean = false,
    val diagnostics: PlayerDiagnostics? = null,
    val hasActiveSettingsOverrides: Boolean = false,
    val showRemainingTime: Boolean = true,
    val currentClock: String = "",
    val finishClock: String = "",
    val scrubPositionSeconds: Long? = null,
    val isSpeedBoostActive: Boolean = false,
    val seekFeedback: SeekFeedbackState? = null,
    val swipeIndicator: SwipeIndicatorState? = null,
    val horizontalSeek: HorizontalSeekState? = null,
    val allowOverlayChrome: Boolean = true
)

@Composable
fun TouchPlayerOverlay(
    state: TouchPlayerUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTracks: () -> Unit,
    onToggleRotationLock: () -> Unit,
    onToggleScreenLock: () -> Unit,
    onPlayPause: () -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onScrubStart: () -> Unit,
    onScrubChange: (Long) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onToggleRemainingTime: () -> Unit,
    onOpenChapters: () -> Unit,
    modifier: Modifier = Modifier,
    onUserInteraction: () -> Unit = {},
    diagnosticsFlow: StateFlow<PlayerDiagnostics?>? = null
) {
    if (!state.allowOverlayChrome) return

    val latestOnUserInteraction by rememberUpdatedState(onUserInteraction)
    val interactionRefreshModifier = remember {
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                var wasPressed = false
                var lastRefreshMark = TimeSource.Monotonic.markNow()
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val isPressed = event.changes.any { it.pressed }
                    if (isPressed != wasPressed) {
                        wasPressed = isPressed
                        lastRefreshMark = TimeSource.Monotonic.markNow()
                        latestOnUserInteraction()
                    } else if (isPressed && lastRefreshMark.elapsedNow().inWholeMilliseconds >= 1000L) {
                        lastRefreshMark = TimeSource.Monotonic.markNow()
                        latestOnUserInteraction()
                    }
                }
            }
        }
    }

    val overlayInsets = playerOverlayWindowInsets()

    Box(modifier = modifier.fillMaxSize()) {
        // Full-bleed gradient scrims extend seamlessly behind cutouts and home indicators.
        AnimatedVisibility(
            visible = state.controlsVisible && !state.isLocked,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val isCompactWidth = maxWidth < 460.dp

                Box(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(topPlayerScrimBrush)
                        .windowInsetsPadding(overlayInsets.only(WindowInsetsSides.Top))
                        .height(if (isCompactWidth) 112.dp else 104.dp)
                )

                Box(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(bottomPlayerScrimBrush)
                        .windowInsetsPadding(overlayInsets.only(WindowInsetsSides.Bottom))
                        .height(140.dp)
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(overlayInsets)
        ) {
            val isCompactWidth = maxWidth < 460.dp
            val isWideWidth = maxWidth >= 560.dp

            // Main HUD + Performance Overlay (hides together on timeout)
            AnimatedVisibility(
                visible = state.controlsVisible && !state.isLocked,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(Modifier.fillMaxSize()) {
                    // Top Header Bar
                    TouchTopBar(
                        state = state,
                        isCompactWidth = isCompactWidth,
                        showClock = isWideWidth && state.currentClock.isNotBlank(),
                        onBack = onBack,
                        onOpenSettings = onOpenSettings,
                        onOpenTracks = onOpenTracks,
                        onToggleRotationLock = onToggleRotationLock,
                        onToggleScreenLock = onToggleScreenLock,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .then(interactionRefreshModifier)
                            .padding(
                                horizontal = if (isCompactWidth) 10.dp else 18.dp,
                                vertical = if (isCompactWidth) 10.dp else 12.dp
                            )
                    )

                    // Center Transport Controls (3 clean M3/Styx buttons: Prev | Play/Pause | Next)
                    TouchCenterControls(
                        playbackStatus = state.playbackStatus,
                        hasPrevious = state.hasPrevious,
                        hasNext = state.hasNext,
                        onPlayPause = onPlayPause,
                        onPrevious = onPreviousEpisode,
                        onNext = onNextEpisode,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .then(interactionRefreshModifier)
                    )

                    // Performance Overlay (shown with HUD, rendered above center controls for readability)
                    if (state.showPerformanceOverlay) {
                        TouchPerformanceOverlaySlot(
                            diagnosticsFlow = diagnosticsFlow,
                            staticDiagnostics = state.diagnostics,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(
                                    start = if (isCompactWidth) 12.dp else 20.dp,
                                    end = if (isCompactWidth) 12.dp else 20.dp,
                                    top = if (isCompactWidth) 72.dp else 66.dp
                                )
                        )
                    }

                    // Bottom Timeline & Metadata
                    TouchBottomTimeline(
                        state = state,
                        horizontalPadding = if (isCompactWidth) 16.dp else 24.dp,
                        onScrubStart = onScrubStart,
                        onScrubChange = onScrubChange,
                        onScrubFinish = onScrubFinish,
                        onToggleRemainingTime = onToggleRemainingTime,
                        onOpenChapters = onOpenChapters,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .then(interactionRefreshModifier)
                    )
                }
            }

            // Screen-locked floating unlock pill
            AnimatedVisibility(
                visible = state.isLocked && state.showUnlockButton,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp)
            ) {
                Surface(
                    onClick = onToggleScreenLock,
                    shape = CircleShape,
                    color = Color(0xFF0E1318).copy(alpha = 0.86f),
                    contentColor = darkScheme.primary,
                    tonalElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Unlock screen",
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Unlock",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }

            // 2x Hold-Speed pill (visible even when HUD is hidden)
            AnimatedVisibility(
                visible = state.isSpeedBoostActive,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 20.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF0E1318).copy(alpha = 0.84f),
                    contentColor = darkScheme.primary
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FastForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = darkScheme.primary
                        )
                        Text(
                            text = "2×",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }

            // Double-tap seek feedback pill
            AnimatedVisibility(
                visible = state.seekFeedback != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(
                        if (state.seekFeedback?.isForward == true) Alignment.CenterEnd else Alignment.CenterStart
                    )
                    .padding(horizontal = if (isCompactWidth) 24.dp else 64.dp)
            ) {
                state.seekFeedback?.let { feedback ->
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.68f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (feedback.isForward) Icons.Default.FastForward else Icons.Default.FastRewind,
                                contentDescription = null,
                                tint = darkScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            val absSec = abs(feedback.deltaSeconds)
                            Text(
                                text = if (feedback.isForward) "+${absSec}s" else "-${absSec}s",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Brightness / Volume vertical swipe indicator pill
            AnimatedVisibility(
                visible = state.swipeIndicator != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(
                        if (state.swipeIndicator?.type == SwipeGestureType.BRIGHTNESS) {
                            Alignment.CenterStart
                        } else {
                            Alignment.CenterEnd
                        }
                    )
                    .padding(horizontal = 24.dp)
            ) {
                state.swipeIndicator?.let { indicator ->
                    SwipeLevelIndicator(indicator = indicator)
                }
            }

            // Horizontal swipe-seek preview pill (visible even when HUD is hidden)
            AnimatedVisibility(
                visible = state.horizontalSeek != null,
                enter = fadeIn(tween(110)),
                exit = fadeOut(tween(120)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 16.dp)
            ) {
                state.horizontalSeek?.let { seek ->
                    HorizontalSeekIndicator(
                        seek = seek,
                        durationSeconds = state.durationSeconds
                    )
                }
            }
        }
    }
}

@Composable
private fun TouchTopBar(
    state: TouchPlayerUiState,
    isCompactWidth: Boolean,
    showClock: Boolean,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTracks: () -> Unit,
    onToggleRotationLock: () -> Unit,
    onToggleScreenLock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val buttonSize = if (isCompactWidth) 34.dp else 38.dp
    val iconSize = if (isCompactWidth) 19.dp else 21.dp
    val pillColor = darkScheme.surfaceContainerLow.copy(alpha = 0.68f)
    val pillBorder = BorderStroke(1.dp, darkScheme.outlineVariant.copy(alpha = 0.28f))

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 8.dp else 12.dp)
    ) {
        Surface(
            onClick = onBack,
            modifier = Modifier.size(if (isCompactWidth) 38.dp else 40.dp),
            shape = CircleShape,
            color = pillColor,
            border = pillBorder
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = darkScheme.onSurface,
                    modifier = Modifier.size(iconSize)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!state.subtitle.isNullOrBlank()) {
                Text(
                    text = state.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (showClock) {
            Text(
                text = state.currentClock,
                style = TextStyle(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.78f),
                    fontFeatureSettings = "tnum"
                )
            )
        }

        Surface(
            shape = CircleShape,
            color = pillColor,
            border = pillBorder
        ) {
            Row(
                modifier = Modifier.padding(horizontal = if (isCompactWidth) 3.dp else 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 0.dp else 2.dp)
            ) {
                TopBarActionIcon(
                    icon = Icons.Default.Tune,
                    contentDescription = "Playback settings",
                    highlighted = state.showPerformanceOverlay || state.hasActiveSettingsOverrides,
                    buttonSize = buttonSize,
                    iconSize = iconSize,
                    onClick = onOpenSettings
                )

                if (state.hasTracks) {
                    TopBarActionIcon(
                        icon = Icons.Default.Subtitles,
                        contentDescription = "Audio and subtitles",
                        highlighted = false,
                        buttonSize = buttonSize,
                        iconSize = iconSize,
                        onClick = onOpenTracks
                    )
                }

                TopBarActionIcon(
                    icon = Icons.Default.ScreenLockRotation,
                    contentDescription = "Lock rotation",
                    highlighted = state.isRotationLocked,
                    buttonSize = buttonSize,
                    iconSize = iconSize,
                    onClick = onToggleRotationLock
                )

                TopBarActionIcon(
                    icon = Icons.Default.LockOpen,
                    contentDescription = "Lock screen",
                    highlighted = false,
                    buttonSize = buttonSize,
                    iconSize = iconSize,
                    onClick = onToggleScreenLock
                )
            }
        }
    }
}

@Composable
private fun TouchPerformanceOverlaySlot(
    diagnosticsFlow: StateFlow<PlayerDiagnostics?>?,
    staticDiagnostics: PlayerDiagnostics?,
    modifier: Modifier = Modifier
) {
    val liveDiagnostics = diagnosticsFlow?.collectAsState()?.value ?: staticDiagnostics
    PlayerPerformanceOverlay(
        diagnostics = liveDiagnostics,
        modifier = modifier
    )
}

@Composable
private fun TopBarActionIcon(
    icon: ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    buttonSize: Dp,
    iconSize: Dp,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (isPressed) 0.86f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "topBarIconScale"
    )
    val tint by animateColorAsState(
        targetValue = if (highlighted) darkScheme.primary else darkScheme.onSurface.copy(alpha = 0.92f),
        animationSpec = tween(160),
        label = "topBarIconTint"
    )

    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = Modifier
            .size(buttonSize)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun TouchCenterControls(
    playbackStatus: PlaybackStatus,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val showEpisodeNav = hasPrevious || hasNext
    val isLoading = playbackStatus.isLoading
    val isPaused = playbackStatus.isPausedOrEnded
    val controlsEnabled = playbackStatus !is PlaybackStatus.Idle
    val secondaryColor = darkScheme.surfaceContainerLow.copy(alpha = 0.72f)
    val secondaryBorder = BorderStroke(1.dp, darkScheme.outlineVariant.copy(alpha = 0.28f))

    // Subtle Material 3 Expressive corner morph: rounded squircle when playing, circle when paused
    val playPauseCorner by animateDpAsState(
        targetValue = if (isPaused) 33.dp else 20.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "playPauseMorph"
    )
    val primaryShape = RoundedCornerShape(playPauseCorner)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        if (showEpisodeNav) {
            CenterTransportButton(
                icon = Icons.Default.SkipPrevious,
                contentDescription = "Previous episode",
                enabled = hasPrevious,
                containerSize = 48.dp,
                iconSize = 26.dp,
                shape = CircleShape,
                containerColor = secondaryColor,
                iconTint = darkScheme.onSurface,
                border = secondaryBorder,
                onClick = onPrevious
            )
        }

        Box(
            modifier = Modifier.size(66.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isLoading) {
                Surface(
                    modifier = Modifier.size(64.dp),
                    shape = primaryShape,
                    color = darkScheme.surfaceContainerHigh.copy(alpha = 0.80f),
                    border = BorderStroke(1.dp, darkScheme.primary.copy(alpha = 0.35f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = darkScheme.primary,
                            strokeWidth = 3.dp
                        )
                    }
                }
            } else {
                CenterTransportButton(
                    icon = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    contentDescription = if (isPaused) "Play" else "Pause",
                    enabled = controlsEnabled,
                    containerSize = 66.dp,
                    iconSize = 38.dp,
                    shape = primaryShape,
                    containerColor = darkScheme.primaryContainer.copy(alpha = 0.90f),
                    iconTint = darkScheme.onPrimaryContainer,
                    border = BorderStroke(1.dp, darkScheme.primary.copy(alpha = 0.40f)),
                    animateIcon = true,
                    onClick = onPlayPause
                )
            }
        }

        if (showEpisodeNav) {
            CenterTransportButton(
                icon = Icons.Default.SkipNext,
                contentDescription = "Next episode",
                enabled = hasNext,
                containerSize = 48.dp,
                iconSize = 26.dp,
                shape = CircleShape,
                containerColor = secondaryColor,
                iconTint = darkScheme.onSurface,
                border = secondaryBorder,
                onClick = onNext
            )
        }
    }
}

@Composable
private fun CenterTransportButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    containerSize: Dp,
    iconSize: Dp,
    shape: Shape,
    containerColor: Color,
    iconTint: Color,
    border: BorderStroke?,
    animateIcon: Boolean = false,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.90f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "transportScale"
    )

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = Modifier
            .size(containerSize)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            },
        shape = shape,
        color = if (enabled) containerColor else darkScheme.surfaceContainerLow.copy(alpha = 0.34f),
        border = if (enabled) border else null
    ) {
        Box(contentAlignment = Alignment.Center) {
            val resolvedTint = if (enabled) iconTint else darkScheme.onSurface.copy(alpha = 0.32f)
            if (animateIcon) {
                AnimatedContent(
                    targetState = icon,
                    transitionSpec = {
                        (fadeIn(tween(130)) + scaleIn(initialScale = 0.82f, animationSpec = tween(130)))
                            .togetherWith(fadeOut(tween(100)) + scaleOut(targetScale = 0.82f, animationSpec = tween(100)))
                    },
                    label = "transportIcon"
                ) { targetIcon ->
                    Icon(
                        imageVector = targetIcon,
                        contentDescription = contentDescription,
                        modifier = Modifier.size(iconSize),
                        tint = resolvedTint
                    )
                }
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(iconSize),
                    tint = resolvedTint
                )
            }
        }
    }
}

@Composable
private fun TouchBottomTimeline(
    state: TouchPlayerUiState,
    horizontalPadding: Dp,
    onScrubStart: () -> Unit,
    onScrubChange: (Long) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onToggleRemainingTime: () -> Unit,
    onOpenChapters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val displayedPosition = state.scrubPositionSeconds ?: state.progressSeconds
    val remainingSeconds = (state.durationSeconds - displayedPosition).coerceAtLeast(0L)
    val activeChapter = state.chapters.activeChapterAt(displayedPosition)

    Column(
        modifier = modifier.padding(
            start = horizontalPadding,
            end = horizontalPadding,
            bottom = 14.dp
        ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Scrub preview pill (shows target timestamp + chapter title while scrubbing)
        AnimatedVisibility(
            visible = state.scrubPositionSeconds != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Surface(
                modifier = Modifier.padding(bottom = 6.dp),
                shape = AppShapes.medium,
                color = Color(0xFF0E1318).copy(alpha = 0.88f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = displayedPosition.secondsDurationString(),
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = darkScheme.primary,
                            fontFeatureSettings = "tnum"
                        )
                    )
                    val chapterTitle = activeChapter?.title?.takeIf { it.isNotBlank() }
                    if (chapterTitle != null) {
                        Text(
                            text = chapterTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        SegmentedSeekBar(
            progressSeconds = state.progressSeconds,
            durationSeconds = state.durationSeconds,
            cacheEndSeconds = state.cacheEndSeconds,
            chapters = state.chapters,
            previewSeconds = state.scrubPositionSeconds,
            onScrubStart = onScrubStart,
            onScrubChange = onScrubChange,
            onScrubFinish = onScrubFinish
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = displayedPosition.secondsDurationString(),
                style = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.90f),
                    fontFeatureSettings = "tnum"
                )
            )

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (state.chapters.isNotEmpty()) {
                    Surface(
                        onClick = onOpenChapters,
                        shape = CircleShape,
                        color = darkScheme.surfaceContainerLow.copy(alpha = 0.62f),
                        border = BorderStroke(1.dp, darkScheme.outlineVariant.copy(alpha = 0.26f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val label = activeChapter?.title?.takeIf { it.isNotBlank() } ?: "Chapters"
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = darkScheme.onSurface.copy(alpha = 0.90f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = "Open chapters",
                                tint = darkScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            val rightText = if (state.showRemainingTime && state.durationSeconds > 0L) {
                if (state.finishClock.isNotBlank()) {
                    "-${remainingSeconds.secondsDurationString()} · ${state.finishClock}"
                } else {
                    "-${remainingSeconds.secondsDurationString()}"
                }
            } else {
                state.durationSeconds.secondsDurationString()
            }

            Text(
                text = rightText,
                modifier = Modifier
                    .clip(AppShapes.small)
                    .clickable(onClick = onToggleRemainingTime)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                style = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.90f),
                    fontFeatureSettings = "tnum"
                )
            )
        }
    }
}

@Composable
private fun SwipeLevelIndicator(indicator: SwipeIndicatorState) {
    val clamped = indicator.level.coerceIn(0f, 1f)
    val percent = (clamped * 100f).roundToInt()
    val icon = when (indicator.type) {
        SwipeGestureType.BRIGHTNESS -> when {
            percent <= 33 -> Icons.Default.BrightnessLow
            percent <= 66 -> Icons.Default.BrightnessMedium
            else -> Icons.Default.BrightnessHigh
        }

        SwipeGestureType.VOLUME -> if (percent == 0) {
            Icons.AutoMirrored.Filled.VolumeOff
        } else {
            Icons.AutoMirrored.Filled.VolumeUp
        }
    }

    Surface(
        shape = AppShapes.extraLarge,
        color = Color(0xFF0E1318).copy(alpha = 0.84f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = darkScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(104.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(clamped)
                        .clip(CircleShape)
                        .background(darkScheme.primary)
                )
            }
            Text(
                text = "$percent%",
                style = TextStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.92f),
                    fontFeatureSettings = "tnum"
                )
            )
        }
    }
}

@Composable
private fun HorizontalSeekIndicator(
    seek: HorizontalSeekState,
    durationSeconds: Long
) {
    val progressFraction = if (durationSeconds > 0L) {
        (seek.targetSeconds.toFloat() / durationSeconds.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val deltaLabel = when {
        seek.deltaSeconds > 0L -> "+${seek.deltaSeconds.secondsDurationString()}"
        seek.deltaSeconds < 0L -> "-${(-seek.deltaSeconds).secondsDurationString()}"
        else -> "±00:00"
    }

    Surface(
        shape = AppShapes.large,
        color = Color(0xFF0E1318).copy(alpha = 0.88f),
        border = BorderStroke(1.dp, darkScheme.primary.copy(alpha = 0.42f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = seek.targetSeconds.secondsDurationString(),
                    style = TextStyle(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        fontFeatureSettings = "tnum"
                    )
                )
                Text(
                    text = deltaLabel,
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = darkScheme.primary,
                        fontFeatureSettings = "tnum"
                    )
                )
            }
            if (!seek.chapterTitle.isNullOrBlank()) {
                Text(
                    text = seek.chapterTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (durationSeconds > 0L) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .width(140.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction)
                            .clip(CircleShape)
                            .background(darkScheme.primary)
                    )
                }
            }
        }
    }
}
