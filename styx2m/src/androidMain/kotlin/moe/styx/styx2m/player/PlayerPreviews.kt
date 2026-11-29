package moe.styx.styx2m.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.common.extension.containsAny
import moe.styx.styx2m.components.player.PlayerPerformanceOverlay
import moe.styx.styx2m.components.player.SegmentedSeekBar
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.secondsDurationString
import moe.styx.styx2m.player.touch.AudioSubtitlesSheetContent
import moe.styx.styx2m.player.touch.ChaptersSheetContent
import moe.styx.styx2m.player.touch.PlaybackSettingsSheetContent
import moe.styx.styx2m.player.touch.SeekFeedbackState
import moe.styx.styx2m.player.touch.SwipeGestureType
import moe.styx.styx2m.player.touch.SwipeIndicatorState
import moe.styx.styx2m.player.touch.TouchPlayerOverlay
import moe.styx.styx2m.player.touch.TouchPlayerUiState

private val PreviewChapters = listOf(
    Chapter("Prologue", 0f),
    Chapter("Opening", 62f),
    Chapter("Part A", 152f),
    Chapter("Part B", 710f),
    Chapter("Ending", 1295f),
    Chapter("Next Episode Preview", 1385f)
)

private val PreviewTracks = listOf(
    PlayerTrack(1, PlayerTrackType.AUDIO, title = "Original", language = "jpn", isDefault = true, isSelected = true, codec = "flac", channels = 2),
    PlayerTrack(2, PlayerTrackType.AUDIO, title = "German Dub", language = "deu", codec = "dts", channels = 6),
    PlayerTrack(3, PlayerTrackType.AUDIO, title = "English Dub", language = "eng", codec = "aac", channels = 2),
    PlayerTrack(10, PlayerTrackType.SUBTITLE, title = "Full Subtitles", language = "eng", isDefault = true, isSelected = true, codec = "ass"),
    PlayerTrack(11, PlayerTrackType.SUBTITLE, title = "Signs & Songs", language = "eng", isForced = true, codec = "ass"),
    PlayerTrack(12, PlayerTrackType.SUBTITLE, title = "German", language = "deu", codec = "pgs")
)

private val PreviewDiagnostics = PlayerDiagnostics(
    video = VideoDiagnostics(
        codec = "HEVC",
        resolution = "3840x2160",
        fps = "23.98",
        bitrate = "42.6 Mbps",
        decoder = "mediacodec",
        vo = "mediacodec",
        aspect = "16:9"
    ),
    audio = AudioDiagnostics(
        codec = "DTS",
        sampleRate = "48.0 kHz",
        channels = "5.1(side)",
        bitrate = "3516 kbps"
    ),
    color = ColorDiagnostics(
        pixelFormat = "mediacodec",
        matrix = "bt.2020-ncl",
        primaries = "bt.2020",
        transfer = "pq"
    ),
    hdr = HdrDiagnostics(
        maxLuma = "1000 cd/m²",
        minLuma = "0.0001 cd/m²",
        maxCll = "983 cd/m²",
        maxFall = "308 cd/m²"
    ),
    performance = PerformanceDiagnostics(
        renderFps = "23.98",
        displayFps = "23.98",
        avSync = "0ms",
        droppedFrames = "0"
    ),
    buffer = BufferDiagnostics(
        duration = "12.4s",
        cacheUsed = "48.2 MB",
        cacheLimit = "50.0 MB",
        speed = "7.4 MB/s"
    ),
    app = AppDiagnostics(
        player = "MPV (mediacodec)",
        source = "Stream",
        memory = "284.6 MB"
    )
)

@Composable
private fun PreviewTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkScheme,
        shapes = AppShapes,
        content = content
    )
}

@Composable
private fun MockVideoBackdrop(
    portraitLetterbox: Boolean = false,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val frameModifier = if (portraitLetterbox) {
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .align(Alignment.Center)
        } else {
            Modifier.fillMaxSize()
        }
        Box(
            modifier = frameModifier.background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF14212B),
                        Color(0xFF223442),
                        Color(0xFF1B2430),
                        Color(0xFF0E141B)
                    )
                )
            )
        )
        content()
    }
}

