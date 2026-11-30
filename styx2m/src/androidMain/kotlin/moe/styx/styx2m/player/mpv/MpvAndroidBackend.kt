package moe.styx.styx2m.player.mpv

import android.content.Context
import android.os.Debug
import android.view.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.edde746.mpv.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import moe.styx.common.data.MediaPreferences
import moe.styx.common.json
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.Track
import moe.styx.styx2m.misc.toPlayerTrack
import moe.styx.styx2m.player.*
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class MpvAndroidBackend(
    private val sink: PlayerBackendSink
) : PlayerBackendWithSurface {
    override val id = PlayerBackendId.MPV
    override val capabilities = PlayerBackendCapabilities(
        supportsCacheEnd = true,
        supportsChapters = true,
        supportsAudioTrackSelection = true,
        supportsSubtitleTrackSelection = true,
        supportsLocalFiles = true,
        supportsHttpStreams = true,
        supportsPlaybackSpeed = true,
        supportsAspectMode = true,
        supportsSubtitleDelay = true,
        supportsDiagnostics = true
    )

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val operationQueue = MpvOperationQueue()
    private val initStarted = AtomicBoolean(false)

    @Volatile
    private var disposing = false

    @Volatile
    private var playerInitialized = false

    @Volatile
    private var libWasLoaded = false

    @Volatile
    private var isPaused = false

    @Volatile
    private var playbackStatus: PlaybackStatus = PlaybackStatus.Idle

    @Volatile
    private var pendingLoad: Pair<PlaybackSource, Long>? = null

    @Volatile
    private var player: MpvPlayer? = null

    @Volatile
    private var refreshRateController: DisplayRefreshRateController? = null

    @Volatile
    private var latestVideoSurface: Surface? = null

    @Volatile
    private var sourceLabel: String = "Stream"

    @Volatile
    private var diagnosticsEnabled = false

    @Volatile
    private var dualSurfaceActive = false
    private var diagnosticsJob: Job? = null
    private val diagnosticsPollInFlight = AtomicBoolean(false)

    private data class CachedStaticMpvDiagnostics(
        val videoCodec: String?,
        val resolution: String?,
        val containerFps: String?,
        val decoder: String?,
        val activeVo: String?,
        val aspect: String?,
        val audioCodec: String?,
        val sampleRate: String?,
        val channels: String?,
        val pixelFormat: String?,
        val matrix: String?,
        val primaries: String?,
        val transfer: String?,
        val hdr: HdrDiagnostics?,
        val cacheLimit: String?
    )

    @Volatile
    private var cachedStaticDiagnostics: CachedStaticMpvDiagnostics? = null

    private val surfaceController: MpvAndroidSurfaceController = MpvAndroidSurfaceController(
        operationQueue = operationQueue,
        isDisposing = { disposing },
        currentPlayer = { player },
        isPlaneActive = { videoRouter.isPlaneActive },
        isPlaneRequested = { videoRouter.isPlaneRequested },
        onVideoSurfaceChanged = { surface ->
            latestVideoSurface = surface
            refreshRateController?.attachSurface(surface)
        }
    )

    private val videoRouter: MpvAndroidVideoRouter = MpvAndroidVideoRouter(
        operationQueue = operationQueue,
        surfaceController = surfaceController,
        isDisposing = { disposing },
        currentPlayer = { player }
    )

    private val mpvListener = object : MpvPlayer.Listener {
        override fun onEvent(event: MpvEvent) {
            when (event) {
                is MpvEvent.PlaybackRestart -> {
                    if (!playerInitialized) {
                        playerInitialized = true
                        operationQueue.launch("unpause") {
                            player?.setProperty("pause", false)
                        }
                    }
                }

                is MpvEvent.EndFile -> {
                    when (event.reason) {
                        EndFileReason.Eof -> updateStatus(PlaybackStatus.EOF)
                        EndFileReason.Error -> {
                            val detail = event.errorMessage ?: event.error?.name ?: "Unknown mpv error"
                            sink.onError("MPV", "Playback error: $detail")
                        }

                        else -> Unit
                    }
                }

                is MpvEvent.LogMessage -> {
                    when (event.level) {
                        LogLevel.Fatal, LogLevel.Error -> Log.e("MPV") { "[${event.prefix}] ${event.text}" }
                        LogLevel.Warn -> Log.w("MPV") { "[${event.prefix}] ${event.text}" }
                        else -> Log.d("MPV") { "[${event.prefix}] ${event.text}" }
                    }
                }

                else -> Unit
            }
        }

        override fun onPropertyChange(change: PropertyChange) {
            when (change) {
                is PropertyChange.Int64 -> when (change.name) {
                    "time-pos" -> sink.onProgress(change.value)
                    "duration" -> sink.onDuration(change.value)
                    "demuxer-cache-time" -> sink.onCacheEnd(change.value)
                    "dwidth" -> surfaceController.updateVideoDisplayWidth(change.value.toInt())
                    "dheight" -> surfaceController.updateVideoDisplayHeight(change.value.toInt())
                    else -> Log.d("MPV") { "Long property changed - ${change.name}: ${change.value}" }
                }

                is PropertyChange.Double -> when (change.name) {
                    "percent-pos" -> sink.onPlaybackPercent(change.value.toFloat())
                    "container-fps" -> refreshRateController?.updateVideoFrameRate(change.value.toFloat())
                    else -> Log.d("MPV") { "Double property changed - ${change.name}: ${change.value}" }
                }

                is PropertyChange.Flag -> when (change.name) {
                    "pause" -> {
                        isPaused = change.value
                        if (isNotBuffering()) {
                            updateStatus(if (change.value) PlaybackStatus.Paused else PlaybackStatus.Playing)
                        }
                    }

                    "paused-for-cache" -> {
                        if (playerInitialized) {
                            updateStatus(
                                if (change.value) PlaybackStatus.Buffering
                                else if (isPaused) PlaybackStatus.Paused
                                else PlaybackStatus.Playing
                            )
                        }
                    }

                    "seeking" -> {
                        if (isNotBuffering()) {
                            updateStatus(
                                if (change.value) PlaybackStatus.Seeking
                                else if (isPaused) PlaybackStatus.Paused
                                else PlaybackStatus.Playing
                            )
                        }
                    }

                    "vo-format-rejected" -> {
                        if (change.value) {
                            videoRouter.onVoFormatRejected()
                        }
                    }

                    else -> Log.d("MPV") { "Bool property changed - ${change.name}: ${change.value}" }
                }

                is PropertyChange.Str -> when (change.name) {
                    "metadata/by-key/title" -> {
                        val title = change.value.trim()
                        if (title.isNotBlank()) {
                            sink.onMediaTitle(title)
                        }
                    }

                    "track-list" -> {
                        cachedStaticDiagnostics = null
                        runCatching {
                            sink.onTracks(json.decodeFromString<List<Track>>(change.value).map(Track::toPlayerTrack))
                        }.onFailure {
                            sink.onError("MPV", "Failed to parse track-list!", it)
                        }
                    }

                    "chapter-list" -> {
                        runCatching {
                            sink.onChapters(json.decodeFromString(change.value))
                        }.onFailure {
                            sink.onError("MPV", "Failed to parse chapter-list!", it)
                        }
                    }

                    "hwdec-current" -> {
                        cachedStaticDiagnostics = null
                        videoRouter.onHwdecCurrentChanged(change.value)
                    }

                    else -> Log.d("MPV") { "String property changed - ${change.name}: ${change.value}" }
                }

                is PropertyChange.None -> Unit
            }
        }

        override fun onHook(player: MpvPlayer, name: String, id: Long) {
            if (name != "on_preloaded" || disposing) {
                player.continueHook(id)
                return
            }

            uiScope.launch {
                try {
                    operationQueue.run(timeoutMs = HOOK_TIMEOUT_MS) {
                        videoRouter.routePreloaded(player)
                    }
                } catch (_: CancellationException) {
                    Log.d("MPV") { "on_preloaded routing cancelled" }
                } catch (e: Throwable) {
                    Log.w("MPV") { "on_preloaded routing failed: ${e.message}" }
                } finally {
                    player.continueHook(id)
                }
            }
        }
    }

    override fun load(source: PlaybackSource, startAt: Long) {
        sourceLabel = when (source) {
            is PlaybackSource.LocalFile -> "Local"
            is PlaybackSource.RemoteUrl -> "Stream"
            is PlaybackSource.Unavailable -> "Unavailable"
        }
        if (!libWasLoaded) {
            pendingLoad = source to startAt
            return
        }

        when (source) {
            is PlaybackSource.LocalFile -> loadFile(source.path, startAt)
            is PlaybackSource.RemoteUrl -> loadFile(source.url, startAt)
            is PlaybackSource.Unavailable -> showMessage(source.message)
        }
    }

    override fun setPlaying(playing: Boolean) {
        if (playerInitialized) {
            operationQueue.launch("setPlaying") {
                player?.setProperty("pause", !playing)
            }
        }
    }

    override fun seek(position: Long) {
        if (playerInitialized) {
            operationQueue.launch("seek") {
                player?.command("set", "time-pos", "$position")
            }
        }
    }

    override fun setSubtitleTrack(id: Int) {
        if (canChangeTrack()) {
            operationQueue.launch("setSubtitleTrack") {
                player?.command("set", "sub", if (id == -1) "no" else "$id")
            }
        }
    }

    override fun setAudioTrack(id: Int) {
        if (canChangeTrack()) {
            operationQueue.launch("setAudioTrack") {
                player?.command("set", "audio", "$id")
            }
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (libWasLoaded) {
            operationQueue.launch("setSpeed") {
                player?.setProperty("speed", String.format(Locale.US, "%.2f", speed))
            }
        }
    }

    override fun setAspectMode(mode: VideoAspectMode) {
        surfaceController.updateAspectMode(mode)
        if (libWasLoaded) {
            operationQueue.launch("setAspectMode") {
                val mpv = player ?: return@launch
                when (mode) {
                    VideoAspectMode.FIT -> {
                        mpv.setProperty("keepaspect", "yes")
                        mpv.setProperty("panscan", "0.0")
                    }

                    VideoAspectMode.FILL -> {
                        mpv.setProperty("keepaspect", "yes")
                        mpv.setProperty("panscan", "1.0")
                    }

                    VideoAspectMode.STRETCH -> {
                        mpv.setProperty("panscan", "0.0")
                        mpv.setProperty("keepaspect", "no")
                    }
                }
            }
        }
    }

    override fun setSubtitleDelayMs(delayMs: Long) {
        if (libWasLoaded) {
            val seconds = delayMs / 1000.0
            operationQueue.launch("setSubDelay") {
                player?.setProperty("sub-delay", String.format(Locale.US, "%.3f", seconds))
            }
        }
    }

    override fun setDiagnosticsEnabled(enabled: Boolean) {
        diagnosticsEnabled = enabled
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        if (!enabled || disposing) return

        diagnosticsJob = uiScope.launch {
            while (isActive && diagnosticsEnabled && !disposing) {
                if (libWasLoaded && player != null && diagnosticsPollInFlight.compareAndSet(false, true)) {
                    operationQueue.launch("pollDiagnostics") {
                        try {
                            val mpv = player ?: return@launch
                            if (!diagnosticsEnabled || disposing) return@launch
                            val snapshot = collectMpvDiagnostics(mpv)
                            sink.onDiagnostics(snapshot)
                        } finally {
                            diagnosticsPollInFlight.set(false)
                        }
                    }
                }
                delay(DIAGNOSTICS_POLL_MS)
            }
        }
    }

    override fun showMessage(message: String, durationMillis: Int) {
        if (libWasLoaded) {
            operationQueue.launch("showMessage") {
                player?.command("show-text", message, "$durationMillis")
            }
        }
    }

    override fun release() {
        if (disposing) return
        disposing = true

        diagnosticsEnabled = false
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        refreshRateController?.release()
        refreshRateController = null
        latestVideoSurface = null

        val placeholderToClose = surfaceController.detachViews()
        uiScope.cancel()
        operationQueue.close()

        val playerToClose = player
        player = null

        playerInitialized = false
        libWasLoaded = false
        playbackStatus = PlaybackStatus.Idle
        pendingLoad = null

        if (playerToClose != null || placeholderToClose != null) {
            Thread({
                runCatching {
                    playerToClose?.close()
                }.onFailure {
                    sink.onError("MPV", "Failed to release mpv.", it)
                }
                runCatching {
                    placeholderToClose?.close()
                }.onFailure {
                    Log.w("MPV") { "Failed to close placeholder surface: ${it.message}" }
                }
            }, "mpv-teardown").apply {
                isDaemon = true
                start()
            }
        }
    }

    @Composable
    override fun RenderSurface(modifier: Modifier, preferences: MediaPreferences?) {
        val context = LocalContext.current
        val dualSurfaceEnabled = remember { MpvSessionConfig.resolveDualSurfaceMode() }
        ensureInitialized(context, preferences, dualSurfaceEnabled)

        AndroidView(
            factory = { ctx -> surfaceController.createSurfaceContainer(ctx, dualSurfaceEnabled) },
            modifier = modifier.fillMaxSize()
        )
    }

    private fun ensureInitialized(
        context: Context,
        preferences: MediaPreferences?,
        dualSurfaceEnabled: Boolean
    ) {
        if (!initStarted.compareAndSet(false, true)) return

        dualSurfaceActive = dualSurfaceEnabled
        val appContext = context.applicationContext
        val sessionConfig = MpvSessionConfig.capture(context, preferences, dualSurfaceEnabled)

        val rrController = DisplayRefreshRateController(context) { updatedRefreshRate ->
            if (dualSurfaceActive && !disposing) {
                operationQueue.launch("displayFpsOverride") {
                    player?.setProperty("display-fps-override", updatedRefreshRate.toString())
                }
            }
        }
        refreshRateController = rrController
        latestVideoSurface?.let(rrController::attachSurface)

        operationQueue.launch("initialize", onError = { error ->
            sink.onError("MPV", "Failed to initialize mpv.", error)
        }) {
            if (disposing) return@launch

            val configDir = ensureMpvConfigDirWithFont(appContext)
            val hasTextureNorm16 = GlCapabilities.textureNorm16
            val createdPlaceholder = MpvPlaceholderSurface.create()
            if (disposing) {
                createdPlaceholder.close()
                return@launch
            }
            surfaceController.placeholder = createdPlaceholder

            lateinit var initialState: InitialRenderState
            val createdPlayer = try {
                MpvPlayer.create(appContext, mpvListener, hookTimeoutMillis = HOOK_TIMEOUT_MS) {
                    initialState = applyMpvInitialOptions(sessionConfig, configDir, hasTextureNorm16)
                }
            } catch (error: Throwable) {
                surfaceController.placeholder = null
                createdPlaceholder.close()
                throw error
            }

            if (disposing) {
                createdPlayer.close()
                surfaceController.placeholder = null
                createdPlaceholder.close()
                return@launch
            }

            videoRouter.configure(sessionConfig, initialState, hasTextureNorm16)
            player = createdPlayer
            createdPlayer.observeMpvProperties(sessionConfig)
            surfaceController.attachCurrentSurfacesLocked(createdPlayer)

            libWasLoaded = true
            pendingLoad?.let { (source, startAt) ->
                pendingLoad = null
                dispatchLoad(createdPlayer, source, startAt)
            }
        }
    }

    private fun loadFile(pathOrUrl: String, startAt: Long) {
        operationQueue.launch("loadfile") {
            val mpv = player ?: return@launch
            loadFileInternal(mpv, pathOrUrl, startAt)
        }
    }

    private fun dispatchLoad(mpv: MpvPlayer, source: PlaybackSource, startAt: Long) {
        when (source) {
            is PlaybackSource.LocalFile -> loadFileInternal(mpv, source.path, startAt)
            is PlaybackSource.RemoteUrl -> loadFileInternal(mpv, source.url, startAt)
            is PlaybackSource.Unavailable -> mpv.command("show-text", source.message, "5000")
        }
    }

    private fun loadFileInternal(mpv: MpvPlayer, pathOrUrl: String, startAt: Long) {
        cachedStaticDiagnostics = null
        mpv.command("set", "start", "$startAt")
        mpv.command("loadfile", pathOrUrl, "replace")
    }

    private fun updateStatus(status: PlaybackStatus) {
        if (playbackStatus == status) return
        playbackStatus = status
        refreshRateController?.updatePlaybackActive(status is PlaybackStatus.Playing)
        sink.onPlaybackStatus(status)
    }

    private fun isNotBuffering(): Boolean = playbackStatus !is PlaybackStatus.Buffering

    private fun canChangeTrack(): Boolean {
        return playerInitialized && playbackStatus in arrayOf(PlaybackStatus.Playing, PlaybackStatus.Paused)
    }

    private fun collectMpvDiagnostics(mpv: MpvPlayer): PlayerDiagnostics {
        fun prop(name: String): String? = runCatching { mpv.getString(name)?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
        fun propDouble(name: String): Double? = prop(name)?.toDoubleOrNull()?.takeIf { it.isFinite() }
        fun propLong(name: String): Long? = prop(name)?.toLongOrNull() ?: propDouble(name)?.toLong()

        val staticMeta = cachedStaticDiagnostics ?: run {
            val videoCodec = prop("video-codec")?.uppercase(Locale.US)
                ?: prop("video-format")?.uppercase(Locale.US)
            val w = propLong("video-params/w")
            val h = propLong("video-params/h")
            val resolution = if (w != null && h != null && w > 0 && h > 0) "${w}x${h}" else null
            val containerFps = propDouble("container-fps")?.let { String.format(Locale.US, "%.2f", it) }
            val hwdec = prop("hwdec-current")?.let { if (it == "no") "software" else it }
            val activeVo = prop("current-vo")
            val aspect = prop("video-params/aspect-name")

            val audioCodec = prop("audio-codec-name")?.uppercase(Locale.US)
            val sampleRate = propDouble("audio-params/samplerate")?.let { String.format(Locale.US, "%.1f kHz", it / 1000.0) }
            val channels = prop("audio-params/hr-channels") ?: prop("audio-params/channels")

            val pixelFmt = prop("video-params/hw-pixelformat") ?: prop("video-params/pixelformat")
            val matrix = prop("video-params/colormatrix")
            val primaries = prop("video-params/primaries")
            val transfer = prop("video-params/gamma")

            val maxLuma = propDouble("video-params/max-luma")?.takeIf { it > 0.0 }
            val minLuma = propDouble("video-params/min-luma")?.takeIf { it > 0.0 }
            val maxCll = propDouble("video-params/max-cll")?.takeIf { it > 0.0 }
            val maxFall = propDouble("video-params/max-fall")?.takeIf { it > 0.0 }
            val isHdrTransfer = transfer != null && (transfer.contains("pq", ignoreCase = true) || transfer.contains("hlg", ignoreCase = true))
            val hdrDiagnostics = if (isHdrTransfer || maxCll != null || maxFall != null) {
                HdrDiagnostics(
                    maxLuma = maxLuma?.let { "${it.roundToInt()} cd/m²" },
                    minLuma = minLuma?.let { String.format(Locale.US, "%.4f cd/m²", it) },
                    maxCll = maxCll?.let { "${it.roundToInt()} cd/m²" },
                    maxFall = maxFall?.let { "${it.roundToInt()} cd/m²" }
                )
            } else {
                null
            }
            val cacheLimit = propLong("demuxer-max-bytes")?.let { String.format(Locale.US, "%.1f MB", it / (1024.0 * 1024.0)) }

            CachedStaticMpvDiagnostics(
                videoCodec = videoCodec,
                resolution = resolution,
                containerFps = containerFps,
                decoder = hwdec,
                activeVo = activeVo,
                aspect = aspect,
                audioCodec = audioCodec,
                sampleRate = sampleRate,
                channels = channels,
                pixelFormat = pixelFmt,
                matrix = matrix,
                primaries = primaries,
                transfer = transfer,
                hdr = hdrDiagnostics,
                cacheLimit = cacheLimit
            ).also {
                // Only cache once media metadata has actually populated.
                if (videoCodec != null && resolution != null) {
                    cachedStaticDiagnostics = it
                }
            }
        }

        val videoBitrate = propDouble("video-bitrate")?.let(::formatBitrate)
        val audioBitrate = propDouble("audio-bitrate")?.let(::formatBitrate)

        val renderFps = propDouble("estimated-vf-fps")?.let { String.format(Locale.US, "%.2f", it) }
        val displayFpsVal = refreshRateController?.currentDisplayRefreshRate?.takeIf { it > 0f }?.toDouble()
            ?: propDouble("display-fps")
        val displayFps = displayFpsVal?.let {
            if (kotlin.math.abs(it - it.roundToInt()) < 0.05) "${it.roundToInt()}" else String.format(Locale.US, "%.2f", it)
        }
        val avSync = propDouble("avsync")?.let { "${(it * 1000.0).roundToInt()}ms" }
        val dropped = ((propLong("frame-drop-count") ?: 0L) + (propLong("decoder-frame-drop-count") ?: 0L)).toString()

        val cacheDuration = propDouble("demuxer-cache-duration")?.let { String.format(Locale.US, "%.1fs", it) }
        var cacheUsedMb: String? = null
        var cacheSpeed: String? = null
        prop("demuxer-cache-state")?.let { rawState ->
            runCatching {
                val obj = json.parseToJsonElement(rawState) as? JsonObject ?: return@runCatching
                val fwBytes = obj["fw-bytes"]?.jsonPrimitive?.longOrNull
                val totalBytes = obj["total-bytes"]?.jsonPrimitive?.longOrNull ?: fwBytes
                if (totalBytes != null && totalBytes >= 0L) {
                    cacheUsedMb = String.format(Locale.US, "%.1f MB", totalBytes / (1024.0 * 1024.0))
                }
                val speedBytes = obj["raw-input-rate"]?.jsonPrimitive?.doubleOrNull
                if (speedBytes != null && speedBytes > 0.0) {
                    cacheSpeed = String.format(Locale.US, "%.1f MB/s", speedBytes / (1024.0 * 1024.0))
                }
            }
        }

        val runtime = Runtime.getRuntime()
        val usedMemMb = ((runtime.totalMemory() - runtime.freeMemory()) + Debug.getNativeHeapAllocatedSize()) / (1024.0 * 1024.0)

        return PlayerDiagnostics(
            video = VideoDiagnostics(
                codec = staticMeta.videoCodec,
                resolution = staticMeta.resolution,
                fps = staticMeta.containerFps,
                bitrate = videoBitrate,
                decoder = staticMeta.decoder,
                vo = staticMeta.activeVo,
                aspect = staticMeta.aspect
            ),
            audio = AudioDiagnostics(
                codec = staticMeta.audioCodec,
                sampleRate = staticMeta.sampleRate,
                channels = staticMeta.channels,
                bitrate = audioBitrate
            ),
            color = ColorDiagnostics(
                pixelFormat = staticMeta.pixelFormat,
                matrix = staticMeta.matrix,
                primaries = staticMeta.primaries,
                transfer = staticMeta.transfer
            ),
            hdr = staticMeta.hdr,
            performance = PerformanceDiagnostics(
                renderFps = renderFps,
                displayFps = displayFps,
                avSync = avSync,
                droppedFrames = dropped
            ),
            buffer = BufferDiagnostics(
                duration = cacheDuration,
                cacheUsed = cacheUsedMb,
                cacheLimit = staticMeta.cacheLimit,
                speed = cacheSpeed
            ),
            app = AppDiagnostics(
                player = if (staticMeta.activeVo != null) "MPV (${staticMeta.activeVo})" else "MPV",
                source = sourceLabel,
                memory = String.format(Locale.US, "%.1f MB", usedMemMb)
            )
        )
    }

    private fun formatBitrate(bps: Double): String {
        if (bps <= 0.0) return "0 kbps"
        return if (bps >= 1_000_000.0) {
            String.format(Locale.US, "%.1f Mbps", bps / 1_000_000.0)
        } else {
            String.format(Locale.US, "%.0f kbps", bps / 1_000.0)
        }
    }

    companion object {
        const val MPV_VO_MODE_KEY = "mpv-vo-mode"
        const val MPV_VO_MODE_GL = "gl"
        const val MPV_VO_MODE_MEDIACODEC = "mediacodec"
        const val MPV_VO_MODE_DEFAULT = MPV_VO_MODE_MEDIACODEC

        private const val HOOK_TIMEOUT_MS = 3_000L
        private const val DIAGNOSTICS_POLL_MS = 1_500L
    }
}
