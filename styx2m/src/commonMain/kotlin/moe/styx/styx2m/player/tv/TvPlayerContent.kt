package moe.styx.styx2m.player.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.russhwolf.settings.get
import com.russhwolf.settings.set
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.styx.common.compose.components.darkScheme
import moe.styx.common.compose.navigation.Navigator
import moe.styx.common.compose.settings
import moe.styx.common.compose.viewmodels.MediaStorage
import moe.styx.common.data.MediaEntry
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.components.player.PlayerPerformanceOverlay
import moe.styx.styx2m.components.player.activeChapterAt
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.secondsDurationString
import moe.styx.styx2m.player.MediaPlayer
import moe.styx.styx2m.player.PlaybackStatus
import moe.styx.styx2m.player.PlayerBackHandler
import moe.styx.styx2m.player.PlayerState
import moe.styx.styx2m.player.PlayerTrackType
import moe.styx.styx2m.player.VideoAspectMode
import moe.styx.styx2m.player.currentClockTimeString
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

    val sortedChapters = remember(playerState.chapters) {
        playerState.chapters
            .filter { !it.time.isNaN() && !it.time.isInfinite() && it.time >= 0f }
            .sortedBy(Chapter::time)
    }
    val audioTracks = remember(playerState.trackList) {
        playerState.trackList.filter { it.type == PlayerTrackType.AUDIO }
    }
    val subtitleTracks = remember(playerState.trackList) {
        playerState.trackList.filter { it.type == PlayerTrackType.SUBTITLE }
    }
    val hasTracks = audioTracks.isNotEmpty() || subtitleTracks.isNotEmpty()
    val hasSettings = mediaPlayer.capabilities.supportsDiagnostics ||
        mediaPlayer.capabilities.supportsPlaybackSpeed ||
        mediaPlayer.capabilities.supportsAspectMode ||
        mediaPlayer.capabilities.supportsSubtitleDelay
    val hasTopTools = mediaPlayer.capabilities.supportsDiagnostics || hasSettings || hasTracks
    val defaultTopToolFocus = when {
        hasTracks -> tracksFocusRequester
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
        mutableStateOf(settings["player-performance-overlay", false])
    }
    var controlsInteractionTick by remember { mutableIntStateOf(0) }
    var clockTick by remember { mutableIntStateOf(0) }
    var lastFocusedId by remember { mutableStateOf<String?>(null) }

    var seekPreviewPosition by remember { mutableStateOf<Long?>(null) }
    var seekPreviewVersion by remember { mutableIntStateOf(0) }
    var seekDelta by remember { mutableLongStateOf(0L) }
    var lastSeekDirection by remember { mutableIntStateOf(0) }
    var lastSeekInteractionAt by remember { mutableStateOf(TimeSource.Monotonic.markNow()) }
    var seekBurstCount by remember { mutableIntStateOf(0) }
    var seekBarFocused by remember { mutableStateOf(false) }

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

            controlsVisible -> {
                hideControls()
            }
        }
    }

    // Intercept Android system Back dispatcher before Navigator pops PlayerView.
    PlayerBackHandler(
        enabled = activeModal != TvModalOverlay.NONE || showChaptersStrip || controlsVisible,
        onBack = ::handleBackAction
    )

    fun clampSeek(position: Long): Long {
        if (playerState.fileLength <= 0L) return position.coerceAtLeast(0L)
        val maxPosition = (playerState.fileLength - 1L).coerceAtLeast(0L)
        return position.coerceIn(0L, maxPosition)
    }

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

    LaunchedEffect(controlsVisible) {
        while (controlsVisible) {
            clockTick += 1
            delay(15_000L)
        }
    }

    val shouldPollDiagnostics = showPerformanceOverlay && controlsVisible && activeModal == TvModalOverlay.NONE
    LaunchedEffect(shouldPollDiagnostics) {
        mediaPlayer.setDiagnosticsEnabled(shouldPollDiagnostics)
    }
    DisposableEffect(Unit) {
        onDispose {
            mediaPlayer.setDiagnosticsEnabled(false)
        }
    }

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
        buildTvHeaderLabels(
            mediaName = mediaStorage.media.name,
            isSeries = mediaStorage.media.isSeries.toBoolean(),
            entry = currentEntry,
            embeddedTitle = playerState.mediaTitle,
            durationSeconds = playerState.fileLength,
            activeChapterTitle = activeChapterAt(sortedChapters, playerState.progress)?.title
        )
    }

    val displayedPosition = seekPreviewPosition ?: playerState.progress
    val remainingSeconds = (playerState.fileLength - displayedPosition).coerceAtLeast(0L)
    val currentClock = remember(clockTick, controlsVisible) { currentClockTimeString(0L) }
    val finishClock = remember(clockTick, controlsVisible, remainingSeconds, playerState.fileLength) {
        if (playerState.fileLength > 0L) currentClockTimeString(remainingSeconds) else ""
    }

    val playbackLabel = when (playbackStatus) {
        PlaybackStatus.Buffering -> "Buffering"
        PlaybackStatus.Seeking -> "Seeking"
        PlaybackStatus.Paused -> "Paused"
        PlaybackStatus.EOF -> "Finished"
        else -> ""
    }
    val statusLine = buildList {
        if (playbackLabel.isNotBlank()) add(playbackLabel)
        if (abs(playbackSpeed - 1.0f) > 0.01f) {
            add("${playbackSpeed}×".replace(".0×", "×"))
        }
        if (finishClock.isNotBlank()) add("Ends at $finishClock")
    }.joinToString(" · ")

    val hasActiveSettingsOverrides = abs(playbackSpeed - 1.0f) > 0.01f ||
        aspectMode != VideoAspectMode.FIT ||
        subtitleDelayMs != 0L

    val prevEpEnabled = previousEntry != null
    val prevChapEnabled = previousChapter != null
    val seekBackEnabled = playerState.progress > 0L
    val playPauseEnabled = playbackStatus !is PlaybackStatus.Idle
    val seekFwdEnabled = playerState.fileLength <= 0L || playerState.progress < playerState.fileLength - 1L
    val nextChapEnabled = nextChapter != null
    val nextEpEnabled = nextEntry != null

    // Ordered horizontal focus chain for the bottom transport strip
    val transportFocusItems = buildList {
        if (previousEntry != null || nextEntry != null) {
            add(prevEpFocusRequester to prevEpEnabled)
        }
        if (sortedChapters.isNotEmpty()) {
            add(prevChapterFocusRequester to prevChapEnabled)
        }
        add(seekBackFocusRequester to seekBackEnabled)
        add(playPauseFocusRequester to playPauseEnabled)
        add(seekForwardFocusRequester to seekFwdEnabled)
        if (sortedChapters.isNotEmpty()) {
            add(nextChapterFocusRequester to nextChapEnabled)
        }
        if (previousEntry != null || nextEntry != null) {
            add(nextEpFocusRequester to nextEpEnabled)
        }
    }

    // Ordered horizontal focus chain for the top-right tool pill
    val topToolFocusItems = buildList {
        if (mediaPlayer.capabilities.supportsDiagnostics) add(statsFocusRequester to true)
        if (hasSettings) add(settingsFocusRequester to true)
        if (hasTracks) add(tracksFocusRequester to true)
    }

    fun focusNeighbor(items: List<Pair<FocusRequester, Boolean>>, current: FocusRequester, direction: Int): (() -> Unit)? {
        val currentIdx = items.indexOfFirst { it.first === current }
        if (currentIdx < 0) return null
        var idx = currentIdx + direction
        while (idx in items.indices) {
            val (requester, enabled) = items[idx]
            if (enabled) {
                return { runCatching { requester.requestFocus() } }
            }
            idx += direction
        }
        return null
    }

    val openChaptersAction: (() -> Unit)? = if (sortedChapters.isNotEmpty()) {
        {
            bumpControlsTimer()
            showChaptersStrip = true
        }
    } else null

    fun retainVisual(id: String): Boolean = !controlsVisible && lastFocusedId == id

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
                        val shouldPlay = playbackStatus is PlaybackStatus.Paused || playbackStatus is PlaybackStatus.EOF
                        mediaPlayer.setPlaying(shouldPlay)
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
                            // Keep comfortable quick-jump to Tracks (or top tools) on D-pad Up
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
                        if (hasTracks) {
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
            TvSeekPreviewOverlay(
                visible = true,
                delta = seekDelta,
                targetPosition = seekPreviewPosition ?: playerState.progress,
                chapterTitle = activeChapterAt(sortedChapters, seekPreviewPosition ?: playerState.progress)?.title,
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
            Box(Modifier.fillMaxSize()) {
                // Top gradient scrim
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(114.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0f to Color.Black.copy(alpha = 0.78f),
                                    0.6f to Color.Black.copy(alpha = 0.32f),
                                    1f to Color.Transparent
                                )
                            )
                        )
                )

                // Bottom gradient scrim
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(if (showChaptersStrip) 186.dp else 166.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0f to Color.Transparent,
                                    0.4f to Color.Black.copy(alpha = 0.44f),
                                    1f to Color.Black.copy(alpha = 0.88f)
                                )
                            )
                        )
                )

                // Top header: Title on left, floating Styx tool pill (Stats | Settings | Tracks) on top-right
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = CircleShape,
                        color = darkScheme.surfaceContainerLow.copy(alpha = 0.62f),
                        border = BorderStroke(1.dp, darkScheme.outlineVariant.copy(alpha = 0.25f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null,
                                tint = darkScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!displaySubtitle.isNullOrBlank()) {
                            Text(
                                text = displaySubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (hasTopTools) {
                        Surface(
                            shape = CircleShape,
                            color = darkScheme.surfaceContainerLow.copy(alpha = 0.64f),
                            border = BorderStroke(1.dp, darkScheme.outlineVariant.copy(alpha = 0.26f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (mediaPlayer.capabilities.supportsDiagnostics) {
                                    TvHudActionButton(
                                        icon = Icons.Default.Equalizer,
                                        label = "Stats",
                                        highlighted = showPerformanceOverlay,
                                        retainFocusVisual = retainVisual("stats"),
                                        focusRequester = statsFocusRequester,
                                        onMoveDown = { runCatching { seekBarFocusRequester.requestFocus() } },
                                        onMoveLeft = focusNeighbor(topToolFocusItems, statsFocusRequester, -1),
                                        onMoveRight = focusNeighbor(topToolFocusItems, statsFocusRequester, 1),
                                        onFocused = {
                                            lastFocusedId = "stats"
                                            bumpControlsTimer()
                                        },
                                        onClick = {
                                            bumpControlsTimer()
                                            val nextVal = !showPerformanceOverlay
                                            showPerformanceOverlay = nextVal
                                            settings["player-performance-overlay"] = nextVal
                                        }
                                    )
                                }

                                if (hasSettings) {
                                    TvHudActionButton(
                                        icon = Icons.Default.Tune,
                                        label = "Settings",
                                        highlighted = hasActiveSettingsOverrides,
                                        retainFocusVisual = retainVisual("settings"),
                                        focusRequester = settingsFocusRequester,
                                        onMoveDown = { runCatching { seekBarFocusRequester.requestFocus() } },
                                        onMoveLeft = focusNeighbor(topToolFocusItems, settingsFocusRequester, -1),
                                        onMoveRight = focusNeighbor(topToolFocusItems, settingsFocusRequester, 1),
                                        onFocused = {
                                            lastFocusedId = "settings"
                                            bumpControlsTimer()
                                        },
                                        onClick = {
                                            bumpControlsTimer()
                                            activeModal = TvModalOverlay.SETTINGS
                                        }
                                    )
                                }

                                if (hasTracks) {
                                    TvHudActionButton(
                                        icon = Icons.Default.Subtitles,
                                        label = "Tracks",
                                        retainFocusVisual = retainVisual("tracks"),
                                        focusRequester = tracksFocusRequester,
                                        onMoveDown = { runCatching { seekBarFocusRequester.requestFocus() } },
                                        onMoveLeft = focusNeighbor(topToolFocusItems, tracksFocusRequester, -1),
                                        onMoveRight = focusNeighbor(topToolFocusItems, tracksFocusRequester, 1),
                                        onFocused = {
                                            lastFocusedId = "tracks"
                                            bumpControlsTimer()
                                        },
                                        onClick = {
                                            bumpControlsTimer()
                                            activeModal = TvModalOverlay.TRACKS
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Performance Overlay (auto-hides with HUD)
                if (showPerformanceOverlay) {
                    PlayerPerformanceOverlay(
                        diagnostics = diagnostics,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 28.dp, end = 28.dp, top = 76.dp)
                    )
                }

                // Bottom area: either Chapters strip (D-pad Down) or lean seekbar + transport + clock
                if (showChaptersStrip && sortedChapters.isNotEmpty()) {
                    TvChaptersStrip(
                        chapters = sortedChapters,
                        currentPositionSeconds = playerState.progress,
                        onSelectChapter = { chapter ->
                            mediaPlayer.seek(clampSeek(chapter.time.toLong()))
                            showChaptersStrip = false
                            bumpControlsTimer()
                            requestFocusSafe(playPauseFocusRequester)
                        },
                        onMoveUp = {
                            showChaptersStrip = false
                            bumpControlsTimer()
                            requestFocusSafe(playPauseFocusRequester)
                        },
                        onFocused = ::bumpControlsTimer,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 28.dp, vertical = 20.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = 28.dp, end = 28.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TvPlayerSeekBar(
                            progress = playerState.progress,
                            cacheEnd = playerState.cacheEnd,
                            duration = playerState.fileLength,
                            chapters = sortedChapters,
                            previewPosition = seekPreviewPosition,
                            focusRequester = seekBarFocusRequester,
                            retainFocusVisual = retainVisual("seekbar"),
                            onMoveUp = defaultTopToolFocus?.let { target ->
                                { runCatching { target.requestFocus() } }
                            },
                            onMoveDown = { requestFocusSafe(playPauseFocusRequester) },
                            onFocused = {
                                seekBarFocused = true
                                lastFocusedId = "seekbar"
                                bumpControlsTimer()
                            },
                            onFocusLost = { seekBarFocused = false },
                            onSeekBackward = { queueSeek(-1) },
                            onSeekForward = { queueSeek(1) },
                            onConfirmSeek = {
                                seekPreviewPosition?.let { target ->
                                    mediaPlayer.seek(target)
                                    resetSeekPreview()
                                }
                                bumpControlsTimer()
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (previousEntry != null || nextEntry != null) {
                                TvHudActionButton(
                                    icon = Icons.Default.SkipPrevious,
                                    label = "Prev Ep",
                                    enabled = prevEpEnabled,
                                    retainFocusVisual = retainVisual("prevEp"),
                                    focusRequester = prevEpFocusRequester,
                                    onMoveUp = { runCatching { seekBarFocusRequester.requestFocus() } },
                                    onMoveDown = openChaptersAction,
                                    onMoveLeft = focusNeighbor(transportFocusItems, prevEpFocusRequester, -1),
                                    onMoveRight = focusNeighbor(transportFocusItems, prevEpFocusRequester, 1),
                                    onFocused = {
                                        lastFocusedId = "prevEp"
                                        bumpControlsTimer()
                                    },
                                    onClick = {
                                        previousEntry?.let {
                                            bumpControlsTimer()
                                            mediaPlayer.playEntry(it, scope)
                                        }
                                    }
                                )
                            }

                            if (sortedChapters.isNotEmpty()) {
                                TvHudActionButton(
                                    icon = Icons.Default.FastRewind,
                                    label = "Prev Chapter",
                                    enabled = prevChapEnabled,
                                    retainFocusVisual = retainVisual("prevChap"),
                                    focusRequester = prevChapterFocusRequester,
                                    onMoveUp = { runCatching { seekBarFocusRequester.requestFocus() } },
                                    onMoveDown = openChaptersAction,
                                    onMoveLeft = focusNeighbor(transportFocusItems, prevChapterFocusRequester, -1),
                                    onMoveRight = focusNeighbor(transportFocusItems, prevChapterFocusRequester, 1),
                                    onFocused = {
                                        lastFocusedId = "prevChap"
                                        bumpControlsTimer()
                                    },
                                    onClick = {
                                        previousChapter?.let {
                                            bumpControlsTimer()
                                            mediaPlayer.seek(clampSeek(it.time.toLong()))
                                        }
                                    }
                                )
                            }

                            TvHudActionButton(
                                icon = Icons.Default.Replay5,
                                label = "-5s",
                                enabled = seekBackEnabled,
                                retainFocusVisual = retainVisual("seekBack"),
                                focusRequester = seekBackFocusRequester,
                                onMoveUp = { runCatching { seekBarFocusRequester.requestFocus() } },
                                onMoveDown = openChaptersAction,
                                onMoveLeft = focusNeighbor(transportFocusItems, seekBackFocusRequester, -1),
                                onMoveRight = focusNeighbor(transportFocusItems, seekBackFocusRequester, 1),
                                onFocused = {
                                    lastFocusedId = "seekBack"
                                    bumpControlsTimer()
                                },
                                onClick = {
                                    bumpControlsTimer()
                                    mediaPlayer.seek(clampSeek(playerState.progress - 5L))
                                }
                            )

                            val isPausedOrEnded = playbackStatus is PlaybackStatus.Paused || playbackStatus is PlaybackStatus.EOF
                            TvHudActionButton(
                                icon = if (isPausedOrEnded) Icons.Default.PlayArrow else Icons.Default.Pause,
                                label = if (isPausedOrEnded) "Play" else "Pause",
                                enabled = playPauseEnabled,
                                isPrimary = true,
                                loading = playbackStatus is PlaybackStatus.Buffering || playbackStatus is PlaybackStatus.Seeking,
                                retainFocusVisual = retainVisual("playPause"),
                                focusRequester = playPauseFocusRequester,
                                onMoveUp = { runCatching { seekBarFocusRequester.requestFocus() } },
                                onMoveDown = openChaptersAction,
                                onMoveLeft = focusNeighbor(transportFocusItems, playPauseFocusRequester, -1),
                                onMoveRight = focusNeighbor(transportFocusItems, playPauseFocusRequester, 1),
                                onFocused = {
                                    lastFocusedId = "playPause"
                                    bumpControlsTimer()
                                },
                                onClick = {
                                    bumpControlsTimer()
                                    mediaPlayer.setPlaying(isPausedOrEnded)
                                }
                            )

                            TvHudActionButton(
                                icon = Icons.Default.Forward10,
                                label = "+10s",
                                enabled = seekFwdEnabled,
                                retainFocusVisual = retainVisual("seekFwd"),
                                focusRequester = seekForwardFocusRequester,
                                onMoveUp = { runCatching { seekBarFocusRequester.requestFocus() } },
                                onMoveDown = openChaptersAction,
                                onMoveLeft = focusNeighbor(transportFocusItems, seekForwardFocusRequester, -1),
                                onMoveRight = focusNeighbor(transportFocusItems, seekForwardFocusRequester, 1),
                                onFocused = {
                                    lastFocusedId = "seekFwd"
                                    bumpControlsTimer()
                                },
                                onClick = {
                                    bumpControlsTimer()
                                    mediaPlayer.seek(clampSeek(playerState.progress + 10L))
                                }
                            )

                            if (sortedChapters.isNotEmpty()) {
                                TvHudActionButton(
                                    icon = Icons.Default.FastForward,
                                    label = "Next Chapter",
                                    enabled = nextChapEnabled,
                                    retainFocusVisual = retainVisual("nextChap"),
                                    focusRequester = nextChapterFocusRequester,
                                    onMoveUp = { runCatching { seekBarFocusRequester.requestFocus() } },
                                    onMoveDown = openChaptersAction,
                                    onMoveLeft = focusNeighbor(transportFocusItems, nextChapterFocusRequester, -1),
                                    onMoveRight = focusNeighbor(transportFocusItems, nextChapterFocusRequester, 1),
                                    onFocused = {
                                        lastFocusedId = "nextChap"
                                        bumpControlsTimer()
                                    },
                                    onClick = {
                                        nextChapter?.let {
                                            bumpControlsTimer()
                                            mediaPlayer.seek(clampSeek(it.time.toLong()))
                                        }
                                    }
                                )
                            }

                            if (previousEntry != null || nextEntry != null) {
                                TvHudActionButton(
                                    icon = Icons.Default.SkipNext,
                                    label = "Next Ep",
                                    enabled = nextEpEnabled,
                                    retainFocusVisual = retainVisual("nextEp"),
                                    focusRequester = nextEpFocusRequester,
                                    onMoveUp = { runCatching { seekBarFocusRequester.requestFocus() } },
                                    onMoveDown = openChaptersAction,
                                    onMoveLeft = focusNeighbor(transportFocusItems, nextEpFocusRequester, -1),
                                    onMoveRight = focusNeighbor(transportFocusItems, nextEpFocusRequester, 1),
                                    onFocused = {
                                        lastFocusedId = "nextEp"
                                        bumpControlsTimer()
                                    },
                                    onClick = {
                                        nextEntry?.let {
                                            bumpControlsTimer()
                                            mediaPlayer.playEntry(it, scope)
                                        }
                                    }
                                )
                            }

                            Spacer(Modifier.weight(1f))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (statusLine.isNotBlank()) {
                                    Text(
                                        text = statusLine,
                                        style = TextStyle(
                                            fontSize = 12.sp,
                                            color = Color.White.copy(alpha = 0.72f),
                                            fontFeatureSettings = "tnum"
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (currentClock.isNotBlank()) {
                                    Text(
                                        text = currentClock,
                                        style = TextStyle(
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color.White.copy(alpha = 0.88f),
                                            fontFeatureSettings = "tnum"
                                        )
                                    )
                                }
                            }
                        }

                        if (sortedChapters.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Chapters available below",
                                    tint = Color.White.copy(alpha = 0.55f),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        when (activeModal) {
            TvModalOverlay.TRACKS -> {
                TvTrackSelectionOverlay(
                    audioTracks = audioTracks,
                    subtitleTracks = subtitleTracks,
                    mediaPlayer = mediaPlayer,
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
                        settings["player-performance-overlay"] = enabled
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

private fun buildTvHeaderLabels(
    mediaName: String,
    isSeries: Boolean,
    entry: MediaEntry?,
    embeddedTitle: String,
    durationSeconds: Long,
    activeChapterTitle: String?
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
        } else if (!activeChapterTitle.isNullOrBlank()) {
            add(activeChapterTitle)
        }
        if (durationSeconds > 0L) {
            add(durationSeconds.secondsDurationString())
        }
    }

    return primaryTitle to subtitleParts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
