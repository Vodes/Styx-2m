package moe.styx.styx2m.player.media3

import android.content.Context
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Debug
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.peerless2012.ass.media.kt.buildWithAssSupport
import io.github.peerless2012.ass.media.type.AssRenderType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.styx.common.data.MediaPreferences
import moe.styx.common.util.Log
import moe.styx.styx2m.player.AppDiagnostics
import moe.styx.styx2m.player.AudioDiagnostics
import moe.styx.styx2m.player.BufferDiagnostics
import moe.styx.styx2m.player.ColorDiagnostics
import moe.styx.styx2m.player.DisplayRefreshRateController
import moe.styx.styx2m.player.PerformanceDiagnostics
import moe.styx.styx2m.player.PlaybackSource
import moe.styx.styx2m.player.PlaybackStatus
import moe.styx.styx2m.player.PlayerBackendCapabilities
import moe.styx.styx2m.player.PlayerBackendId
import moe.styx.styx2m.player.PlayerBackendSink
import moe.styx.styx2m.player.PlayerBackendWithSurface
import moe.styx.styx2m.player.PlayerDiagnostics
import moe.styx.styx2m.player.PlayerTrack
import moe.styx.styx2m.player.PlayerTrackType
import moe.styx.styx2m.player.VideoAspectMode
import moe.styx.styx2m.player.VideoDiagnostics
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class Media3AndroidBackend(
    private val sink: PlayerBackendSink
) : PlayerBackendWithSurface {
    override val id = PlayerBackendId.MEDIA3
    override val capabilities = PlayerBackendCapabilities(
        supportsCacheEnd = false,
        supportsChapters = false,
        supportsAudioTrackSelection = true,
        supportsSubtitleTrackSelection = true,
        supportsLocalFiles = true,
        supportsHttpStreams = true,
        supportsPlaybackSpeed = true,
        supportsAspectMode = true,
        supportsSubtitleDelay = false,
        supportsDiagnostics = true
    )

    private var player: ExoPlayer? = null
    private var context: Context? = null
    private var playerViewRef: PlayerView? = null
    private var attachedSurfaceView: SurfaceView? = null
    private var refreshRateController: DisplayRefreshRateController? = null
    private var pendingLoad: Pair<PlaybackSource, Long>? = null
    private var progressJob: Job? = null
    private var metadataJob: Job? = null
    private var diagnosticsJob: Job? = null
    private var diagnosticsEnabled: Boolean = false
    private var currentAspectMode: VideoAspectMode = VideoAspectMode.FIT
    private var sourceLabel: String = "Stream"
    private var playbackStatus: PlaybackStatus = PlaybackStatus.Idle
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val trackRefsById = mutableMapOf<Int, TrackRef>()
    private var pendingAudioTrackId: Int? = null
    private var pendingSubtitleTrackId: Int? = null

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            refreshRateController?.attachSurface(holder.surface.takeIf { it.isValid })
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            refreshRateController?.attachSurface(null)
        }
    }

    override fun load(source: PlaybackSource, startAt: Long) {
        sourceLabel = when (source) {
            is PlaybackSource.LocalFile -> "Local"
            is PlaybackSource.RemoteUrl -> "Stream"
            is PlaybackSource.Unavailable -> "Unavailable"
        }
        val player = player
        if (player == null) {
            pendingLoad = source to startAt
            return
        }

        when (source) {
            is PlaybackSource.LocalFile -> loadUri(player, Uri.fromFile(File(source.path)), startAt, readLocalMetadataFallback = true)
            is PlaybackSource.RemoteUrl -> loadUri(player, Uri.parse(source.url), startAt, readLocalMetadataFallback = false)
            is PlaybackSource.Unavailable -> showMessage(source.message)
        }
    }

    override fun setPlaying(playing: Boolean) {
        val player = player ?: return
        if (playing) {
            player.play()
        } else {
            player.pause()
        }
    }

    override fun seek(position: Long) {
        val player = player ?: return
        updateStatus(PlaybackStatus.Seeking)
        player.seekTo(position.coerceAtLeast(0) * 1000)
    }

    override fun setAudioTrack(id: Int) {
        pendingAudioTrackId = id
        applyPendingTrackSelection()
    }

    override fun setSubtitleTrack(id: Int) {
        pendingSubtitleTrackId = id
        applyPendingTrackSelection()
    }

    override fun setPlaybackSpeed(speed: Float) {
        player?.setPlaybackSpeed(speed.coerceIn(0.25f, 4.0f))
    }

    @OptIn(UnstableApi::class)
    override fun setAspectMode(mode: VideoAspectMode) {
        currentAspectMode = mode
        playerViewRef?.resizeMode = mode.toMedia3ResizeMode()
    }

    override fun setDiagnosticsEnabled(enabled: Boolean) {
        diagnosticsEnabled = enabled
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        if (!enabled) return

        diagnosticsJob = scope.launch {
            while (isActive && diagnosticsEnabled) {
                player?.let { p ->
                    sink.onDiagnostics(collectMedia3Diagnostics(p))
                }
                delay(DIAGNOSTICS_POLL_MS)
            }
        }
    }

    override fun showMessage(message: String, durationMillis: Int) {
        Log.w("Media3") { message }
    }

    override fun release() {
        diagnosticsEnabled = false
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        progressJob?.cancel()
        progressJob = null
        metadataJob?.cancel()
        metadataJob = null
        attachedSurfaceView?.holder?.removeCallback(surfaceCallback)
        attachedSurfaceView = null
        playerViewRef = null
        refreshRateController?.release()
        refreshRateController = null
        runCatching {
            player?.removeListener(listener)
            player?.release()
        }.onFailure {
            sink.onError("Media3", "Failed to release Media3 backend.", it)
        }
        player = null
        context = null
        pendingLoad = null
        playbackStatus = PlaybackStatus.Idle
        trackRefsById.clear()
        pendingAudioTrackId = null
        pendingSubtitleTrackId = null
    }

    @OptIn(UnstableApi::class)
    @Composable
    override fun RenderSurface(modifier: Modifier, preferences: MediaPreferences?) {
        val context = LocalContext.current
        val player = remember(context) { ensureInitialized(context) }

        DisposableEffect(player) {
            onDispose {
                release()
            }
        }

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = currentAspectMode.toMedia3ResizeMode()
                    applyBlackLetterboxBackground()
                    this.player = player
                    playerViewRef = this
                    bindSurfaceForRefreshRate(this)
                }
            },
            update = { playerView ->
                playerViewRef = playerView
                playerView.resizeMode = currentAspectMode.toMedia3ResizeMode()
                playerView.applyBlackLetterboxBackground()
                playerView.player = player
                bindSurfaceForRefreshRate(playerView)
            },
            modifier = modifier.background(ComposeColor.Black).fillMaxSize()
        )
    }

    @OptIn(UnstableApi::class)
    private fun bindSurfaceForRefreshRate(playerView: PlayerView) {
        val surfaceView = playerView.videoSurfaceView as? SurfaceView ?: return
        if (attachedSurfaceView === surfaceView) return
        attachedSurfaceView?.holder?.removeCallback(surfaceCallback)
        attachedSurfaceView = surfaceView
        surfaceView.holder.addCallback(surfaceCallback)
        surfaceView.holder.surface?.takeIf { it.isValid }?.let { valid ->
            refreshRateController?.attachSurface(valid)
        }
    }

    @OptIn(UnstableApi::class)
    private fun ensureInitialized(context: Context): ExoPlayer {
        player?.let { return it }
        this.context = context.applicationContext
        if (refreshRateController == null) {
            refreshRateController = DisplayRefreshRateController(context)
        }

        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val dataSourceFactory = StyxMedia3DataSourceFactory(
            upstreamFactory = DefaultDataSource.Factory(context),
            onMatroskaTitle = ::onMatroskaTitle
        )
        val newPlayer = ExoPlayer.Builder(context)
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
            .buildWithAssSupport(
                context = context,
                renderType = AssRenderType.CUES,
                subtitleView = null,
                dataSourceFactory = dataSourceFactory,
                extractorsFactory = DefaultExtractorsFactory(),
                renderersFactory = renderersFactory
            )
            .apply { addListener(listener) }
        player = newPlayer

        pendingLoad?.let { (source, startAt) ->
            pendingLoad = null
            load(source, startAt)
        }

        return newPlayer
    }

    private fun loadUri(player: ExoPlayer, uri: Uri, startAt: Long, readLocalMetadataFallback: Boolean) {
        trackRefsById.clear()
        pendingAudioTrackId = null
        pendingSubtitleTrackId = null
        loadEmbeddedTitle(uri, readLocalMetadataFallback)
        updateStatus(PlaybackStatus.Buffering)
        player.setMediaItem(MediaItem.fromUri(uri), startAt.coerceAtLeast(0) * 1000)
        player.prepare()
        player.playWhenReady = true
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                player?.mediaMetadata?.let(::logMediaMetadata)
            }
            updateStatus(playbackState.toPlaybackStatus(player?.isPlaying == true))
            syncProgress()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val playbackState = player?.playbackState ?: Player.STATE_IDLE
            updateStatus(playbackState.toPlaybackStatus(isPlaying))
            syncProgress()
        }

        override fun onTracksChanged(tracks: Tracks) {
            logTracks(tracks)
            syncTracks(tracks)
            player?.videoFormat?.frameRate?.takeIf { it > 0f }?.let { fps ->
                refreshRateController?.updateVideoFrameRate(fps)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            Log.d("Media3") {
                "Media item transition: reason=$reason, mediaId=${mediaItem?.mediaId}, " +
                    "localUri=${mediaItem?.localConfiguration?.uri}, requestMetadata=${mediaItem?.requestMetadata}, " +
                    "mediaMetadata=${mediaItem?.mediaMetadata?.describeForLog()}"
            }
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            logMediaMetadata(mediaMetadata)
            syncTitle(mediaMetadata)
        }

        override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
            Log.d("Media3") { "Playlist metadata changed: ${mediaMetadata.describeForLog()}" }
        }

        override fun onMetadata(metadata: Metadata) {
            Log.d("Media3") {
                "Raw metadata changed: presentationTimeUs=${metadata.presentationTimeUs}, entries=${metadata.describeEntries()}"
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            sink.onError("Media3", "Media3 playback error.", error)
        }
    }

    private fun updateStatus(status: PlaybackStatus) {
        if (playbackStatus == status) return
        playbackStatus = status
        refreshRateController?.updatePlaybackActive(status is PlaybackStatus.Playing)
        player?.videoFormat?.frameRate?.takeIf { it > 0f }?.let { fps ->
            refreshRateController?.updateVideoFrameRate(fps)
        }
        sink.onPlaybackStatus(status)
        if (status == PlaybackStatus.Playing) {
            startProgressUpdates()
        } else {
            progressJob?.cancel()
            progressJob = null
        }
    }

    private fun startProgressUpdates() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (true) {
                syncProgress()
                delay(PROGRESS_UPDATE_MS)
            }
        }
    }

    private fun syncProgress() {
        val player = player ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val position = player.currentPosition.coerceAtLeast(0L)
        sink.onProgress(position / 1000)
        sink.onDuration(duration.coerceAtLeast(0L) / 1000)
        sink.onPlaybackPercent(if (duration > 0) position.toFloat() / duration.toFloat() * 100F else 0F)
    }

    private fun syncTracks(tracks: Tracks) {
        trackRefsById.clear()
        val normalizedTracks = buildList {
            tracks.groups.forEachIndexed { groupIndex, group ->
                val type = group.mediaTrackGroup.type.toPlayerTrackType()
                if (type == PlayerTrackType.UNKNOWN || type == PlayerTrackType.VIDEO) return@forEachIndexed

                for (trackIndex in 0 until group.length) {
                    val format = group.getTrackFormat(trackIndex)
                    val id = trackId(groupIndex, trackIndex)
                    trackRefsById[id] = TrackRef(group.mediaTrackGroup, trackIndex)
                    add(
                        PlayerTrack(
                            id = id,
                            type = type,
                            title = format.label,
                            language = format.language,
                            isDefault = format.selectionFlags.hasFlag(C.SELECTION_FLAG_DEFAULT),
                            isForced = format.selectionFlags.hasFlag(C.SELECTION_FLAG_FORCED),
                            isSelected = group.isTrackSelected(trackIndex),
                            codec = format.codecs,
                            channels = if (type == PlayerTrackType.AUDIO) format.channelCount.takeIf { it != -1 } else null
                        )
                    )
                }
            }
        }
        sink.onTracks(normalizedTracks)
        applyPendingTrackSelection()
    }

    private fun PlayerView.applyBlackLetterboxBackground() {
        setBackgroundColor(Color.BLACK)
        setShutterBackgroundColor(Color.BLACK)
        findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)?.setBackgroundColor(Color.BLACK)
    }

    private fun logMediaMetadata(mediaMetadata: MediaMetadata) {
        Log.d("Media3") {
            "MediaMetadata changed: title=${mediaMetadata.title.quoteForLog()}, " +
                "displayTitle=${mediaMetadata.displayTitle.quoteForLog()}, " +
                "subtitle=${mediaMetadata.subtitle.quoteForLog()}, " +
                "description=${mediaMetadata.description.quoteForLog()}, " +
                "durationMs=${mediaMetadata.durationMs}, " +
                "mediaType=${mediaMetadata.mediaType}, " +
                "extras=${mediaMetadata.extras.describeForLog()}"
        }
    }

    private fun loadEmbeddedTitle(uri: Uri, readLocalMetadataFallback: Boolean) {
        val context = context ?: return
        metadataJob?.cancel()
        if (!readLocalMetadataFallback) {
            Log.d("Media3") { "Skipping MediaMetadataRetriever fallback for remote source: $uri" }
            return
        }

        metadataJob = scope.launch {
            val metadata = withContext(Dispatchers.IO) {
                readEmbeddedMetadata(context, uri)
            }
            val title = metadata[RETRIEVER_KEY_TITLE]?.trim()

            Log.d("Media3") { "MediaMetadataRetriever metadata for $uri: ${metadata.describeForLog()}" }
            if (!title.isNullOrBlank()) {
                sink.onMediaTitle(title)
            }
        }
    }

    private fun readEmbeddedMetadata(context: Context, uri: Uri): Map<String, String> {
        return runCatching {
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(context, uri)

                RETRIEVER_KEYS.mapNotNull { (key, label) ->
                    retriever.extractMetadata(key)?.trim()?.takeIf(String::isNotBlank)?.let { label to it }
                }.toMap()
            }
        }.onFailure {
            Log.w("Media3") { "Failed to read embedded metadata with MediaMetadataRetriever for $uri: ${it.message}" }
        }.getOrDefault(emptyMap())
    }

    private fun syncTitle(mediaMetadata: MediaMetadata) {
        val title = mediaMetadata.title?.toString()?.trim()
            ?: return

        if (title.isNotBlank()) {
            sink.onMediaTitle(title)
        }
    }

    private fun onMatroskaTitle(title: String) {
        val normalizedTitle = title.trim()
        Log.d("Media3") { "Matroska segment title: ${normalizedTitle.quoteForLog()}" }
        if (normalizedTitle.isNotBlank()) {
            sink.onMediaTitle(normalizedTitle)
        }
    }

    private fun selectTrack(id: Int): Boolean {
        val player = player ?: return false
        val ref = trackRefsById[id] ?: return false
        val override = TrackSelectionOverride(ref.group, ref.trackIndex)
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(ref.group.type, false)
            .setOverrideForType(override)
            .build()
        return true
    }

    private fun disableTrackType(trackType: Int): Boolean {
        val player = player ?: return false
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(trackType)
            .setTrackTypeDisabled(trackType, true)
            .build()
        return true
    }

    private fun applyPendingTrackSelection() {
        pendingAudioTrackId?.let { id ->
            if (selectTrack(id)) {
                pendingAudioTrackId = null
            }
        }

        pendingSubtitleTrackId?.let { id ->
            if (id == -1) {
                if (disableTrackType(C.TRACK_TYPE_TEXT)) {
                    pendingSubtitleTrackId = null
                }
            } else if (selectTrack(id)) {
                pendingSubtitleTrackId = null
            }
        }
    }

    private fun Int.toPlayerTrackType(): PlayerTrackType = when (this) {
        C.TRACK_TYPE_AUDIO -> PlayerTrackType.AUDIO
        C.TRACK_TYPE_TEXT -> PlayerTrackType.SUBTITLE
        C.TRACK_TYPE_VIDEO -> PlayerTrackType.VIDEO
        else -> PlayerTrackType.UNKNOWN
    }

    private fun Int.toPlaybackStatus(isPlaying: Boolean): PlaybackStatus = when (this) {
        Player.STATE_BUFFERING -> PlaybackStatus.Buffering
        Player.STATE_READY -> if (isPlaying) PlaybackStatus.Playing else PlaybackStatus.Paused
        Player.STATE_ENDED -> PlaybackStatus.EOF
        Player.STATE_IDLE -> PlaybackStatus.Idle
        else -> PlaybackStatus.Idle
    }

    private fun Int.hasFlag(flag: Int): Boolean = this and flag == flag

    private fun CharSequence?.quoteForLog(): String = this?.toString()?.let { "'$it'" } ?: "<null>"

    private fun MediaMetadata.describeForLog(): String {
        return "title=${title.quoteForLog()}, " +
            "displayTitle=${displayTitle.quoteForLog()}, " +
            "subtitle=${subtitle.quoteForLog()}, " +
            "description=${description.quoteForLog()}, " +
            "durationMs=$durationMs, mediaType=$mediaType, extras=${extras.describeForLog()}"
    }

    private fun android.os.Bundle?.describeForLog(): String {
        val bundle = this ?: return "<null>"
        return bundle.keySet().joinToString(prefix = "{", postfix = "}") { key ->
            "$key=${bundle.get(key)}"
        }
    }

    private fun Map<String, String>.describeForLog(): String {
        return entries.joinToString(prefix = "{", postfix = "}") { (key, value) -> "$key='$value'" }
    }

    private fun Metadata.describeEntries(): String {
        return (0 until length()).joinToString(prefix = "[", postfix = "]") { index ->
            val entry = get(index)
            "${entry.javaClass.name}: $entry"
        }
    }

    private fun logTracks(tracks: Tracks) {
        Log.d("Media3") {
            buildString {
                append("Tracks changed: groupCount=${tracks.groups.size}")
                tracks.groups.forEachIndexed { groupIndex, group ->
                    append("; group[$groupIndex]={")
                    append("type=${group.mediaTrackGroup.type}, length=${group.length}, adaptive=${group.isAdaptiveSupported}")
                    for (trackIndex in 0 until group.length) {
                        append(", track[$trackIndex]=")
                    append(group.getTrackFormat(trackIndex).describeForLog(group.mediaTrackGroup.type))
                    }
                    append("}")
                }
            }
        }
    }

    private fun Format.describeForLog(trackType: Int): String {
        val mediaSpecific = when (trackType) {
            C.TRACK_TYPE_VIDEO -> ", width=$width, height=$height, frameRate=$frameRate"
            C.TRACK_TYPE_AUDIO -> ", channelCount=$channelCount, sampleRate=$sampleRate"
            else -> ""
        }
        return "{id=$id, label=$label, labels=$labels, language=$language, " +
            "selectionFlags=$selectionFlags, roleFlags=$roleFlags, codecs=$codecs, " +
            "containerMimeType=$containerMimeType, sampleMimeType=$sampleMimeType$mediaSpecific, " +
            "metadata=${metadata?.describeEntries() ?: "<null>"}, customData=$customData}"
    }

    @OptIn(UnstableApi::class)
    private fun VideoAspectMode.toMedia3ResizeMode(): Int = when (this) {
        VideoAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        VideoAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        VideoAspectMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }

    @OptIn(UnstableApi::class)
    private fun collectMedia3Diagnostics(exo: ExoPlayer): PlayerDiagnostics {
        val vf = exo.videoFormat
        val af = exo.audioFormat
        val counters = exo.videoDecoderCounters
        val colorInfo = vf?.colorInfo

        val resolution = if (vf != null && vf.width > 0 && vf.height > 0) "${vf.width}x${vf.height}" else null
        val fps = vf?.frameRate?.takeIf { it > 0f }?.let { String.format(Locale.US, "%.2f", it) }
        val videoBitrate = vf?.bitrate?.takeIf { it > 0 }?.let { bps ->
            if (bps >= 1_000_000) String.format(Locale.US, "%.1f Mbps", bps / 1_000_000.0)
            else String.format(Locale.US, "%.0f kbps", bps / 1_000.0)
        }
        val videoCodec = (vf?.codecs ?: vf?.sampleMimeType?.substringAfter('/'))?.uppercase(Locale.US)

        val audioCodec = (af?.codecs ?: af?.sampleMimeType?.substringAfter('/'))?.uppercase(Locale.US)
        val sampleRate = af?.sampleRate?.takeIf { it > 0 }?.let { String.format(Locale.US, "%.1f kHz", it / 1000.0) }
        val channels = af?.channelCount?.takeIf { it > 0 }?.let { ch ->
            when (ch) {
                1 -> "Mono"
                2 -> "2.0"
                6 -> "5.1"
                8 -> "7.1"
                else -> "${ch}ch"
            }
        }
        val audioBitrate = af?.bitrate?.takeIf { it > 0 }?.let { bps ->
            String.format(Locale.US, "%.0f kbps", bps / 1_000.0)
        }

        val color = colorInfo?.let { ci ->
            ColorDiagnostics(
                matrix = ci.colorSpace.toColorSpaceLabel(),
                primaries = ci.colorRange.toColorRangeLabel(),
                transfer = ci.colorTransfer.toColorTransferLabel()
            )
        }

        val displayFpsVal = refreshRateController?.currentDisplayRefreshRate?.takeIf { it > 0f }?.toDouble()
        val displayFps = displayFpsVal?.let {
            if (abs(it - it.roundToInt()) < 0.05) "${it.roundToInt()}" else String.format(Locale.US, "%.2f", it)
        }
        val dropped = counters?.droppedBufferCount?.toString()

        val bufferedSec = ((exo.bufferedPosition - exo.currentPosition).coerceAtLeast(0L)) / 1000.0
        val runtime = Runtime.getRuntime()
        val usedMemMb = ((runtime.totalMemory() - runtime.freeMemory()) + Debug.getNativeHeapAllocatedSize()) / (1024.0 * 1024.0)

        return PlayerDiagnostics(
            video = VideoDiagnostics(
                codec = videoCodec,
                resolution = resolution,
                fps = fps,
                bitrate = videoBitrate,
                decoder = "MediaCodec / FFmpeg"
            ),
            audio = AudioDiagnostics(
                codec = audioCodec,
                sampleRate = sampleRate,
                channels = channels,
                bitrate = audioBitrate
            ),
            color = color,
            performance = PerformanceDiagnostics(
                renderFps = fps,
                displayFps = displayFps,
                droppedFrames = dropped
            ),
            buffer = BufferDiagnostics(
                duration = String.format(Locale.US, "%.1fs", bufferedSec)
            ),
            app = AppDiagnostics(
                player = "Media3",
                source = sourceLabel,
                memory = String.format(Locale.US, "%.1f MB", usedMemMb)
            )
        )
    }

    private fun Int.toColorSpaceLabel(): String? = when (this) {
        C.COLOR_SPACE_BT601 -> "bt.601"
        C.COLOR_SPACE_BT709 -> "bt.709"
        C.COLOR_SPACE_BT2020 -> "bt.2020"
        else -> null
    }

    private fun Int.toColorRangeLabel(): String? = when (this) {
        C.COLOR_RANGE_FULL -> "full"
        C.COLOR_RANGE_LIMITED -> "limited"
        else -> null
    }

    private fun Int.toColorTransferLabel(): String? = when (this) {
        C.COLOR_TRANSFER_SDR -> "sdr"
        C.COLOR_TRANSFER_ST2084 -> "pq"
        C.COLOR_TRANSFER_HLG -> "hlg"
        C.COLOR_TRANSFER_LINEAR -> "linear"
        else -> null
    }

    private data class TrackRef(
        val group: androidx.media3.common.TrackGroup,
        val trackIndex: Int
    )

    private companion object {
        const val PROGRESS_UPDATE_MS = 500L
        const val DIAGNOSTICS_POLL_MS = 1_500L
        const val RETRIEVER_KEY_TITLE = "title"

        val RETRIEVER_KEYS = listOf(
            MediaMetadataRetriever.METADATA_KEY_TITLE to RETRIEVER_KEY_TITLE,
            MediaMetadataRetriever.METADATA_KEY_DATE to "date",
            MediaMetadataRetriever.METADATA_KEY_DURATION to "duration",
            MediaMetadataRetriever.METADATA_KEY_NUM_TRACKS to "numTracks",
            MediaMetadataRetriever.METADATA_KEY_MIMETYPE to "mimeType",
            MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO to "hasAudio",
            MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO to "hasVideo",
            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH to "videoWidth",
            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT to "videoHeight",
            MediaMetadataRetriever.METADATA_KEY_BITRATE to "bitrate",
            MediaMetadataRetriever.METADATA_KEY_LOCATION to "location",
            MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION to "videoRotation",
            MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE to "captureFramerate"
        )

        fun trackId(groupIndex: Int, trackIndex: Int): Int {
            return groupIndex * 1000 + trackIndex
        }
    }
}

