package moe.styx.styx2m.player.mpvkit

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import moe.styx.common.compose.utils.MpvPreferences
import moe.styx.common.data.MediaPreferences
import moe.styx.common.json
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.Track
import moe.styx.styx2m.misc.toPlayerTrack
import moe.styx.styx2m.player.*
import platform.UIKit.UIScreen
import platform.darwin.*

class MpvKitIosBackend(
    private val sink: PlayerBackendSink,
    private val bridge: MpvKitPlayerBridge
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

    private val diagnosticsScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var disposed = false
    private var libWasLoaded = false
    private var playerInitialized = false
    private var isPaused = false
    private var isBuffering = false
    private var isSeeking = false
    private var isAtEnd = false
    private var playbackStatus: PlaybackStatus = PlaybackStatus.Idle
    private var pendingLoad: Pair<PlaybackSource, Long>? = null
    private var sourceLabel: String = "Stream"
    private var diagnosticsEnabled = false
    private var diagnosticsJob: Job? = null
    private val diagnosticsCollector = MpvDiagnosticsCollector()

    override fun load(source: PlaybackSource, startAt: Long) {
        sourceLabel = source.diagnosticLabel
        diagnosticsCollector.reset()
        if (!libWasLoaded) {
            pendingLoad = source to startAt
            return
        }

        when (source) {
            is PlaybackSource.LocalFile -> bridge.loadFile(source.path, startAt.toDouble())
            is PlaybackSource.RemoteUrl -> bridge.loadUrl(source.url, startAt.toDouble())
            is PlaybackSource.Unavailable -> showMessage(source.message)
        }
    }

    override fun setPlaying(playing: Boolean) {
        if (libWasLoaded) bridge.setPaused(!playing)
    }

    override fun seek(position: Long) {
        if (playerInitialized) bridge.seekTo(position.toDouble())
    }

    override fun setAudioTrack(id: Int) {
        if (canChangeTrack()) bridge.setAudioTrack(id)
    }

    override fun setSubtitleTrack(id: Int) {
        if (canChangeTrack()) bridge.setSubtitleTrack(id)
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (libWasLoaded) bridge.setSpeed(speed.toDouble())
    }

    override fun setAspectMode(mode: VideoAspectMode) {
        bridge.setAspectMode(mode)
    }

    override fun setSubtitleDelayMs(delayMs: Long) {
        if (libWasLoaded) bridge.setSubtitleDelay(delayMs / 1000.0)
    }

    override fun setDiagnosticsEnabled(enabled: Boolean) {
        diagnosticsEnabled = enabled
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        if (!enabled || disposed) return

        diagnosticsJob = diagnosticsScope.launch {
            while (isActive && diagnosticsEnabled && !disposed) {
                if (libWasLoaded) {
                    val screenFps = UIScreen.mainScreen.maximumFramesPerSecond
                        .toDouble()
                        .takeIf { it > 0.0 }
                    val snapshot = withContext(Dispatchers.Default) {
                        if (!diagnosticsEnabled || disposed || !libWasLoaded) null
                        else diagnosticsCollector.collect(
                            sourceLabel = sourceLabel,
                            getProperty = bridge::getPropertyString,
                            fallbackDisplayFps = screenFps,
                            memoryMb = currentAppMemoryMb()
                        )
                    }
                    if (snapshot != null && diagnosticsEnabled && !disposed) {
                        sink.onDiagnostics(snapshot)
                    }
                }
                delay(DIAGNOSTICS_POLL_MS)
            }
        }
    }

    override fun showMessage(message: String, durationMillis: Int) {
        if (libWasLoaded) bridge.showMessage(message, durationMillis)
    }

    override fun release() {
        disposed = true
        diagnosticsEnabled = false
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        diagnosticsCollector.reset()
        diagnosticsScope.cancel()

        runCatching {
            bridge.onPropertyChange = null
            bridge.onEvent = null
            if (libWasLoaded) bridge.destroy()
        }.onFailure {
            sink.onError("MPV", "Failed to release mpv.", it)
        }
        libWasLoaded = false
        playerInitialized = false
        isPaused = false
        isBuffering = false
        isSeeking = false
        isAtEnd = false
        playbackStatus = PlaybackStatus.Idle
        pendingLoad = null
    }

    @Composable
    override fun RenderSurface(modifier: Modifier, preferences: MediaPreferences?) {
        val options = remember(preferences) { MpvKitOptions.from(preferences) }
        val renderView = remember { bridge.getPlayerView() }
        ensureInitialized(options)

        UIKitView(
            factory = { renderView },
            modifier = modifier.fillMaxSize().onSizeChanged {
                bridge.resizeSurface(it.width, it.height)
            },
            properties = UIKitInteropProperties(isInteractive = false, isNativeAccessibilityEnabled = false)
        )
    }

    private fun ensureInitialized(options: MpvKitOptions) {
        if (libWasLoaded) return

        bridge.onPropertyChange = letProperty@{ name, value ->
            when (name) {
                "time-pos" -> (value as? Double)?.let { sink.onProgress(it.toLong()) }
                "duration" -> (value as? Double)?.let { sink.onDuration(it.toLong()) }
                "demuxer-cache-time" -> (value as? Double)?.let { sink.onCacheEnd(it.toLong()) }
                "percent-pos" -> (value as? Double)?.let { sink.onPlaybackPercent(it.toFloat()) }
                "pause" -> {
                    isPaused = value as? Boolean ?: return@letProperty
                    updateStatus()
                }

                "paused-for-cache" -> {
                    isBuffering = value as? Boolean ?: return@letProperty
                    updateStatus()
                }

                "seeking" -> {
                    isSeeking = value as? Boolean ?: return@letProperty
                    updateStatus()
                }

                "eof-reached" -> {
                    isAtEnd = value as? Boolean ?: return@letProperty
                    updateStatus()
                }

                "metadata/by-key/title" -> (value as? String)?.trim()?.takeIf(String::isNotBlank)?.let(sink::onMediaTitle)
                "track-list" -> {
                    diagnosticsCollector.reset()
                    val raw = value as? String ?: return@letProperty
                    runCatching {
                        sink.onTracks(json.decodeFromString<List<Track>>(raw).map(Track::toPlayerTrack))
                    }.onFailure {
                        sink.onError("MPV", "Failed to parse track-list!", it)
                    }
                }

                "chapter-list" -> {
                    val raw = value as? String ?: return@letProperty
                    runCatching {
                        sink.onChapters(json.decodeFromString<List<Chapter>>(raw))
                    }.onFailure {
                        sink.onError("MPV", "Failed to parse chapter-list!", it)
                    }
                }

                else -> Log.d("MPVKit") { "Property changed - $name: $value" }
            }
        }

        bridge.onEvent = { eventName ->
            when (eventName) {
                "file-loaded" -> {
                    playerInitialized = true
                    isAtEnd = false
                    updateStatus()
                }

                "playback-restart" -> {
                    if (!playerInitialized) {
                        playerInitialized = true
                        bridge.setPaused(false)
                        updateStatus()
                    }
                }

                "end-file" -> {
                    isAtEnd = true
                    updateStatus()
                }

                "error" -> sink.onError("MPV", "MPV playback error.")
                else -> Log.d("MPVKit") { "Event - $eventName" }
            }
        }

        bridge.create(
            hardwareDecoding = options.hardwareDecoding,
            slang = options.slang,
            alang = options.alang,
        )
        libWasLoaded = true
        pendingLoad?.let { (source, startAt) ->
            pendingLoad = null
            load(source, startAt)
        }
    }

    private fun updateStatus() {
        if (!playerInitialized) return
        val status = when {
            isAtEnd -> PlaybackStatus.EOF
            isBuffering -> PlaybackStatus.Buffering
            isSeeking -> PlaybackStatus.Seeking
            isPaused -> PlaybackStatus.Paused
            else -> PlaybackStatus.Playing
        }
        if (status == playbackStatus) return
        playbackStatus = status
        sink.onPlaybackStatus(status)
    }

    private fun canChangeTrack(): Boolean {
        return playerInitialized && playbackStatus in arrayOf(PlaybackStatus.Playing, PlaybackStatus.Paused)
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun currentAppMemoryMb(): Double? = memScoped {
        val info = alloc<task_vm_info_data_t>()
        val count = alloc<mach_msg_type_number_tVar>()
        count.value = (sizeOf<task_vm_info_data_t>() / sizeOf<IntVar>()).toUInt()
        val result = task_info(
            mach_task_self_,
            TASK_VM_INFO.toUInt(),
            info.ptr.reinterpret(),
            count.ptr
        )
        if (result == KERN_SUCCESS) {
            info.phys_footprint.toDouble() / (1024.0 * 1024.0)
        } else {
            null
        }
    }
}

private data class MpvKitOptions(
    val hardwareDecoding: Boolean,
    val slang: String,
    val alang: String,
) {
    companion object {
        fun from(mediaPreferences: MediaPreferences?): MpvKitOptions {
            val pref = MpvPreferences.getOrDefault()
            return MpvKitOptions(
                hardwareDecoding = pref.hwDecoding,
                slang = pref.getSlangArg(mediaPreferences),
                alang = pref.getAlangArg(mediaPreferences),
            )
        }
    }
}
