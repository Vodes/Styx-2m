package moe.styx.styx2m.player.mpv

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.edde746.mpv.EndFileReason
import com.edde746.mpv.GlCapabilities
import com.edde746.mpv.LogLevel
import com.edde746.mpv.MpvEvent
import com.edde746.mpv.MpvPlaceholderSurface
import com.edde746.mpv.MpvPlayer
import com.edde746.mpv.PropertyChange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import moe.styx.common.data.MediaPreferences
import moe.styx.common.json
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.Track
import moe.styx.styx2m.misc.toPlayerTrack
import moe.styx.styx2m.player.PlaybackSource
import moe.styx.styx2m.player.PlaybackStatus
import moe.styx.styx2m.player.PlayerBackendCapabilities
import moe.styx.styx2m.player.PlayerBackendId
import moe.styx.styx2m.player.PlayerBackendSink
import moe.styx.styx2m.player.PlayerBackendWithSurface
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
        supportsHttpStreams = true
    )

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val operationQueue = MpvOperationQueue()
    private val initStarted = AtomicBoolean(false)

    @Volatile private var disposing = false
    @Volatile private var playerInitialized = false
    @Volatile private var libWasLoaded = false
    @Volatile private var isPaused = false
    @Volatile private var playbackStatus: PlaybackStatus = PlaybackStatus.Idle
    @Volatile private var pendingLoad: Pair<PlaybackSource, Long>? = null
    @Volatile private var player: MpvPlayer? = null

    private val surfaceController: MpvAndroidSurfaceController = MpvAndroidSurfaceController(
        operationQueue = operationQueue,
        isDisposing = { disposing },
        currentPlayer = { player },
        isPlaneActive = { videoRouter.isPlaneActive },
        isPlaneRequested = { videoRouter.isPlaneRequested }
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

                    "hwdec-current" -> videoRouter.onHwdecCurrentChanged(change.value)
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

        val appContext = context.applicationContext
        val sessionConfig = MpvSessionConfig.capture(context, preferences, dualSurfaceEnabled)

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
        mpv.command("set", "start", "$startAt")
        mpv.command("loadfile", pathOrUrl, "replace")
    }

    private fun updateStatus(status: PlaybackStatus) {
        playbackStatus = status
        sink.onPlaybackStatus(status)
    }

    private fun isNotBuffering(): Boolean = playbackStatus !is PlaybackStatus.Buffering

    private fun canChangeTrack(): Boolean {
        return playerInitialized && playbackStatus in arrayOf(PlaybackStatus.Playing, PlaybackStatus.Paused)
    }

    companion object {
        const val MPV_VO_MODE_KEY = "mpv-vo-mode"
        const val MPV_VO_MODE_GL = "gl"
        const val MPV_VO_MODE_MEDIACODEC = "mediacodec"
        const val MPV_VO_MODE_DEFAULT = MPV_VO_MODE_GL

        private const val HOOK_TIMEOUT_MS = 3_000L
    }
}