@Preview(name = "Touch Phone Landscape", widthDp = 844, heightDp = 390, showBackground = true)
@Composable
fun TouchPlayerLandscapePreview() {
    PreviewTheme {
        MockVideoBackdrop {
            TouchPlayerOverlay(
                state = TouchPlayerUiState(
                    title = "Frieren: Beyond Journey's End",
                    subtitle = "Ep 04 · The Land Where Souls Rest · 23:40",
                    playbackStatus = PlaybackStatus.Playing,
                    progressSeconds = 494L,
                    durationSeconds = 1420L,
                    cacheEndSeconds = 780L,
                    chapters = PreviewChapters,
                    hasTracks = true,
                    hasPrevious = true,
                    hasNext = true,
                    controlsVisible = true,
                    currentClock = "22:17",
                    finishClock = "22:32"
                ),
                onBack = {},
                onOpenSettings = {},
                onOpenTracks = {},
                onToggleRotationLock = {},
                onToggleScreenLock = {},
                onPlayPause = {},
                onPreviousEpisode = {},
                onNextEpisode = {},
                onScrubStart = {},
                onScrubChange = {},
                onScrubFinish = {},
                onToggleRemainingTime = {},
                onOpenChapters = {}
            )
        }
    }
}

@Preview(name = "Touch Phone Portrait", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
fun TouchPlayerPortraitPreview() {
    PreviewTheme {
        MockVideoBackdrop(portraitLetterbox = true) {
            TouchPlayerOverlay(
                state = TouchPlayerUiState(
                    title = "The Laid-Off Cheat-Granting Mage Enjoys a Second Lease on Life",
                    subtitle = "Ep 07 · 23:40",
                    playbackStatus = PlaybackStatus.Playing,
                    progressSeconds = 494L,
                    durationSeconds = 1420L,
                    cacheEndSeconds = 680L,
                    chapters = PreviewChapters,
                    hasTracks = true,
                    hasPrevious = true,
                    hasNext = true,
                    controlsVisible = true,
                    isRotationLocked = true,
                    currentClock = "22:17",
                    finishClock = "22:32"
                ),
                onBack = {},
                onOpenSettings = {},
                onOpenTracks = {},
                onToggleRotationLock = {},
                onToggleScreenLock = {},
                onPlayPause = {},
                onPreviousEpisode = {},
                onNextEpisode = {},
                onScrubStart = {},
                onScrubChange = {},
                onScrubFinish = {},
                onToggleRemainingTime = {},
                onOpenChapters = {}
            )
        }
    }
}

@Preview(name = "Touch Landscape + Performance Overlay", widthDp = 844, heightDp = 390, showBackground = true)
@Composable
fun TouchPlayerPerformanceOverlayPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            TouchPlayerOverlay(
                state = TouchPlayerUiState(
                    title = "Frieren: Beyond Journey's End",
                    subtitle = "Ep 04 · The Land Where Souls Rest · 23:40",
                    playbackStatus = PlaybackStatus.Playing,
                    progressSeconds = 494L,
                    durationSeconds = 1420L,
                    cacheEndSeconds = 780L,
                    chapters = PreviewChapters,
                    hasTracks = true,
                    hasPrevious = true,
                    hasNext = true,
                    controlsVisible = true,
                    showPerformanceOverlay = true,
                    diagnostics = PreviewDiagnostics,
                    currentClock = "22:17",
                    finishClock = "22:32"
                ),
                onBack = {},
                onOpenSettings = {},
                onOpenTracks = {},
                onToggleRotationLock = {},
                onToggleScreenLock = {},
                onPlayPause = {},
                onPreviousEpisode = {},
                onNextEpisode = {},
                onScrubStart = {},
                onScrubChange = {},
                onScrubFinish = {},
                onToggleRemainingTime = {},
                onOpenChapters = {}
            )
        }
    }
}