private class StyxMedia3DataSourceFactory(
    private val upstreamFactory: DataSource.Factory,
    private val onMatroskaTitle: (String) -> Unit
) : DataSource.Factory {
    override fun createDataSource(): DataSource {
        return MatroskaTitleObservingDataSource(upstreamFactory.createDataSource(), onMatroskaTitle)
    }
}

private class MatroskaTitleObservingDataSource(
    private val upstream: DataSource,
    private val onMatroskaTitle: (String) -> Unit
) : DataSource {
    private var parser: MatroskaTitleParser? = null

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        parser = if (dataSpec.position == 0L) MatroskaTitleParser(onMatroskaTitle) else null
        return upstream.open(dataSpec)
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val bytesRead = upstream.read(buffer, offset, length)
        if (bytesRead > 0) {
            parser?.consume(buffer, offset, bytesRead)
        }
        return bytesRead
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(IOException::class)
    override fun close() {
        parser = null
        upstream.close()
    }
}

private class MatroskaTitleParser(
    private val onTitle: (String) -> Unit
) {
    private val buffer = ByteArrayOutputStream()
    private var done = false

    fun consume(source: ByteArray, offset: Int, length: Int) {
        if (done || buffer.size() >= MAX_SCAN_BYTES) return

        val appendLength = minOf(length, MAX_SCAN_BYTES - buffer.size())
        buffer.write(source, offset, appendLength)
        scan(buffer.toByteArray())
    }

    private fun scan(bytes: ByteArray) {
        val clusterIndex = bytes.indexOf(CLUSTER_ID)
        val searchLimit = if (clusterIndex >= 0) clusterIndex else bytes.size
        var index = bytes.indexOf(TITLE_ID, endExclusive = searchLimit)

        while (index >= 0) {
            val length = readEbmlVint(bytes, index + TITLE_ID.size) ?: return
            val valueStart = index + TITLE_ID.size + length.byteCount
            if (length.value > MAX_TITLE_BYTES) {
                index = bytes.indexOf(TITLE_ID, startIndex = index + 1, endExclusive = searchLimit)
                continue
            }

            val valueEnd = valueStart + length.value.toInt()
            if (valueEnd > bytes.size) return

            val title = bytes.copyOfRange(valueStart, valueEnd).toString(Charsets.UTF_8).trim()
            if (title.isLikelyTitle()) {
                done = true
                onTitle(title)
                return
            }

            index = bytes.indexOf(TITLE_ID, startIndex = index + 1, endExclusive = searchLimit)
        }

        if (clusterIndex >= 0 || bytes.size >= MAX_SCAN_BYTES) {
            done = true
        }
    }

    private fun readEbmlVint(bytes: ByteArray, offset: Int): Vint? {
        if (offset >= bytes.size) return null

        val firstByte = bytes[offset].toInt() and 0xFF
        if (firstByte == 0) return null

        var marker = 0x80
        var byteCount = 1
        while (byteCount <= 8 && firstByte and marker == 0) {
            marker = marker shr 1
            byteCount += 1
        }
        if (byteCount > 8 || offset + byteCount > bytes.size) return null

        var value = (firstByte and (marker - 1)).toLong()
        for (i in 1 until byteCount) {
            value = (value shl 8) or (bytes[offset + i].toLong() and 0xFF)
        }

        return Vint(byteCount, value)
    }

    private fun String.isLikelyTitle(): Boolean {
        return isNotBlank() && length <= MAX_TITLE_CHARS && !contains('\uFFFD') && none { it.isISOControl() && it !in "\t\r\n" }
    }

    private data class Vint(val byteCount: Int, val value: Long)

    private companion object {
        const val MAX_SCAN_BYTES = 512 * 1024
        const val MAX_TITLE_BYTES = 4096L
        const val MAX_TITLE_CHARS = 512

        val TITLE_ID = byteArrayOf(0x7B, 0xA9.toByte())
        val CLUSTER_ID = byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75)
    }
}

private fun ByteArray.indexOf(
    needle: ByteArray,
    startIndex: Int = 0,
    endExclusive: Int = size
): Int {
    if (needle.isEmpty()) return startIndex.coerceAtMost(endExclusive)
    val lastStart = endExclusive - needle.size
    if (lastStart < startIndex) return -1

    for (index in startIndex..lastStart) {
        var matched = true
        for (needleIndex in needle.indices) {
            if (this[index + needleIndex] != needle[needleIndex]) {
                matched = false
                break
            }
        }
        if (matched) return index
    }

    return -1
}
