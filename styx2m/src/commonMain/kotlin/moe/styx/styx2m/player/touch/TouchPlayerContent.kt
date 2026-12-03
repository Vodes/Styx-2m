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
import moe.styx.styx2m.player.*
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sign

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
    playbackStatus: PlaybackStatus,
    currentEntry: MediaEntry?,
    nextEntry: MediaEntry?,
    previousEntry: MediaEntry?,
    isRotationLocked: Boolean,
    onToggleRotationLock: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val systemController = rememberPlayerSystemController()

    val mediaTitle by mediaPlayer.mediaTitle.collectAsState()
    val fileLength by mediaPlayer.fileLength.collectAsState()
    val trackList by mediaPlayer.trackList.collectAsState()
    val chapters by mediaPlayer.chapters.collectAsState()
    val playbackSpeed by mediaPlayer.playbackSpeed.collectAsState()
    val aspectMode by mediaPlayer.aspectMode.collectAsState()
    val subtitleDelayMs by mediaPlayer.subtitleDelayMs.collectAsState()
    val processingState by mediaPlayer.videoProcessingState.collectAsState()

    val trackGroups = rememberPlayerTrackGroups(trackList)

    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }
    var isLocked by rememberSaveable { mutableStateOf(false) }
    var showUnlockButton by remember { mutableStateOf(false) }
    var unlockTick by remember { mutableIntStateOf(0) }
    var activeSheet by remember { mutableStateOf(ActiveTouchSheet.NONE) }
    var showRemainingTime by rememberSaveable { mutableStateOf(true) }
    var performanceOverlayEnabled by rememberSaveable {
        mutableStateOf(settings[PLAYER_PERFORMANCE_OVERLAY_KEY, false])
    }

    var scrubSeconds by remember { mutableStateOf<Long?>(null) }
    var isSpeedBoostActive by remember { mutableStateOf(false) }
    var speedBeforeBoost by remember { mutableFloatStateOf(1.0f) }

    var seekFeedback by remember { mutableStateOf<SeekFeedbackState?>(null) }
    var seekFeedbackTick by remember { mutableIntStateOf(0) }
    var seekFeedbackDirection by remember { mutableIntStateOf(0) }
    var accumulatedSeekDelta by remember { mutableLongStateOf(0L) }

    var swipeIndicator by remember { mutableStateOf<SwipeIndicatorState?>(null) }
    var swipeCurrentValue by remember { mutableFloatStateOf(0.5f) }

    var horizontalSeek by remember { mutableStateOf<HorizontalSeekState?>(null) }
    var horizontalSeekStartSeconds by remember { mutableLongStateOf(0L) }
    var horizontalSeekFraction by remember { mutableFloatStateOf(0f) }

    fun bumpControlsTimer() {
        controlsInteractionTick += 1
    }

    fun clampSeek(target: Long): Long = clampSeekPosition(target, mediaPlayer.fileLength.value)

    PlayerDiagnosticsPollingEffect(
        mediaPlayer = mediaPlayer,
        enabled = performanceOverlayEnabled && controlsVisible && !isLocked
    )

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
        mediaTitle,
        fileLength
    ) {
        buildPlayerHeaderLabels(
            mediaName = mediaStorage.media.name,
            isSeries = mediaStorage.media.isSeries.toBoolean(),
            entry = currentEntry,
            embeddedTitle = mediaTitle,
            durationSeconds = fileLength
        )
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
                        mediaPlayer.seek(clampSeek(mediaPlayer.progress.value + step))
                        accumulatedSeekDelta = if (seekFeedbackDirection == -1) accumulatedSeekDelta + step else step
                        seekFeedbackDirection = -1
                        seekFeedback = SeekFeedbackState(deltaSeconds = accumulatedSeekDelta, isForward = false)
                        seekFeedbackTick += 1
                        if (controlsVisible) bumpControlsTimer()
                    },
                    onDoubleTapRight = {
                        val step = 10L
                        mediaPlayer.seek(clampSeek(mediaPlayer.progress.value + step))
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
                            chapterTitle = mediaPlayer.chapters.value.activeChapterAt(currentPos)?.title
                        )
                    },
                    onHorizontalSwipeDelta = { fractionDelta ->
                        val duration = mediaPlayer.fileLength.value
                        if (duration <= 0L) return@touchPlayerGestures
                        horizontalSeekFraction += fractionDelta
                        // Gentle quadratic ramp: precise for short drags (~9s at 10% width),
                        // smoothly accelerating to multi-minute jumps across the full width.
                        val baseSpanSeconds = (duration * 0.055f).coerceIn(50f, 120f).coerceAtMost(duration.toFloat())
                        val absF = abs(horizontalSeekFraction)
                        val curved = sign(horizontalSeekFraction) * (absF + 1.8f * absF * absF)
                        val rawDelta = (curved * baseSpanSeconds).roundToLong()
                        val target = clampSeek(horizontalSeekStartSeconds + rawDelta)
                        horizontalSeek = HorizontalSeekState(
                            targetSeconds = target,
                            deltaSeconds = target - horizontalSeekStartSeconds,
                            chapterTitle = mediaPlayer.chapters.value.activeChapterAt(target)?.title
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

        TouchPlayerLiveOverlay(
            mediaPlayer = mediaPlayer,
            title = displayTitle,
            subtitle = displaySubtitle,
            playbackStatus = playbackStatus,
            durationSeconds = fileLength,
            chapters = chapters,
            hasTracks = trackGroups.hasTracks,
            hasPrevious = previousEntry != null,
            hasNext = nextEntry != null,
            controlsVisible = controlsVisible,
            isLocked = isLocked,
            showUnlockButton = showUnlockButton,
            isRotationLocked = isRotationLocked,
            showPerformanceOverlay = performanceOverlayEnabled,
            hasActiveSettingsOverrides = hasActiveSettingsOverrides(playbackSpeed, aspectMode, subtitleDelayMs),
            showRemainingTime = showRemainingTime,
            scrubSeconds = scrubSeconds,
            isSpeedBoostActive = isSpeedBoostActive,
            seekFeedback = seekFeedback,
            swipeIndicator = swipeIndicator,
            horizontalSeek = horizontalSeek,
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
                mediaPlayer.setPlaying(playbackStatus.isPausedOrEnded)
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
                audioTracks = trackGroups.audioTracks,
                subtitleTracks = trackGroups.subtitleTracks,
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
                processingState = processingState,
                onPerformanceOverlayChange = { enabled ->
                    performanceOverlayEnabled = enabled
                    settings[PLAYER_PERFORMANCE_OVERLAY_KEY] = enabled
                },
                onPlaybackSpeedChange = { mediaPlayer.setPlaybackSpeed(it) },
                onAspectModeChange = { mediaPlayer.setAspectMode(it) },
                onSubtitleDelayChange = { mediaPlayer.setSubtitleDelayMs(it) },
                onDebandModeChange = { mediaPlayer.setDebandMode(it) },
                onShaderPresetChange = { mediaPlayer.setShaderPreset(it) },
                onDismiss = {
                    activeSheet = ActiveTouchSheet.NONE
                    bumpControlsTimer()
                }
            )
        }

        ActiveTouchSheet.CHAPTERS -> {
            val currentProgress by mediaPlayer.progress.collectAsState()
            ChaptersModalSheet(
                chapters = chapters,
                currentPositionSeconds = currentProgress,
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

@Composable
private fun TouchPlayerLiveOverlay(
    mediaPlayer: MediaPlayer,
    title: String,
    subtitle: String?,
    playbackStatus: PlaybackStatus,
    durationSeconds: Long,
    chapters: List<moe.styx.styx2m.misc.Chapter>,
    hasTracks: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    controlsVisible: Boolean,
    isLocked: Boolean,
    showUnlockButton: Boolean,
    isRotationLocked: Boolean,
    showPerformanceOverlay: Boolean,
    hasActiveSettingsOverrides: Boolean,
    showRemainingTime: Boolean,
    scrubSeconds: Long?,
    isSpeedBoostActive: Boolean,
    seekFeedback: SeekFeedbackState?,
    swipeIndicator: SwipeIndicatorState?,
    horizontalSeek: HorizontalSeekState?,
    onUserInteraction: () -> Unit,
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
    modifier: Modifier = Modifier
) {
    val hudActive = controlsVisible && !isLocked
    val progressSeconds = if (hudActive) mediaPlayer.progress.collectAsState().value else mediaPlayer.progress.value
    val cacheEndSeconds = if (hudActive) mediaPlayer.cacheEnd.collectAsState().value else mediaPlayer.cacheEnd.value
    val effectivePos = horizontalSeek?.targetSeconds ?: scrubSeconds ?: progressSeconds
    val remainingSeconds = (durationSeconds - effectivePos).coerceAtLeast(0L)
    val clockState = rememberPlayerClock(
        active = hudActive,
        remainingSeconds = remainingSeconds,
        durationSeconds = durationSeconds
    )

    TouchPlayerOverlay(
        state = TouchPlayerUiState(
            title = title,
            subtitle = subtitle,
            playbackStatus = playbackStatus,
            progressSeconds = progressSeconds,
            durationSeconds = durationSeconds,
            cacheEndSeconds = cacheEndSeconds,
            chapters = chapters,
            hasTracks = hasTracks,
            hasPrevious = hasPrevious,
            hasNext = hasNext,
            controlsVisible = controlsVisible,
            isLocked = isLocked,
            showUnlockButton = showUnlockButton,
            isRotationLocked = isRotationLocked,
            showPerformanceOverlay = showPerformanceOverlay,
            diagnostics = null,
            hasActiveSettingsOverrides = hasActiveSettingsOverrides,
            showRemainingTime = showRemainingTime,
            currentClock = clockState.currentClock,
            finishClock = clockState.finishClock,
            scrubPositionSeconds = horizontalSeek?.targetSeconds ?: scrubSeconds,
            isSpeedBoostActive = isSpeedBoostActive,
            seekFeedback = seekFeedback,
            swipeIndicator = swipeIndicator,
            horizontalSeek = horizontalSeek
        ),
        onUserInteraction = onUserInteraction,
        onBack = onBack,
        onOpenSettings = onOpenSettings,
        onOpenTracks = onOpenTracks,
        onToggleRotationLock = onToggleRotationLock,
        onToggleScreenLock = onToggleScreenLock,
        onPlayPause = onPlayPause,
        onPreviousEpisode = onPreviousEpisode,
        onNextEpisode = onNextEpisode,
        onScrubStart = onScrubStart,
        onScrubChange = onScrubChange,
        onScrubFinish = onScrubFinish,
        onToggleRemainingTime = onToggleRemainingTime,
        onOpenChapters = onOpenChapters,
        modifier = modifier,
        diagnosticsFlow = mediaPlayer.diagnostics
    )
}
