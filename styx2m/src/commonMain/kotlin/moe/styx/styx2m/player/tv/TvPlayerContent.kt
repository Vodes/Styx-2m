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
    playerState: PlayerState,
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

    val diagnostics by mediaPlayer.diagnostics.collectAsState()
    val playbackSpeed by mediaPlayer.playbackSpeed.collectAsState()
    val aspectMode by mediaPlayer.aspectMode.collectAsState()
    val subtitleDelayMs by mediaPlayer.subtitleDelayMs.collectAsState()

    val sortedChapters = remember(playerState.chapters) { playerState.chapters.normalizedSorted() }
    val trackGroups = rememberPlayerTrackGroups(playerState.trackList)
    val hasSettings = mediaPlayer.capabilities.supportsDiagnostics ||
            mediaPlayer.capabilities.supportsPlaybackSpeed ||
            mediaPlayer.capabilities.supportsAspectMode ||
            mediaPlayer.capabilities.supportsSubtitleDelay
    val defaultTopToolFocus = when {
        trackGroups.hasTracks -> tracksFocusRequester
        hasSettings -> settingsFocusRequester
        mediaPlayer.capabilities.supportsDiagnostics -> statsFocusRequester
        else -> null
    }

    val previousChapter = remember(sortedChapters, playerState.progress) {
        sortedChapters.findLast { it.time < (playerState.progress - 2) }
    }
    val nextChapter = remember(sortedChapters, playerState.progress) {
        sortedChapters.find { it.time > playerState.progress }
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

    fun clampSeek(position: Long): Long = clampSeekPosition(position, playerState.fileLength)

    fun resetSeekPreview() {
        seekPreviewPosition = null
        seekDelta = 0L
        seekBurstCount = 0
        lastSeekDirection = 0
        lastSeekInteractionAt = TimeSource.Monotonic.markNow()
    }

    fun currentSeekStep(): Long {
        val duration = playerState.fileLength.coerceAtLeast(0L)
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

        val basePosition = seekPreviewPosition ?: playerState.progress
        val nextPosition = clampSeek(basePosition + (currentSeekStep() * currentSeekMultiplier() * direction))
        seekPreviewPosition = nextPosition
        seekDelta = nextPosition - playerState.progress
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

    val (displayTitle, displaySubtitle) = remember(
        mediaStorage.media,
        currentEntry,
        playerState.mediaTitle,
        playerState.fileLength,
        sortedChapters,
        playerState.progress
    ) {
        buildPlayerHeaderLabels(
            mediaName = mediaStorage.media.name,
            isSeries = mediaStorage.media.isSeries.toBoolean(),
            entry = currentEntry,
            embeddedTitle = playerState.mediaTitle,
            durationSeconds = playerState.fileLength,
            fallbackChapterTitle = sortedChapters.activeChapterAt(playerState.progress)?.title
        )
    }

    val displayedPosition = seekPreviewPosition ?: playerState.progress
    val remainingSeconds = (playerState.fileLength - displayedPosition).coerceAtLeast(0L)
    val clockState = rememberPlayerClock(
        active = controlsVisible,
        remainingSeconds = remainingSeconds,
        durationSeconds = playerState.fileLength
    )

    val playbackLabel = when (playbackStatus) {
        PlaybackStatus.Buffering -> "Buffering"
        PlaybackStatus.Seeking -> "Seeking"
        PlaybackStatus.Paused -> "Paused"
        PlaybackStatus.EOF -> "Finished"
        else -> ""
    }
    val statusLine = buildList {
        if (playbackLabel.isNotBlank()) add(playbackLabel)
        if (abs(playbackSpeed - 1.0f) > 0.01f) add(formatPlaybackSpeed(playbackSpeed))
        if (clockState.finishClock.isNotBlank()) add("Ends at ${clockState.finishClock}")
    }.joinToString(" · ")

    val topToolActions = buildList {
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
                    highlighted = hasActiveSettingsOverrides(playbackSpeed, aspectMode, subtitleDelayMs),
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

    val transportActions = buildList {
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
                enabled = playerState.progress > 0L,
                focusRequester = seekBackFocusRequester,
                onClick = {
                    bumpControlsTimer()
                    mediaPlayer.seek(clampSeek(playerState.progress - 5L))
                }
            )
        )
        val isPaused = playbackStatus.isPausedOrEnded
        add(
            TvHudActionSpec(
                id = "playPause",
                icon = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                label = if (isPaused) "Play" else "Pause",
                enabled = playbackStatus !is PlaybackStatus.Idle,
                isPrimary = true,
                loading = playbackStatus.isLoading,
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
                enabled = playerState.fileLength <= 0L || playerState.progress < playerState.fileLength - 1L,
                focusRequester = seekForwardFocusRequester,
                onClick = {
                    bumpControlsTimer()
                    mediaPlayer.seek(clampSeek(playerState.progress + 10L))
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

    val openChaptersAction: (() -> Unit)? = if (sortedChapters.isNotEmpty()) {
        {
            bumpControlsTimer()
            showChaptersStrip = true
        }
    } else null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(rootFocusRequester)
            .focusable(enabled = activeModal == TvModalOverlay.NONE, interactionSource = remember { MutableInteractionSource() })
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false

                if (event.key == Key.Back || event.key == Key.Escape) {
                    if (activeModal != TvModalOverlay.NONE || showChaptersStrip || controlsVisible) {
                        handleBackAction()
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                if (activeModal != TvModalOverlay.NONE || showChaptersStrip) {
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
            val previewPos = seekPreviewPosition ?: playerState.progress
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
            TvPlayerHud(
                state = TvPlayerHudState(
                    title = displayTitle,
                    subtitle = displaySubtitle,
                    statusLine = statusLine,
                    currentClock = clockState.currentClock,
                    progressSeconds = playerState.progress,
                    durationSeconds = playerState.fileLength,
                    cacheEndSeconds = playerState.cacheEnd,
                    previewPositionSeconds = seekPreviewPosition,
                    chapters = sortedChapters,
                    showPerformanceOverlay = showPerformanceOverlay,
                    diagnostics = diagnostics,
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
                }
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
                    onPerformanceOverlayChange = { enabled ->
                        showPerformanceOverlay = enabled
                        settings[PLAYER_PERFORMANCE_OVERLAY_KEY] = enabled
                    },
                    onPlaybackSpeedChange = { mediaPlayer.setPlaybackSpeed(it) },
                    onAspectModeChange = { mediaPlayer.setAspectMode(it) },
                    onSubtitleDelayChange = { mediaPlayer.setSubtitleDelayMs(it) },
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