@Preview(name = "Touch Gestures & Scrubbing", widthDp = 844, heightDp = 390, showBackground = true)
@Composable
fun TouchPlayerGesturesPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            TouchPlayerOverlay(
                state = TouchPlayerUiState(
                    title = "Frieren: Beyond Journey's End",
                    subtitle = "Ep 04 · 23:40",
                    playbackStatus = PlaybackStatus.Playing,
                    progressSeconds = 494L,
                    durationSeconds = 1420L,
                    cacheEndSeconds = 780L,
                    chapters = PreviewChapters,
                    hasTracks = true,
                    hasPrevious = true,
                    hasNext = true,
                    controlsVisible = true,
                    scrubPositionSeconds = 105L,
                    isSpeedBoostActive = true,
                    seekFeedback = SeekFeedbackState(deltaSeconds = 20L, isForward = true),
                    swipeIndicator = SwipeIndicatorState(SwipeGestureType.BRIGHTNESS, 0.72f),
                    currentClock = "22:17",
                    finishClock = "22:39"
                ),
                onBack = {},
                onOpenSettings = {},
                onOpenTracks = {},
                onToggleRotationLock = {},
                onToggleScreenLock = {},
                onPlayPause = {},
                onPreviousEpisode = {},
                onNextEpisode = {},
                onScrubStart = {},
                onScrubChange = {},
                onScrubFinish = {},
                onToggleRemainingTime = {},
                onOpenChapters = {}
            )
        }
    }
}

@Preview(name = "Audio & Subtitles Sheet (Wide)", widthDp = 760, heightDp = 420, showBackground = true)
@Composable
fun AudioSubtitlesSheetWidePreview() {
    PreviewTheme {
        Surface(color = darkScheme.surfaceContainerLow, shape = AppShapes.extraLarge) {
            AudioSubtitlesSheetContent(
                audioTracks = PreviewTracks.filter { it.type == PlayerTrackType.AUDIO },
                subtitleTracks = PreviewTracks.filter { it.type == PlayerTrackType.SUBTITLE },
                onSelectAudio = {},
                onSelectSubtitle = {},
                onDismiss = {}
            )
        }
    }
}

@Preview(name = "Playback Settings Sheet", widthDp = 420, heightDp = 460, showBackground = true)
@Composable
fun PlaybackSettingsSheetPreview() {
    PreviewTheme {
        Surface(color = darkScheme.surfaceContainerLow, shape = AppShapes.extraLarge) {
            PlaybackSettingsSheetContent(
                capabilities = PlayerBackendCapabilities(
                    supportsPlaybackSpeed = true,
                    supportsAspectMode = true,
                    supportsSubtitleDelay = true,
                    supportsDiagnostics = true
                ),
                performanceOverlayEnabled = true,
                playbackSpeed = 1.25f,
                aspectMode = VideoAspectMode.FIT,
                subtitleDelayMs = 200L,
                onPerformanceOverlayChange = {},
                onPlaybackSpeedChange = {},
                onAspectModeChange = {},
                onSubtitleDelayChange = {},
                onDismiss = {}
            )
        }
    }
}

@Preview(name = "Chapters Sheet", widthDp = 420, heightDp = 420, showBackground = true)
@Composable
fun ChaptersSheetPreview() {
    PreviewTheme {
        Surface(color = darkScheme.surfaceContainerLow, shape = AppShapes.extraLarge) {
            ChaptersSheetContent(
                chapters = PreviewChapters,
                currentPositionSeconds = 494L,
                onSelectChapter = {},
                onDismiss = {}
            )
        }
    }
}

@Preview(name = "Performance Overlay Standalone", widthDp = 700, heightDp = 240, showBackground = true)
@Composable
fun PerformanceOverlayStandalonePreview() {
    PreviewTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF14212B))
                .padding(16.dp)
        ) {
            PlayerPerformanceOverlay(diagnostics = PreviewDiagnostics)
        }
    }
}

