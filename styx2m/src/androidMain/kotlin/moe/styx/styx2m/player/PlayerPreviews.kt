package moe.styx.styx2m.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.styx2m.components.player.PlayerPerformanceOverlay
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.player.touch.*
import moe.styx.styx2m.player.tv.*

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
    render = RenderDiagnostics(
        surface = "1920x1080",
        display = "3840x2160",
        deband = "Auto · On (2×)",
        shader = "ArtCNN C4F16 (3.4ms)"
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

@Composable
private fun PreviewTouchPlayerOverlay(state: TouchPlayerUiState) {
    TouchPlayerOverlay(
        state = state,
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

@Composable
private fun PreviewTvHud(
    previewFocusedId: String? = null,
    showPerformanceOverlay: Boolean = false,
    showChaptersStrip: Boolean = false,
    previewPositionSeconds: Long? = null,
    previewFocusedChapterIndex: Int? = null
) {
    val topTools = listOf(
        TvHudActionSpec("stats", Icons.Default.Equalizer, "Stats", highlighted = showPerformanceOverlay),
        TvHudActionSpec("settings", Icons.Default.Tune, "Settings"),
        TvHudActionSpec("tracks", Icons.Default.Subtitles, "Tracks")
    )
    val transport = listOf(
        TvHudActionSpec("prevEp", Icons.Default.SkipPrevious, "Prev Ep"),
        TvHudActionSpec("prevChap", Icons.Default.FastRewind, "Prev Chapter"),
        TvHudActionSpec("seekBack", Icons.Default.Replay5, "-5s"),
        TvHudActionSpec("playPause", Icons.Default.PlayArrow, "Play", isPrimary = true),
        TvHudActionSpec("seekFwd", Icons.Default.Forward10, "+10s"),
        TvHudActionSpec("nextChap", Icons.Default.FastForward, "Next Chapter"),
        TvHudActionSpec("nextEp", Icons.Default.SkipNext, "Next Ep", enabled = false)
    )
    TvPlayerHud(
        state = TvPlayerHudState(
            title = "The Laid-Off Cheat-Granting Mage Enjoys a Second Lease on Life",
            subtitle = "Ep 08 · Part B · 23:40",
            statusLine = "Paused · Ends at 22:24",
            currentClock = "22:17",
            progressSeconds = 1002L,
            durationSeconds = 1420L,
            cacheEndSeconds = 1180L,
            previewPositionSeconds = previewPositionSeconds,
            chapters = PreviewChapters,
            showPerformanceOverlay = showPerformanceOverlay,
            diagnostics = PreviewDiagnostics,
            showChaptersStrip = showChaptersStrip,
            previewFocusedId = previewFocusedId,
            previewFocusedChapterIndex = previewFocusedChapterIndex
        ),
        topToolActions = topTools,
        transportActions = transport
    )
}

@Preview(name = "Touch Phone Landscape", widthDp = 844, heightDp = 390, showBackground = true)
@Composable
fun TouchPlayerLandscapePreview() {
    PreviewTheme {
        MockVideoBackdrop {
            PreviewTouchPlayerOverlay(
                TouchPlayerUiState(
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
                )
            )
        }
    }
}

@Preview(name = "Touch Phone Portrait", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
fun TouchPlayerPortraitPreview() {
    PreviewTheme {
        MockVideoBackdrop(portraitLetterbox = true) {
            PreviewTouchPlayerOverlay(
                TouchPlayerUiState(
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
                )
            )
        }
    }
}

@Preview(name = "Touch Landscape + Performance Overlay", widthDp = 844, heightDp = 390, showBackground = true)
@Composable
fun TouchPlayerPerformanceOverlayPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            PreviewTouchPlayerOverlay(
                TouchPlayerUiState(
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
                )
            )
        }
    }
}

@Preview(name = "Touch Gestures & Scrubbing", widthDp = 844, heightDp = 390, showBackground = true)
@Composable
fun TouchPlayerGesturesPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            PreviewTouchPlayerOverlay(
                TouchPlayerUiState(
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
                    horizontalSeek = HorizontalSeekState(targetSeconds = 522L, deltaSeconds = 28L, chapterTitle = "Part A"),
                    currentClock = "22:17",
                    finishClock = "22:39"
                )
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
                    supportsDiagnostics = true,
                    supportsDeband = true,
                    supportsShaders = true
                ),
                performanceOverlayEnabled = true,
                playbackSpeed = 1.25f,
                aspectMode = VideoAspectMode.FIT,
                subtitleDelayMs = 200L,
                processingState = VideoProcessingState(
                    debandMode = DebandMode.AUTO,
                    shaderPreset = ShaderPreset.ARTCNN_C4F16,
                    effectiveBitDepth = 8
                ),
                onPerformanceOverlayChange = {},
                onPlaybackSpeedChange = {},
                onAspectModeChange = {},
                onSubtitleDelayChange = {},
                onDebandModeChange = {},
                onShaderPresetChange = {},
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

@Preview(name = "TV HUD — Play Focused", widthDp = 960, heightDp = 540, showBackground = true)
@Composable
fun TvHudPlayFocusedPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            PreviewTvHud(previewFocusedId = "playPause")
        }
    }
}

@Preview(name = "TV HUD — Stats + Seekbar Focused", widthDp = 960, heightDp = 540, showBackground = true)
@Composable
fun TvHudStatsAndSeekPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            PreviewTvHud(
                previewFocusedId = "seekbar",
                showPerformanceOverlay = true,
                previewPositionSeconds = 1032L
            )
        }
    }
}

@Preview(name = "TV HUD — D-pad Down Chapters Strip", widthDp = 960, heightDp = 540, showBackground = true)
@Composable
fun TvHudChaptersStripPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            PreviewTvHud(
                showChaptersStrip = true,
                previewFocusedChapterIndex = 2
            )
        }
    }
}

@Preview(name = "TV Overlay — Tracks", widthDp = 960, heightDp = 540, showBackground = true)
@Composable
fun TvTracksOverlayPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            TvTrackSelectionOverlay(
                audioTracks = PreviewTracks.filter { it.type == PlayerTrackType.AUDIO },
                subtitleTracks = PreviewTracks.filter { it.type == PlayerTrackType.SUBTITLE },
                onSelectAudio = {},
                onSelectSubtitle = {},
                onDismiss = {}
            )
        }
    }
}

@Preview(name = "TV Overlay — Settings", widthDp = 960, heightDp = 540, showBackground = true)
@Composable
fun TvSettingsOverlayPreview() {
    PreviewTheme {
        MockVideoBackdrop {
            TvPlaybackSettingsOverlay(
                capabilities = PlayerBackendCapabilities(
                    supportsPlaybackSpeed = true,
                    supportsAspectMode = true,
                    supportsSubtitleDelay = true,
                    supportsDiagnostics = true,
                    supportsDeband = true,
                    supportsShaders = true
                ),
                performanceOverlayEnabled = true,
                playbackSpeed = 1.25f,
                aspectMode = VideoAspectMode.FIT,
                subtitleDelayMs = 100L,
                processingState = VideoProcessingState(
                    debandMode = DebandMode.AUTO,
                    shaderPreset = ShaderPreset.ARTCNN_C4F16,
                    effectiveBitDepth = 8
                ),
                onPerformanceOverlayChange = {},
                onPlaybackSpeedChange = {},
                onAspectModeChange = {},
                onSubtitleDelayChange = {},
                onDebandModeChange = {},
                onShaderPresetChange = {},
                onDismiss = {}
            )
        }
    }
}
