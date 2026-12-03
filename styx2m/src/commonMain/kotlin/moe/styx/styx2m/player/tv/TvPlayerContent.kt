package moe.styx.styx2m.player.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import com.russhwolf.settings.get
import com.russhwolf.settings.set
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.styx.common.compose.navigation.Navigator
import moe.styx.common.compose.settings
import moe.styx.common.compose.viewmodels.MediaStorage
import moe.styx.common.data.MediaEntry
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.player.*
import kotlin.math.abs
import kotlin.time.TimeSource

private enum class TvModalOverlay {
    NONE,
    TRACKS,
    SETTINGS
}

@Composable
internal fun TvPlayerContent(
    nav: Navigator,
    mediaPlayer: MediaPlayer,
    mediaStorage: MediaStorage,
    playbackStatus: PlaybackStatus,
    currentEntry: MediaEntry?,
    nextEntry: MediaEntry?,
    previousEntry: MediaEntry?
) {
    val scope = rememberCoroutineScope()
    val rootFocusRequester = remember { FocusRequester() }
    val seekBarFocusRequester = remember { FocusRequester() }
    val prevEpFocusRequester = remember { FocusRequester() }
    val prevChapterFocusRequester = remember { FocusRequester() }
    val seekBackFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val seekForwardFocusRequester = remember { FocusRequester() }
    val nextChapterFocusRequester = remember { FocusRequester() }
    val nextEpFocusRequester = remember { FocusRequester() }
    val statsFocusRequester = remember { FocusRequester() }
    val settingsFocusRequester = remember { FocusRequester() }
    val tracksFocusRequester = remember { FocusRequester() }

    val mediaTitle by mediaPlayer.mediaTitle.collectAsState()
    val fileLength by mediaPlayer.fileLength.collectAsState()
    val trackList by mediaPlayer.trackList.collectAsState()
    val chapters by mediaPlayer.chapters.collectAsState()
    val playbackSpeed by mediaPlayer.playbackSpeed.collectAsState()
    val aspectMode by mediaPlayer.aspectMode.collectAsState()
    val subtitleDelayMs by mediaPlayer.subtitleDelayMs.collectAsState()
    val processingState by mediaPlayer.videoProcessingState.collectAsState()

    val sortedChapters = remember(chapters) { chapters.normalizedSorted() }
    val trackGroups = rememberPlayerTrackGroups(trackList)
    val hasSettings = mediaPlayer.capabilities.hasSettings
    val defaultTopToolFocus = when {
        trackGroups.hasTracks -> tracksFocusRequester
        hasSettings -> settingsFocusRequester
        mediaPlayer.capabilities.supportsDiagnostics -> statsFocusRequester
        else -> null
    }

    var controlsVisible by rememberSaveable { mutableStateOf(false) }
    var showChaptersStrip by rememberSaveable { mutableStateOf(false) }
    var activeModal by remember { mutableStateOf(TvModalOverlay.NONE) }
    var showPerformanceOverlay by rememberSaveable {
        mutableStateOf(settings[PLAYER_PERFORMANCE_OVERLAY_KEY, false])
    }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }
    var lastFocusedId by remember { mutableStateOf<String?>(null) }

    var seekPreviewPosition by remember { mutableStateOf<Long?>(null) }
    var seekPreviewVersion by remember { mutableIntStateOf(0) }
    var seekDelta by remember { mutableLongStateOf(0L) }
    var lastSeekDirection by remember { mutableIntStateOf(0) }
    var lastSeekInteractionAt by remember { mutableStateOf(TimeSource.Monotonic.markNow()) }
    var seekBurstCount by remember { mutableIntStateOf(0) }

    fun bumpControlsTimer() {
        controlsInteractionTick += 1
    }

    fun requestFocusSafe(focusRequester: FocusRequester, delayMs: Long = 36L) {
        scope.launch {
            delay(delayMs)
            runCatching { focusRequester.requestFocus() }
        }
    }

    fun revealControls(focusRequester: FocusRequester = playPauseFocusRequester) {
        showChaptersStrip = false
        controlsVisible = true
        bumpControlsTimer()
        requestFocusSafe(focusRequester)
    }

    fun hideControls() {
        activeModal = TvModalOverlay.NONE
        showChaptersStrip = false
        controlsVisible = false
        bumpControlsTimer()
        // Wait for HUD fade-out to finish before reclaiming focus to root so the
        // focused pill doesn't snap shut while fading out.
        requestFocusSafe(rootFocusRequester, delayMs = HUD_EXIT_MS + 30L)
    }

    fun handleBackAction() {
        when {
            activeModal != TvModalOverlay.NONE -> {
                val returnTarget = if (activeModal == TvModalOverlay.TRACKS) tracksFocusRequester else settingsFocusRequester
                activeModal = TvModalOverlay.NONE
                bumpControlsTimer()
                requestFocusSafe(returnTarget)
            }

            showChaptersStrip -> {
                showChaptersStrip = false
                bumpControlsTimer()
                requestFocusSafe(playPauseFocusRequester)
            }

            controlsVisible -> hideControls()
        }
    }

    PlayerBackHandler(
        enabled = activeModal != TvModalOverlay.NONE || showChaptersStrip || controlsVisible,
        onBack = ::handleBackAction
    )

    fun clampSeek(position: Long): Long = clampSeekPosition(position, mediaPlayer.fileLength.value)

    fun resetSeekPreview() {
        seekPreviewPosition = null
        seekDelta = 0L
        seekBurstCount = 0
        lastSeekDirection = 0
        lastSeekInteractionAt = TimeSource.Monotonic.markNow()
    }

    fun currentSeekStep(): Long {
        val duration = mediaPlayer.fileLength.value.coerceAtLeast(0L)
        return when {
            duration <= 0L -> 10L
            duration < 30L * 60L -> 10L
            duration < 90L * 60L -> 30L
            else -> 60L
        }
    }

    fun currentSeekMultiplier(): Long = when {
        seekBurstCount < 2 -> 1L
        seekBurstCount < 4 -> 3L
        seekBurstCount < 7 -> 6L
        else -> 12L
    }

    fun queueSeek(direction: Int) {
        if (direction == lastSeekDirection && lastSeekInteractionAt.elapsedNow().inWholeMilliseconds <= 850L) {
            seekBurstCount += 1
        } else {
            seekBurstCount = 0
        }
        lastSeekDirection = direction
        lastSeekInteractionAt = TimeSource.Monotonic.markNow()

        val currentProgress = mediaPlayer.progress.value
        val basePosition = seekPreviewPosition ?: currentProgress
        val nextPosition = clampSeek(basePosition + (currentSeekStep() * currentSeekMultiplier() * direction))
        seekPreviewPosition = nextPosition
        seekDelta = nextPosition - currentProgress
        seekPreviewVersion += 1
        bumpControlsTimer()
    }

    PlayerDiagnosticsPollingEffect(
        mediaPlayer = mediaPlayer,
        enabled = showPerformanceOverlay && controlsVisible && activeModal == TvModalOverlay.NONE
    )

    LaunchedEffect(Unit) {
        delay(100)
        runCatching { rootFocusRequester.requestFocus() }
    }

    LaunchedEffect(controlsVisible, activeModal, showChaptersStrip, controlsInteractionTick) {
        if (!controlsVisible || activeModal != TvModalOverlay.NONE || showChaptersStrip) return@LaunchedEffect
        delay(4000L)
        hideControls()
    }

    LaunchedEffect(seekPreviewVersion) {
        val targetPosition = seekPreviewPosition ?: return@LaunchedEffect
        delay(260)
        if (seekPreviewPosition == targetPosition) {
            mediaPlayer.seek(targetPosition)
        }
    }

    LaunchedEffect(seekPreviewVersion, controlsVisible) {
        val previewVersion = seekPreviewVersion
        val targetPosition = seekPreviewPosition ?: return@LaunchedEffect
        delay(if (controlsVisible) 1800 else 1000)
        if (seekPreviewVersion == previewVersion && seekPreviewPosition == targetPosition) {
            resetSeekPreview()
        }
    }

    LaunchedEffect(currentEntry?.GUID) {
        resetSeekPreview()
    }

    val openChaptersAction: (() -> Unit)? = remember(sortedChapters.isNotEmpty()) {
        if (sortedChapters.isNotEmpty()) {
            {
                bumpControlsTimer()
                showChaptersStrip = true
            }
        } else null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(rootFocusRequester)
            .focusable(enabled = activeModal == TvModalOverlay.NONE, interactionSource = remember { MutableInteractionSource() })
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false

                if (activeModal != TvModalOverlay.NONE) {
                    return@onPreviewKeyEvent false
                }

                if (event.key == Key.Escape) {
                    if (showChaptersStrip || controlsVisible) {
                        handleBackAction()
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                if (showChaptersStrip) {
                    return@onPreviewKeyEvent false
                }

                when (event.key) {
                    Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                        if (!controlsVisible) {
                            revealControls(playPauseFocusRequester)
                            true
                        } else {
                            false
                        }
                    }

                    Key.MediaPlayPause -> {
                        mediaPlayer.setPlaying(playbackStatus.isPausedOrEnded)
                        if (!controlsVisible) {
                            revealControls(playPauseFocusRequester)
                        } else {
                            bumpControlsTimer()
                        }
                        true
                    }

                    Key.DirectionLeft -> {
                        if (!controlsVisible) {
                            queueSeek(-1)
                            true
                        } else {
                            false
                        }
                    }

                    Key.DirectionRight -> {
                        if (!controlsVisible) {
                            queueSeek(1)
                            true
                        } else {
                            false
                        }
                    }

                    Key.DirectionUp -> {
                        if (!controlsVisible) {
                            revealControls(defaultTopToolFocus ?: seekBarFocusRequester)
                            true
                        } else {
                            false
                        }
                    }

                    Key.DirectionDown -> {
                        if (!controlsVisible) {
                            if (sortedChapters.isNotEmpty()) {
                                controlsVisible = true
                                showChaptersStrip = true
                                bumpControlsTimer()
                            } else {
                                revealControls(playPauseFocusRequester)
                            }
                            true
                        } else {
                            false
                        }
                    }

                    Key.MediaRewind, Key.MediaSkipBackward -> {
                        queueSeek(-1)
                        true
                    }

                    Key.MediaFastForward, Key.MediaSkipForward -> {
                        queueSeek(1)
                        true
                    }

                    Key.Captions, Key.MediaAudioTrack -> {
                        if (trackGroups.hasTracks) {
                            controlsVisible = true
                            activeModal = TvModalOverlay.TRACKS
                            bumpControlsTimer()
                            true
                        } else {
                            false
                        }
                    }

                    else -> false
                }
            }
    ) {
        mediaPlayer.PlayerComponent(mediaStorage.entries, mediaStorage.preferences)

        if (seekPreviewPosition != null && !controlsVisible) {
            val previewPos = seekPreviewPosition ?: mediaPlayer.progress.value
            TvSeekPreviewOverlay(
                visible = true,
                delta = seekDelta,
                targetPosition = previewPos,
                chapterTitle = sortedChapters.activeChapterAt(previewPos)?.title,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 44.dp)
            )
        }

        AnimatedVisibility(
            visible = controlsVisible && activeModal == TvModalOverlay.NONE,
            enter = fadeIn(tween(HUD_ENTER_MS)),
            exit = fadeOut(tween(HUD_EXIT_MS))
        ) {
            val progress by mediaPlayer.progress.collectAsState()
            val cacheEnd by mediaPlayer.cacheEnd.collectAsState()

            val previousChapter = remember(sortedChapters, progress) {
                sortedChapters.findLast { it.time < (progress - 2) }
            }
            val nextChapter = remember(sortedChapters, progress) {
                sortedChapters.find { it.time > progress }
            }
            val (displayTitle, displaySubtitle) = remember(
                mediaStorage.media,
                currentEntry,
                mediaTitle,
                fileLength,
                sortedChapters,
                progress
            ) {
                buildPlayerHeaderLabels(
                    mediaName = mediaStorage.media.name,
                    isSeries = mediaStorage.media.isSeries.toBoolean(),
                    entry = currentEntry,
                    embeddedTitle = mediaTitle,
                    durationSeconds = fileLength,
                    fallbackChapterTitle = sortedChapters.activeChapterAt(progress)?.title
                )
            }

            val displayedPosition = seekPreviewPosition ?: progress
            val remainingSeconds = (fileLength - displayedPosition).coerceAtLeast(0L)
            val clockState = rememberPlayerClock(
                active = controlsVisible,
                remainingSeconds = remainingSeconds,
                durationSeconds = fileLength
            )
            val playbackLabel = when (playbackStatus) {
                PlaybackStatus.Buffering -> "Buffering"
                PlaybackStatus.Seeking -> "Seeking"
                PlaybackStatus.Paused -> "Paused"
                PlaybackStatus.EOF -> "Finished"
                else -> ""
            }
            val statusLine = remember(playbackLabel, playbackSpeed, clockState.finishClock) {
                buildList {
                    if (playbackLabel.isNotBlank()) add(playbackLabel)
                    if (abs(playbackSpeed - 1.0f) > 0.01f) add(formatPlaybackSpeed(playbackSpeed))
                    if (clockState.finishClock.isNotBlank()) add("Ends at ${clockState.finishClock}")
                }.joinToString(" · ")
            }

            val hasSettingsOverrides = hasActiveSettingsOverrides(playbackSpeed, aspectMode, subtitleDelayMs)
            val topToolActions = remember(
                mediaPlayer.capabilities.supportsDiagnostics,
                showPerformanceOverlay,
                hasSettings,
                hasSettingsOverrides,
                trackGroups.hasTracks
            ) {
                buildList {
                    if (mediaPlayer.capabilities.supportsDiagnostics) {
                        add(
                            TvHudActionSpec(
                                id = "stats",
                                icon = Icons.Default.Equalizer,
                                label = "Stats",
                                highlighted = showPerformanceOverlay,
                                focusRequester = statsFocusRequester,
                                onClick = {
                                    bumpControlsTimer()
                                    val nextVal = !showPerformanceOverlay
                                    showPerformanceOverlay = nextVal
                                    settings[PLAYER_PERFORMANCE_OVERLAY_KEY] = nextVal
                                }
                            )
                        )
                    }
                    if (hasSettings) {
                        add(
                            TvHudActionSpec(
                                id = "settings",
                                icon = Icons.Default.Tune,
                                label = "Settings",
                                highlighted = hasSettingsOverrides,
                                focusRequester = settingsFocusRequester,
                                onClick = {
                                    bumpControlsTimer()
                                    activeModal = TvModalOverlay.SETTINGS
                                }
                            )
                        )
                    }
                    if (trackGroups.hasTracks) {
                        add(
                            TvHudActionSpec(
                                id = "tracks",
                                icon = Icons.Default.Subtitles,
                                label = "Tracks",
                                focusRequester = tracksFocusRequester,
                                onClick = {
                                    bumpControlsTimer()
                                    activeModal = TvModalOverlay.TRACKS
                                }
                            )
                        )
                    }
                }
            }

            val canSeekBack = progress > 0L
            val canSeekForward = fileLength <= 0L || progress < fileLength - 1L
            val isPaused = playbackStatus.isPausedOrEnded
            val transportActions = remember(
                previousEntry,
                nextEntry,
                sortedChapters.isNotEmpty(),
                previousChapter,
                nextChapter,
                canSeekBack,
                canSeekForward,
                playbackStatus
            ) {
                buildList {
                    if (previousEntry != null || nextEntry != null) {
                        add(
                            TvHudActionSpec(
                                id = "prevEp",
                                icon = Icons.Default.SkipPrevious,
                                label = "Prev Ep",
                                enabled = previousEntry != null,
                                focusRequester = prevEpFocusRequester,
                                onClick = {
                                    previousEntry?.let {
                                        bumpControlsTimer()
                                        mediaPlayer.playEntry(it, scope)
                                    }
                                }
                            )
                        )
                    }
                    if (sortedChapters.isNotEmpty()) {
                        add(
                            TvHudActionSpec(
                                id = "prevChap",
                                icon = Icons.Default.FastRewind,
                                label = "Prev Chapter",
                                enabled = previousChapter != null,
                                focusRequester = prevChapterFocusRequester,
                                onClick = {
                                    previousChapter?.let {
                                        bumpControlsTimer()
                                        mediaPlayer.seek(clampSeek(it.time.toLong()))
                                    }
                                }
                            )
                        )
                    }
                    add(
                        TvHudActionSpec(
                            id = "seekBack",
                            icon = Icons.Default.Replay5,
                            label = "-5s",
                            enabled = canSeekBack,
                            focusRequester = seekBackFocusRequester,
                            onClick = {
                                bumpControlsTimer()
                                mediaPlayer.seek(clampSeek(mediaPlayer.progress.value - 5L))
                            }
                        )
                    )
                    add(
                        TvHudActionSpec(
                            id = "playPause",
                            icon = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            label = if (isPaused) "Play" else "Pause",
                            enabled = playbackStatus !is PlaybackStatus.Idle,
                            isPrimary = true,
                            loading = playbackStatus.isLoading,
                            animateIcon = true,
                            focusRequester = playPauseFocusRequester,
                            onClick = {
                                bumpControlsTimer()
                                mediaPlayer.setPlaying(isPaused)
                            }
                        )
                    )
                    add(
                        TvHudActionSpec(
                            id = "seekFwd",
                            icon = Icons.Default.Forward10,
                            label = "+10s",
                            enabled = canSeekForward,
                            focusRequester = seekForwardFocusRequester,
                            onClick = {
                                bumpControlsTimer()
                                mediaPlayer.seek(clampSeek(mediaPlayer.progress.value + 10L))
                            }
                        )
                    )
                    if (sortedChapters.isNotEmpty()) {
                        add(
                            TvHudActionSpec(
                                id = "nextChap",
                                icon = Icons.Default.FastForward,
                                label = "Next Chapter",
                                enabled = nextChapter != null,
                                focusRequester = nextChapterFocusRequester,
                                onClick = {
                                    nextChapter?.let {
                                        bumpControlsTimer()
                                        mediaPlayer.seek(clampSeek(it.time.toLong()))
                                    }
                                }
                            )
                        )
                    }
                    if (previousEntry != null || nextEntry != null) {
                        add(
                            TvHudActionSpec(
                                id = "nextEp",
                                icon = Icons.Default.SkipNext,
                                label = "Next Ep",
                                enabled = nextEntry != null,
                                focusRequester = nextEpFocusRequester,
                                onClick = {
                                    nextEntry?.let {
                                        bumpControlsTimer()
                                        mediaPlayer.playEntry(it, scope)
                                    }
                                }
                            )
                        )
                    }
                }
            }

            TvPlayerHud(
                state = TvPlayerHudState(
                    title = displayTitle,
                    subtitle = displaySubtitle,
                    statusLine = statusLine,
                    currentClock = clockState.currentClock,
                    progressSeconds = progress,
                    durationSeconds = fileLength,
                    cacheEndSeconds = cacheEnd,
                    previewPositionSeconds = seekPreviewPosition,
                    chapters = sortedChapters,
                    showPerformanceOverlay = showPerformanceOverlay,
                    diagnostics = null,
                    showChaptersStrip = showChaptersStrip,
                    controlsVisible = controlsVisible,
                    lastFocusedId = lastFocusedId
                ),
                topToolActions = topToolActions,
                transportActions = transportActions,
                seekBarFocusRequester = seekBarFocusRequester,
                defaultTopToolFocus = defaultTopToolFocus,
                primaryControlFocus = playPauseFocusRequester,
                onFocusedIdChanged = { lastFocusedId = it },
                onInteraction = ::bumpControlsTimer,
                onSeekBackward = { queueSeek(-1) },
                onSeekForward = { queueSeek(1) },
                onConfirmSeek = {
                    seekPreviewPosition?.let { target ->
                        mediaPlayer.seek(target)
                        resetSeekPreview()
                    }
                    bumpControlsTimer()
                },
                onOpenChapters = openChaptersAction,
                onSelectChapter = { chapter ->
                    mediaPlayer.seek(clampSeek(chapter.time.toLong()))
                    showChaptersStrip = false
                    bumpControlsTimer()
                    requestFocusSafe(playPauseFocusRequester)
                },
                onCloseChapters = {
                    showChaptersStrip = false
                    bumpControlsTimer()
                    requestFocusSafe(playPauseFocusRequester)
                },
                diagnosticsFlow = mediaPlayer.diagnostics
            )
        }

        when (activeModal) {
            TvModalOverlay.TRACKS -> {
                TvTrackSelectionOverlay(
                    audioTracks = trackGroups.audioTracks,
                    subtitleTracks = trackGroups.subtitleTracks,
                    onSelectAudio = { mediaPlayer.setAudioTrack(it) },
                    onSelectSubtitle = { mediaPlayer.setSubtitleTrack(it) },
                    onDismiss = {
                        activeModal = TvModalOverlay.NONE
                        bumpControlsTimer()
                        requestFocusSafe(tracksFocusRequester)
                    }
                )
            }

            TvModalOverlay.SETTINGS -> {
                TvPlaybackSettingsOverlay(
                    capabilities = mediaPlayer.capabilities,
                    performanceOverlayEnabled = showPerformanceOverlay,
                    playbackSpeed = playbackSpeed,
                    aspectMode = aspectMode,
                    subtitleDelayMs = subtitleDelayMs,
                    processingState = processingState,
                    onPerformanceOverlayChange = { enabled ->
                        showPerformanceOverlay = enabled
                        settings[PLAYER_PERFORMANCE_OVERLAY_KEY] = enabled
                    },
                    onPlaybackSpeedChange = { mediaPlayer.setPlaybackSpeed(it) },
                    onAspectModeChange = { mediaPlayer.setAspectMode(it) },
                    onSubtitleDelayChange = { mediaPlayer.setSubtitleDelayMs(it) },
                    onDebandModeChange = { mediaPlayer.setDebandMode(it) },
                    onShaderPresetChange = { mediaPlayer.setShaderPreset(it) },
                    onDismiss = {
                        activeModal = TvModalOverlay.NONE
                        bumpControlsTimer()
                        requestFocusSafe(settingsFocusRequester)
                    }
                )
            }

            TvModalOverlay.NONE -> Unit
        }
    }
}

private const val HUD_ENTER_MS = 160
private const val HUD_EXIT_MS = 180
