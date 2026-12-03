package moe.styx.styx2m.player.mpv

import android.content.Context
import android.view.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.edde746.mpv.*
import kotlinx.coroutines.*
import moe.styx.common.data.MediaPreferences
import moe.styx.common.json
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.Track
import moe.styx.styx2m.misc.toPlayerTrack
import moe.styx.styx2m.player.*
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean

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
        supportsDiagnostics = true,
        supportsDeband = true,
        supportsShaders = true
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
    private var appContext: Context? = null

    @Volatile
    private var dualSurfaceActive = false
    private var diagnosticsJob: Job? = null
    private val diagnosticsPollInFlight = AtomicBoolean(false)
    private val diagnosticsCollector = MpvDiagnosticsCollector()

    private data class VideoTrackMetadata(
        val codec: String? = null,
        val codecProfile: String? = null,
        val pixelFormat: String? = null,
        val hwPixelFormat: String? = null,
        val dolbyVisionProfile: Int? = null,
        val colorMatrix: String? = null,
        val colorPrimaries: String? = null,
        val colorGamma: String? = null
    ) {
        val isDolbyVision: Boolean
            get() = dolbyVisionProfile != null

        val isHdr: Boolean
            get() = colorMatrix?.contains("bt.2020", ignoreCase = true) == true ||
                colorPrimaries?.contains("bt.2020", ignoreCase = true) == true ||
                colorGamma?.contains("pq", ignoreCase = true) == true ||
                colorGamma?.contains("hlg", ignoreCase = true) == true

        fun effectiveBitDepth(mediaInfoHint: Int?): Int? = resolveEffectiveBitDepth(
            pixelFormat = pixelFormat,
            hwPixelFormat = hwPixelFormat,
            codec = codec,
            codecProfile = codecProfile,
            mediaInfoHint = mediaInfoHint
        )
    }

    @Volatile
    private var debandMode: DebandMode = DebandMode.readCurrent()

    @Volatile
    private var shaderPreset: ShaderPreset = ShaderPreset.readCurrent()

    @Volatile
    private var mediaInfoBitDepthHint: Int? = null

    @Volatile
    private var trackMetadata = VideoTrackMetadata()

    @Volatile
    private var latestProcessingState = VideoProcessingState(debandMode = debandMode, shaderPreset = shaderPreset)

    private var appliedDebandFlag: Boolean? = null
    private var appliedShaderPath: String? = null

    private val surfaceController: MpvAndroidSurfaceController = MpvAndroidSurfaceController(
        operationQueue = operationQueue,
        isDisposing = { disposing },
        currentPlayer = { player },
        isPlaneActive = { videoRouter.isPlaneActive },
        isPlaneRequested = { videoRouter.isPlaneRequested },
        isPaused = { isPaused },
        onVideoSurfaceChanged = { surface ->
            latestVideoSurface = surface
            refreshRateController?.attachSurface(surface)
        },
        onOsdSurfaceReady = { videoRouter.onOsdSurfaceReady() }
    )

    private val videoRouter: MpvAndroidVideoRouter = MpvAndroidVideoRouter(
        operationQueue = operationQueue,
        surfaceController = surfaceController,
        isDisposing = { disposing },
        currentPlayer = { player },
        onTrackPreloaded = { mpv, track ->
            trackMetadata = trackMetadata.copy(
                codec = track?.codec,
                codecProfile = track?.codecProfile,
                dolbyVisionProfile = track?.doviProfile
            )
            syncVideoProcessingLocked(mpv, inPreloadedHook = true)
        },
        onVoTransitioned = {
            diagnosticsCollector.reset()
            requestImmediateDiagnosticsPoll()
        }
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
                        diagnosticsCollector.reset()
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
                        diagnosticsCollector.reset()
                        videoRouter.onHwdecCurrentChanged(change.value)
                    }

                    "video-params/pixelformat" -> updateTrackMetadata("pixelFormatChanged") { copy(pixelFormat = change.value) }

                    "video-params/hw-pixelformat" -> updateTrackMetadata("hwPixelFormatChanged") { copy(hwPixelFormat = change.value) }

                    "video-params/gamma" -> updateTrackMetadata("colorGammaChanged") { copy(colorGamma = change.value) }

                    "video-params/colormatrix" -> updateTrackMetadata("colorMatrixChanged") { copy(colorMatrix = change.value) }

                    "video-params/primaries" -> updateTrackMetadata("colorPrimariesChanged") { copy(colorPrimaries = change.value) }

                    else -> Log.d("MPV") { "String property changed - ${change.name}: ${change.value}" }
                }

                is PropertyChange.None -> when (change.name) {
                    "video-params/pixelformat" -> updateTrackMetadata("pixelFormatCleared") { copy(pixelFormat = null) }
                    "video-params/hw-pixelformat" -> updateTrackMetadata("hwPixelFormatCleared") { copy(hwPixelFormat = null) }
                    "video-params/gamma" -> updateTrackMetadata("colorGammaCleared") { copy(colorGamma = null) }
                    "video-params/colormatrix" -> updateTrackMetadata("colorMatrixCleared") { copy(colorMatrix = null) }
                    "video-params/primaries" -> updateTrackMetadata("colorPrimariesCleared") { copy(colorPrimaries = null) }
                    else -> Unit
                }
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
        sourceLabel = source.diagnosticLabel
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
                requestImmediateDiagnosticsPoll()
                delay(DIAGNOSTICS_POLL_MS)
            }
        }
    }

    override fun setCurrentMediaBitDepthHint(bitDepth: Int?) {
        mediaInfoBitDepthHint = bitDepth?.takeIf { it > 0 }
        trackMetadata = VideoTrackMetadata()
        publishProcessingStateSnapshot()
    }

    override fun setDebandMode(mode: DebandMode) {
        if (debandMode == mode) return
        debandMode = mode
        publishProcessingStateSnapshot()
        scheduleProcessingSync("setDebandMode")
    }

    override fun setShaderPreset(preset: ShaderPreset) {
        if (shaderPreset == preset) return
        shaderPreset = preset
        publishProcessingStateSnapshot()
        scheduleProcessingSync("setShaderPreset")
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
        val appCtx = context.applicationContext
        appContext = appCtx
        val sessionConfig = MpvSessionConfig.capture(context, preferences, dualSurfaceEnabled)

        val rrController = DisplayRefreshRateController(
            context = context,
            onDisplayRefreshRateChanged = { updatedRefreshRate ->
                if (dualSurfaceActive && !disposing) {
                    operationQueue.launch("displayFpsOverride") {
                        player?.setProperty("display-fps-override", updatedRefreshRate.toString())
                    }
                }
            },
            onDisplaySizeChanged = { updatedPhysical, updatedLogical ->
                if (!disposing) {
                    surfaceController.updateDisplaySizes(updatedPhysical, updatedLogical)
                }
            }
        )
        refreshRateController = rrController
        surfaceController.updateDisplaySizes(
            physical = rrController.currentDisplayPhysicalSize,
            logical = rrController.currentDisplayLogicalSize
        )
        latestVideoSurface?.let(rrController::attachSurface)

        operationQueue.launch("initialize", onError = { error ->
            sink.onError("MPV", "Failed to initialize mpv.", error)
        }) {
            if (disposing) return@launch

            val configDir = ensureMpvConfigDirWithFont(appCtx)
            val hasTextureNorm16 = GlCapabilities.textureNorm16
            val createdPlaceholder = MpvPlaceholderSurface.create()
            if (disposing) {
                createdPlaceholder.close()
                return@launch
            }
            surfaceController.placeholder = createdPlaceholder

            lateinit var initialState: InitialRenderState
            val createdPlayer = try {
                MpvPlayer.create(appCtx, mpvListener, hookTimeoutMillis = HOOK_TIMEOUT_MS) {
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
            publishProcessingStateSnapshot()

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
        diagnosticsCollector.reset()
        trackMetadata = VideoTrackMetadata()
        publishProcessingStateSnapshot()
        mpv.command("set", "start", "$startAt")
        mpv.command("loadfile", pathOrUrl, "replace")
    }

    private fun updateTrackMetadata(reason: String, transform: VideoTrackMetadata.() -> VideoTrackMetadata) {
        val current = trackMetadata
        val updated = current.transform()
        if (updated != current) {
            trackMetadata = updated
            scheduleProcessingSync(reason)
        }
    }

    private fun scheduleProcessingSync(reason: String) {
        if (!libWasLoaded || disposing) return
        operationQueue.launch(reason) {
            val mpv = player ?: return@launch
            if (disposing) return@launch
            syncVideoProcessingLocked(mpv)
        }
    }

    private fun computeProcessingState(): VideoProcessingState {
        val meta = trackMetadata
        return VideoProcessingState(
            debandMode = debandMode,
            shaderPreset = shaderPreset,
            effectiveBitDepth = meta.effectiveBitDepth(mediaInfoBitDepthHint),
            isDolbyVision = meta.isDolbyVision,
            dolbyVisionProfile = meta.dolbyVisionProfile,
            isHdr = meta.isHdr
        )
    }

    private fun publishProcessingStateSnapshot(): VideoProcessingState {
        val state = computeProcessingState()
        if (state != latestProcessingState) {
            latestProcessingState = state
            sink.onVideoProcessingState(state)
        }
        return state
    }

    private fun syncVideoProcessingLocked(mpv: MpvPlayer, inPreloadedHook: Boolean = false) {
        val state = publishProcessingStateSnapshot()
        var changed = false

        val desiredDeband = state.debandActive
        if (appliedDebandFlag != desiredDeband) {
            appliedDebandFlag = desiredDeband
            runCatching { mpv.setProperty("deband", if (desiredDeband) "yes" else "no") }
            changed = true
        }

        val desiredShaderPath = if (state.shaderActive) {
            appContext?.let { MpvShaderAssetLoader.resolveShaderPath(it, state.shaderPreset) }
        } else {
            null
        }
        if (appliedShaderPath != desiredShaderPath) {
            runCatching { mpv.command("change-list", "glsl-shaders", "clr", "") }
            if (desiredShaderPath != null) {
                runCatching { mpv.command("change-list", "glsl-shaders", "append", desiredShaderPath) }
            }
            appliedShaderPath = desiredShaderPath
            changed = true
        }

        val shadersEnabled = desiredShaderPath != null
        surfaceController.updateShadersActive(shadersEnabled)
        videoRouter.setProcessingRequirementsLocked(
            mpv = mpv,
            debandActive = desiredDeband,
            shadersActive = shadersEnabled,
            inPreloadedHook = inPreloadedHook
        )

        if (changed && !inPreloadedHook) {
            requestImmediateDiagnosticsPoll()
        }
    }

    private fun requestImmediateDiagnosticsPoll() {
        if (!diagnosticsEnabled || disposing || !libWasLoaded || player == null) return
        if (!diagnosticsPollInFlight.compareAndSet(false, true)) return
        operationQueue.launch("pollDiagnostics") {
            try {
                val mpv = player ?: return@launch
                if (!diagnosticsEnabled || disposing) return@launch
                sink.onDiagnostics(collectMpvDiagnostics(mpv))
            } finally {
                diagnosticsPollInFlight.set(false)
            }
        }
    }

    private fun updateStatus(status: PlaybackStatus) {
        if (playbackStatus == status) return
        playbackStatus = status
        refreshRateController?.updatePlaybackActive(status is PlaybackStatus.Playing)
        sink.onPlaybackStatus(status)
    }

    private fun isNotBuffering(): Boolean = playbackStatus !is PlaybackStatus.Buffering

    private fun canChangeTrack(): Boolean = playerInitialized && playbackStatus in arrayOf(PlaybackStatus.Playing, PlaybackStatus.Paused)

    private fun collectMpvDiagnostics(mpv: MpvPlayer): PlayerDiagnostics = diagnosticsCollector.collect(
        sourceLabel = sourceLabel,
        getProperty = mpv::getString,
        preferredDisplayFps = refreshRateController?.currentDisplayRefreshRate?.takeIf { it > 0f }?.toDouble(),
        memoryMb = currentProcessMemoryMb(),
        surfaceSize = surfaceController.currentSurfaceSize,
        displaySize = refreshRateController?.currentDisplayPhysicalSize,
        processingState = latestProcessingState
    )

    companion object {
        const val MPV_VO_MODE_KEY = "mpv-vo-mode"
        const val MPV_VO_MODE_MEDIACODEC = "mediacodec"
        const val MPV_VO_MODE_DEFAULT = MPV_VO_MODE_MEDIACODEC

        private const val HOOK_TIMEOUT_MS = 3_000L
    }
}