@Preview(name = "TV Draft — Lean HUD (Play Focused)", widthDp = 960, heightDp = 540, showBackground = true)
@Composable
fun TvDraftLeanHudPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            TvDraftOverlay(
                focusedIndex = 3,
                showPerformanceOverlay = false,
                showChaptersDrawer = false,
                seekFocused = false
            )
        }
    }
}

@Preview(name = "TV Draft — Stats + Seekbar Focused", widthDp = 960, heightDp = 540, showBackground = true)
@Composable
fun TvDraftStatsAndSeekPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            TvDraftOverlay(
                focusedIndex = -1,
                showPerformanceOverlay = true,
                showChaptersDrawer = false,
                seekFocused = true
            )
        }
    }
}

@Preview(name = "TV Draft — D-pad Down Chapters Strip", widthDp = 960, heightDp = 540, showBackground = true)
@Composable
fun TvDraftChaptersStripPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            TvDraftOverlay(
                focusedIndex = -1,
                showPerformanceOverlay = false,
                showChaptersDrawer = true,
                seekFocused = false
            )
        }
    }
}

private data class TvDraftAction(
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val isPrimary: Boolean = false,
    val highlighted: Boolean = false
)

@Composable
private fun TvDraftOverlay(
    focusedIndex: Int,
    showPerformanceOverlay: Boolean,
    showChaptersDrawer: Boolean,
    seekFocused: Boolean
) {
    val leftActions = listOf(
        TvDraftAction(Icons.Default.SkipPrevious, "Prev Ep"),
        TvDraftAction(Icons.Default.FastRewind, "Prev Chapter"),
        TvDraftAction(Icons.Default.Replay5, "-5s"),
        TvDraftAction(Icons.Default.PlayArrow, "Play", isPrimary = true),
        TvDraftAction(Icons.Default.Forward10, "+10s"),
        TvDraftAction(Icons.Default.FastForward, "Next Chapter"),
        TvDraftAction(Icons.Default.SkipNext, "Next Ep", enabled = false)
    )
    val rightActions = listOf(
        TvDraftAction(Icons.Default.Equalizer, "Stats", highlighted = showPerformanceOverlay),
        TvDraftAction(Icons.Default.Tune, "Settings"),
        TvDraftAction(Icons.Default.Subtitles, "Tracks")
    )

    Box(Modifier.fillMaxSize()) {
        // Top subtle scrim
        Box(
            Modifier
                .fillMaxWidth()
                .height(110.dp)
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

        // Bottom scrim
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (showChaptersDrawer) 180.dp else 160.dp)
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

        // Clean top header: title on left, tool pill (Stats | Settings | Tracks) on top-right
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
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = darkScheme.onSurface, modifier = Modifier.size(18.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "The Laid-Off Cheat-Granting Mage Enjoys a Second Lease on Life",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Ep 08 · Part B · 23:40",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
                    rightActions.forEachIndexed { rIdx, action ->
                        val isFocused = (leftActions.size + rIdx) == focusedIndex
                        TvDraftButton(action = action, focused = isFocused, compact = true)
                    }
                }
            }
        }

        if (showPerformanceOverlay) {
            PlayerPerformanceOverlay(
                diagnostics = PreviewDiagnostics,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 28.dp, top = 76.dp)
            )
        }

        if (showChaptersDrawer) {
            // D-pad Down Chapters Strip
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Chapters", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PreviewChapters.take(5).forEachIndexed { idx, ch ->
                        val isFocused = idx == 2
                        val isSpecial = ch.title.containsAny("op", "opening", "ed", "ending")
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = AppShapes.large,
                            color = if (isFocused) {
                                darkScheme.primaryContainer.copy(alpha = 0.24f)
                            } else {
                                darkScheme.surfaceContainerLow.copy(alpha = 0.76f)
                            },
                            border = BorderStroke(
                                width = if (isFocused) 1.5.dp else 1.dp,
                                color = if (isFocused) darkScheme.primary else darkScheme.outlineVariant.copy(alpha = 0.28f)
                            )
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
                                        text = ch.time.toLong().secondsDurationString(),
                                        style = TextStyle(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isFocused) darkScheme.primary else darkScheme.onSurfaceVariant,
                                            fontFeatureSettings = "tnum"
                                        )
                                    )
                                    if (isSpecial) {
                                        Surface(
                                            color = darkScheme.secondary.copy(alpha = 0.22f),
                                            shape = AppShapes.small
                                        ) {
                                            Text(
                                                "OP/ED",
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                style = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = darkScheme.secondary)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = ch.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isFocused) Color.White else darkScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Lean bottom seekbar + single unified control bar
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 28.dp, end = 28.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (seekFocused) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = darkScheme.surfaceContainerLow.copy(alpha = 0.9f),
                            border = BorderStroke(1.dp, darkScheme.primary.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = "+00:30 · 17:12 · Part B",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = TextStyle(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = darkScheme.primary,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }
                }

                // Row 1: Inline time + SegmentedSeekBar + remaining time
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (seekFocused) "17:12" else "16:42",
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (seekFocused) darkScheme.primary else Color.White.copy(alpha = 0.92f),
                            fontFeatureSettings = "tnum"
                        )
                    )
                    SegmentedSeekBar(
                        progressSeconds = 1002L,
                        durationSeconds = 1420L,
                        cacheEndSeconds = 1180L,
                        chapters = PreviewChapters,
                        previewSeconds = if (seekFocused) 1032L else null,
                        interactive = false,
                        modifier = Modifier.weight(1f),
                        trackHeight = if (seekFocused) 6.dp else 4.dp,
                        activeTrackHeight = 6.dp,
                        segmentGap = 3.dp,
                        touchHeight = 22.dp,
                        playedColor = darkScheme.primary,
                        thumbColor = if (seekFocused) darkScheme.primary else Color.White
                    )
                    Text(
                        text = "-06:58",
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.92f),
                            fontFeatureSettings = "tnum"
                        )
                    )
                }

                // Row 2: Transport controls on left, status + wall clock on right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    leftActions.forEachIndexed { idx, action ->
                        val isFocused = idx == focusedIndex
                        TvDraftButton(action = action, focused = isFocused)
                    }

                    Spacer(Modifier.weight(1f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Paused · Ends at 22:24",
                            style = TextStyle(
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.72f),
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "22:17",
                            style = TextStyle(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.88f),
                                fontFeatureSettings = "tnum"
                            )
                        )
                    }
                }

                // Subtle D-pad Down hint for chapters
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TvDraftButton(
    action: TvDraftAction,
    focused: Boolean,
    compact: Boolean = false
) {
    val shape = if (action.isPrimary && !focused) RoundedCornerShape(14.dp) else CircleShape
    val bgColor = when {
        focused -> darkScheme.primaryContainer
        action.isPrimary -> darkScheme.surfaceContainerHigh.copy(alpha = 0.85f)
        compact -> Color.Transparent
        else -> Color.Transparent
    }
    val contentColor = when {
        !action.enabled -> Color.White.copy(alpha = 0.28f)
        focused -> darkScheme.onPrimaryContainer
        action.highlighted -> darkScheme.primary
        else -> Color.White.copy(alpha = 0.90f)
    }

    Surface(
        shape = shape,
        color = bgColor,
        border = if (focused) BorderStroke(1.5.dp, darkScheme.primary) else null
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (focused) 12.dp else if (action.isPrimary) 10.dp else 8.dp,
                vertical = if (action.isPrimary) 8.dp else 7.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = action.label,
                tint = contentColor,
                modifier = Modifier.size(if (action.isPrimary) 22.dp else 20.dp)
            )
            if (focused) {
                Text(
                    text = action.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor
                )
            }
        }
    }
}
