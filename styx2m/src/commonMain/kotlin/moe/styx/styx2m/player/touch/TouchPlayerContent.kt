package moe.styx.styx2m.player.touch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import com.russhwolf.settings.get
import com.russhwolf.settings.set
import kotlinx.coroutines.delay
import moe.styx.common.compose.navigation.Navigator
import moe.styx.common.compose.settings
import moe.styx.common.compose.viewmodels.MediaStorage
import moe.styx.common.data.MediaEntry
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.components.player.activeChapterAt
import moe.styx.styx2m.misc.secondsDurationString
import moe.styx.styx2m.player.*
import kotlin.math.abs
import kotlin.math.roundToLong

private enum class ActiveTouchSheet {
    NONE,
    TRACKS,
    SETTINGS,
    CHAPTERS
}

@Composable
internal fun TouchPlayerContent(
    nav: Navigator,
    mediaPlayer: MediaPlayer,
    mediaStorage: MediaStorage,
    playerState: PlayerState,
    playbackStatus: PlaybackStatus,
    currentEntry: MediaEntry?,
    nextEntry: MediaEntry?,
    previousEntry: MediaEntry?,
    isRotationLocked: Boolean,
    onToggleRotationLock: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val systemController = rememberPlayerSystemController()

    val diagnostics by mediaPlayer.diagnostics.collectAsState()
    val playbackSpeed by mediaPlayer.playbackSpeed.collectAsState()
    val aspectMode by mediaPlayer.aspectMode.collectAsState()
    val subtitleDelayMs by mediaPlayer.subtitleDelayMs.collectAsState()

    val audioTracks = remember(playerState.trackList) {
        playerState.trackList.filter { it.type == PlayerTrackType.AUDIO }
    }
    val subtitleTracks = remember(playerState.trackList) {
        playerState.trackList.filter { it.type == PlayerTrackType.SUBTITLE }
    }
    val hasTracks = audioTracks.isNotEmpty() || subtitleTracks.isNotEmpty()

    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }
    var isLocked by rememberSaveable { mutableStateOf(false) }
    var showUnlockButton by remember { mutableStateOf(false) }
    var unlockTick by remember { mutableIntStateOf(0) }
    var activeSheet by remember { mutableStateOf(ActiveTouchSheet.NONE) }
    var showRemainingTime by rememberSaveable { mutableStateOf(true) }
    var performanceOverlayEnabled by rememberSaveable {
        mutableStateOf(settings["player-performance-overlay", false])
    }

    var scrubSeconds by remember { mutableStateOf<Long?>(null) }
    var isSpeedBoostActive by remember { mutableStateOf(false) }
    var speedBeforeBoost by remember { mutableFloatStateOf(1.0f) }

    var seekFeedback by remember { mutableStateOf<SeekFeedbackState?>(null) }
    var seekFeedbackTick by remember { mutableIntStateOf(0) }
    var seekFeedbackDirection by remember { mutableIntStateOf(0) }
    var accumulatedSeekDelta by remember { mutableLongStateOf(0L) }

    var swipeIndicator by remember { mutableStateOf<SwipeIndicatorState?>(null) }
    var swipeStartValue by remember { mutableFloatStateOf(0.5f) }
    var swipeCurrentValue by remember { mutableFloatStateOf(0.5f) }

    var horizontalSeek by remember { mutableStateOf<HorizontalSeekState?>(null) }
    var horizontalSeekStartSeconds by remember { mutableLongStateOf(0L) }
    var horizontalSeekFraction by remember { mutableFloatStateOf(0f) }

    var clockTick by remember { mutableIntStateOf(0) }

    fun bumpControlsTimer() {
        controlsInteractionTick += 1
    }

    fun clampSeek(target: Long): Long {
        val duration = mediaPlayer.fileLength.value
        if (duration <= 0L) return target.coerceAtLeast(0L)
        return target.coerceIn(0L, (duration - 1L).coerceAtLeast(0L))
    }

    // Keep clock & finish time fresh while HUD is visible.
    LaunchedEffect(controlsVisible) {
        while (controlsVisible) {
            clockTick += 1
            delay(15_000L)
        }
    }

    // Only poll backend diagnostics while the overlay is enabled AND currently visible with the HUD.
    val shouldPollDiagnostics = performanceOverlayEnabled && controlsVisible && !isLocked
    LaunchedEffect(shouldPollDiagnostics) {
        mediaPlayer.setDiagnosticsEnabled(shouldPollDiagnostics)
    }
    DisposableEffect(Unit) {
        onDispose {
            mediaPlayer.setDiagnosticsEnabled(false)
        }
    }

    // Auto-hide HUD after timeout unless scrubbing or a sheet is open.
    LaunchedEffect(controlsVisible, controlsInteractionTick, activeSheet, scrubSeconds, horizontalSeek, isLocked) {
        if (!controlsVisible || isLocked || activeSheet != ActiveTouchSheet.NONE || scrubSeconds != null || horizontalSeek != null) {
            return@LaunchedEffect
        }
        delay(4000L)
        controlsVisible = false
    }

    // Auto-hide unlock pill after tapping locked screen.
    LaunchedEffect(showUnlockButton, unlockTick) {
        if (!showUnlockButton) return@LaunchedEffect
        delay(2500L)
        showUnlockButton = false
    }

    // Auto-hide double-tap seek feedback.
    LaunchedEffect(seekFeedbackTick) {
        if (seekFeedback == null) return@LaunchedEffect
        delay(850L)
        seekFeedback = null
        seekFeedbackDirection = 0
        accumulatedSeekDelta = 0L
    }

    val (displayTitle, displaySubtitle) = remember(
        mediaStorage.media,
        currentEntry,
        playerState.mediaTitle,
        playerState.fileLength
    ) {
        buildTouchHeaderLabels(
            mediaName = mediaStorage.media.name,
            isSeries = mediaStorage.media.isSeries.toBoolean(),
            entry = currentEntry,
            embeddedTitle = playerState.mediaTitle,
            durationSeconds = playerState.fileLength
        )
    }

    val effectivePos = horizontalSeek?.targetSeconds ?: scrubSeconds ?: playerState.progress
    val remainingSeconds = (playerState.fileLength - effectivePos).coerceAtLeast(0L)
    val currentClock = remember(clockTick, controlsVisible) { currentClockTimeString(0L) }
    val finishClock = remember(clockTick, controlsVisible, remainingSeconds, playerState.fileLength) {
        if (playerState.fileLength > 0L) currentClockTimeString(remainingSeconds) else ""
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.zIndex(0f).fillMaxSize()) {
            mediaPlayer.PlayerComponent(mediaStorage.entries, mediaStorage.preferences)
        }

        // Dedicated gesture layer sits below TouchPlayerOverlay so tapping HUD controls
        // never leaks through to single-tap hide.
        Box(
            modifier = Modifier
                .zIndex(0.5f)
                .fillMaxSize()
                .touchPlayerGestures(
                    scope = scope,
                    isLocked = isLocked,
                    onSingleTap = {
                        if (isLocked) {
                            showUnlockButton = !showUnlockButton
                            if (showUnlockButton) unlockTick += 1
                        } else {
                            controlsVisible = !controlsVisible
                            if (controlsVisible) bumpControlsTimer()
                        }
                    },
                    onDoubleTapLeft = {
                        val step = -5L
                        val target = clampSeek(mediaPlayer.progress.value + step)
                        mediaPlayer.seek(target)
                        accumulatedSeekDelta = if (seekFeedbackDirection == -1) accumulatedSeekDelta + step else step
                        seekFeedbackDirection = -1
                        seekFeedback = SeekFeedbackState(deltaSeconds = accumulatedSeekDelta, isForward = false)
                        seekFeedbackTick += 1
                        if (controlsVisible) bumpControlsTimer()
                    },
                    onDoubleTapRight = {
                        val step = 10L
                        val target = clampSeek(mediaPlayer.progress.value + step)
                        mediaPlayer.seek(target)
                        accumulatedSeekDelta = if (seekFeedbackDirection == 1) accumulatedSeekDelta + step else step
                        seekFeedbackDirection = 1
                        seekFeedback = SeekFeedbackState(deltaSeconds = accumulatedSeekDelta, isForward = true)
                        seekFeedbackTick += 1
                        if (controlsVisible) bumpControlsTimer()
                    },
                    onSpeedBoostStart = {
                        if (mediaPlayer.capabilities.supportsPlaybackSpeed && mediaPlayer.playbackStatus.value is PlaybackStatus.Playing) {
                            speedBeforeBoost = mediaPlayer.playbackSpeed.value
                            isSpeedBoostActive = true
                            mediaPlayer.setPlaybackSpeed(2.0f)
                        }
                    },
                    onSpeedBoostEnd = {
                        if (isSpeedBoostActive) {
                            isSpeedBoostActive = false
                            mediaPlayer.setPlaybackSpeed(speedBeforeBoost)
                        }
                    },
                    onVerticalSwipeStart = { type ->
                        val initial = when (type) {
                            SwipeGestureType.BRIGHTNESS -> systemController.getBrightness()
                            SwipeGestureType.VOLUME -> systemController.getVolume()
                        }
                        swipeStartValue = initial
                        swipeCurrentValue = initial
                        swipeIndicator = SwipeIndicatorState(type, initial)
                    },
                    onVerticalSwipeDelta = { type, delta ->
                        val next = (swipeCurrentValue + delta).coerceIn(0f, 1f)
                        swipeCurrentValue = next
                        when (type) {
                            SwipeGestureType.BRIGHTNESS -> systemController.setBrightness(next)
                            SwipeGestureType.VOLUME -> systemController.setVolume(next)
                        }
                        swipeIndicator = SwipeIndicatorState(type, next)
                    },
                    onVerticalSwipeEnd = {
                        swipeIndicator = null
                    },
                    onHorizontalSwipeStart = {
                        val currentPos = mediaPlayer.progress.value
                        horizontalSeekStartSeconds = currentPos
                        horizontalSeekFraction = 0f
                        horizontalSeek = HorizontalSeekState(
                            targetSeconds = currentPos,
                            deltaSeconds = 0L,
                            chapterTitle = activeChapterAt(mediaPlayer.chapters.value, currentPos)?.title
                        )
                    },
                    onHorizontalSwipeDelta = { fractionDelta ->
                        val duration = mediaPlayer.fileLength.value
                        if (duration <= 0L) return@touchPlayerGestures
                        horizontalSeekFraction += fractionDelta
                        // Relative window across full width: ~90s for 24m episodes, scaling up to 150s for movies.
                        val seekSpanSeconds = (duration * 0.065f).coerceIn(60f, 150f).coerceAtMost(duration.toFloat())
                        val rawDelta = (horizontalSeekFraction * seekSpanSeconds).roundToLong()
                        val target = clampSeek(horizontalSeekStartSeconds + rawDelta)
                        horizontalSeek = HorizontalSeekState(
                            targetSeconds = target,
                            deltaSeconds = target - horizontalSeekStartSeconds,
                            chapterTitle = activeChapterAt(mediaPlayer.chapters.value, target)?.title
                        )
                    },
                    onHorizontalSwipeEnd = { cancelled ->
                        val finalSeek = horizontalSeek
                        horizontalSeek = null
                        horizontalSeekFraction = 0f
                        if (!cancelled && finalSeek != null && finalSeek.deltaSeconds != 0L) {
                            mediaPlayer.seek(finalSeek.targetSeconds)
                            if (controlsVisible) bumpControlsTimer()
                        }
                    }
                )
        )

        TouchPlayerOverlay(
            state = TouchPlayerUiState(
                title = displayTitle,
                subtitle = displaySubtitle,
                playbackStatus = playbackStatus,
                progressSeconds = playerState.progress,
                durationSeconds = playerState.fileLength,
                cacheEndSeconds = playerState.cacheEnd,
                chapters = playerState.chapters,
                hasTracks = hasTracks,
                hasPrevious = previousEntry != null,
                hasNext = nextEntry != null,
                controlsVisible = controlsVisible,
                isLocked = isLocked,
                showUnlockButton = showUnlockButton,
                isRotationLocked = isRotationLocked,
                showPerformanceOverlay = performanceOverlayEnabled,
                diagnostics = diagnostics,
                hasActiveSettingsOverrides = abs(playbackSpeed - 1.0f) > 0.01f ||
                        aspectMode != VideoAspectMode.FIT ||
                        subtitleDelayMs != 0L,
                showRemainingTime = showRemainingTime,
                currentClock = currentClock,
                finishClock = finishClock,
                scrubPositionSeconds = horizontalSeek?.targetSeconds ?: scrubSeconds,
                isSpeedBoostActive = isSpeedBoostActive,
                seekFeedback = seekFeedback,
                swipeIndicator = swipeIndicator,
                horizontalSeek = horizontalSeek
            ),
            onUserInteraction = ::bumpControlsTimer,
            onBack = { nav.pop() },
            onOpenSettings = {
                bumpControlsTimer()
                activeSheet = ActiveTouchSheet.SETTINGS
            },
            onOpenTracks = {
                bumpControlsTimer()
                activeSheet = ActiveTouchSheet.TRACKS
            },
            onToggleRotationLock = {
                bumpControlsTimer()
                onToggleRotationLock()
            },
            onToggleScreenLock = {
                isLocked = !isLocked
                if (isLocked) {
                    controlsVisible = false
                    showUnlockButton = true
                    unlockTick += 1
                } else {
                    showUnlockButton = false
                    controlsVisible = true
                    bumpControlsTimer()
                }
            },
            onPlayPause = {
                bumpControlsTimer()
                val shouldPlay = playbackStatus is PlaybackStatus.Paused || playbackStatus is PlaybackStatus.EOF
                mediaPlayer.setPlaying(shouldPlay)
            },
            onPreviousEpisode = {
                previousEntry?.let {
                    bumpControlsTimer()
                    mediaPlayer.playEntry(it, scope)
                }
            },
            onNextEpisode = {
                nextEntry?.let {
                    bumpControlsTimer()
                    mediaPlayer.playEntry(it, scope)
                }
            },
            onScrubStart = {
                bumpControlsTimer()
            },
            onScrubChange = { seconds ->
                scrubSeconds = seconds
                bumpControlsTimer()
            },
            onScrubFinish = { seconds ->
                mediaPlayer.seek(clampSeek(seconds))
                scrubSeconds = null
                bumpControlsTimer()
            },
            onToggleRemainingTime = {
                showRemainingTime = !showRemainingTime
                bumpControlsTimer()
            },
            onOpenChapters = {
                bumpControlsTimer()
                activeSheet = ActiveTouchSheet.CHAPTERS
            },
            modifier = Modifier.zIndex(1f)
        )
    }

    when (activeSheet) {
        ActiveTouchSheet.TRACKS -> {
            AudioSubtitlesModalSheet(
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
                onSelectAudio = { mediaPlayer.setAudioTrack(it) },
                onSelectSubtitle = { mediaPlayer.setSubtitleTrack(it) },
                onDismiss = {
                    activeSheet = ActiveTouchSheet.NONE
                    bumpControlsTimer()
                }
            )
        }

        ActiveTouchSheet.SETTINGS -> {
            PlaybackSettingsModalSheet(
                capabilities = mediaPlayer.capabilities,
                performanceOverlayEnabled = performanceOverlayEnabled,
                playbackSpeed = playbackSpeed,
                aspectMode = aspectMode,
                subtitleDelayMs = subtitleDelayMs,
                onPerformanceOverlayChange = { enabled ->
                    performanceOverlayEnabled = enabled
                    settings["player-performance-overlay"] = enabled
                },
                onPlaybackSpeedChange = { mediaPlayer.setPlaybackSpeed(it) },
                onAspectModeChange = { mediaPlayer.setAspectMode(it) },
                onSubtitleDelayChange = { mediaPlayer.setSubtitleDelayMs(it) },
                onDismiss = {
                    activeSheet = ActiveTouchSheet.NONE
                    bumpControlsTimer()
                }
            )
        }

        ActiveTouchSheet.CHAPTERS -> {
            ChaptersModalSheet(
                chapters = playerState.chapters,
                currentPositionSeconds = playerState.progress,
                onSelectChapter = { chapter ->
                    mediaPlayer.seek(clampSeek(chapter.time.toLong()))
                },
                onDismiss = {
                    activeSheet = ActiveTouchSheet.NONE
                    bumpControlsTimer()
                }
            )
        }

        ActiveTouchSheet.NONE -> Unit
    }
}

private fun buildTouchHeaderLabels(
    mediaName: String,
    isSeries: Boolean,
    entry: MediaEntry?,
    embeddedTitle: String,
    durationSeconds: Long
): Pair<String, String?> {
    val cleanEmbedded = embeddedTitle.trim().takeIf { it.isNotBlank() && !it.contains("?token") }
    val primaryTitle = mediaName.ifBlank { cleanEmbedded ?: "Unknown" }

    val subtitleParts = buildList {
        if (isSeries && entry != null && entry.entryNumber.isNotBlank()) {
            add("Ep ${entry.entryNumber}")
        }
        val entryTitle = entry?.nameEN?.takeIf { it.isNotBlank() }
            ?: entry?.nameDE?.takeIf { it.isNotBlank() }
            ?: cleanEmbedded?.takeIf { !it.equals(primaryTitle, ignoreCase = true) }
        if (!entryTitle.isNullOrBlank()) {
            add(entryTitle)
        }
        if (durationSeconds > 0L) {
            add(durationSeconds.secondsDurationString())
        }
    }

    return primaryTitle to subtitleParts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
