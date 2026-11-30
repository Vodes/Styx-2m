package moe.styx.styx2m.player.mpvkit

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import moe.styx.common.compose.utils.MpvPreferences
import moe.styx.common.data.MediaPreferences
import moe.styx.common.json
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.Track
import moe.styx.styx2m.misc.toPlayerTrack
import moe.styx.styx2m.player.*
import platform.UIKit.UIScreen
import platform.darwin.KERN_SUCCESS
import platform.darwin.TASK_VM_INFO
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.task_info
import platform.darwin.task_vm_info_data_t
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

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
                        else collectMpvDiagnostics(screenFps)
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
            update = {
                it.setNeedsLayout()
                it.layoutIfNeeded()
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

    private fun collectMpvDiagnostics(fallbackDisplayFps: Double?): PlayerDiagnostics {
        fun prop(name: String): String? =
            runCatching { bridge.getPropertyString(name)?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()

        fun propDouble(name: String): Double? = prop(name)?.toDoubleOrNull()?.takeIf { it.isFinite() }
        fun propLong(name: String): Long? = prop(name)?.toLongOrNull() ?: propDouble(name)?.toLong()

        val videoCodec = prop("video-codec")?.uppercase()
            ?: prop("video-format")?.uppercase()
        val w = propLong("video-params/w")
        val h = propLong("video-params/h")
        val resolution = if (w != null && h != null && w > 0 && h > 0) "${w}x${h}" else null
        val containerFps = propDouble("container-fps")
        val videoBitrate = propDouble("video-bitrate")?.let(::formatBitrate)
        val hwdec = prop("hwdec-current")?.let { if (it == "no") "software" else it }
        val activeVo = prop("current-vo")
        val aspect = prop("video-params/aspect-name")

        val audioCodec = prop("audio-codec-name")?.uppercase()
        val sampleRate = propDouble("audio-params/samplerate")?.let { "${formatFixed(it / 1000.0, 1)} kHz" }
        val channels = prop("audio-params/hr-channels") ?: prop("audio-params/channels")
        val audioBitrate = propDouble("audio-bitrate")?.let(::formatBitrate)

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
                minLuma = minLuma?.let { "${formatFixed(it, 4)} cd/m²" },
                maxCll = maxCll?.let { "${it.roundToInt()} cd/m²" },
                maxFall = maxFall?.let { "${it.roundToInt()} cd/m²" }
            )
        } else {
            null
        }

        val renderFps = propDouble("estimated-vf-fps")?.let { formatFixed(it, 2) }
        val displayFpsVal = propDouble("display-fps")?.takeIf { it > 0.0 } ?: fallbackDisplayFps
        val displayFps = displayFpsVal?.let {
            if (abs(it - it.roundToInt()) < 0.05) "${it.roundToInt()}" else formatFixed(it, 2)
        }
        val avSync = propDouble("avsync")?.let { "${(it * 1000.0).roundToInt()}ms" }
        val dropped = ((propLong("frame-drop-count") ?: 0L) + (propLong("decoder-frame-drop-count") ?: 0L)).toString()

        val cacheDuration = propDouble("demuxer-cache-duration")?.let { "${formatFixed(it, 1)}s" }
        var cacheUsedMb: String? = null
        var cacheSpeed: String? = null
        prop("demuxer-cache-state")?.let { rawState ->
            runCatching {
                val obj = json.parseToJsonElement(rawState) as? JsonObject ?: return@runCatching
                val fwBytes = obj["fw-bytes"]?.jsonPrimitive?.longOrNull
                val totalBytes = obj["total-bytes"]?.jsonPrimitive?.longOrNull ?: fwBytes
                if (totalBytes != null && totalBytes >= 0L) {
                    cacheUsedMb = "${formatFixed(totalBytes / (1024.0 * 1024.0), 1)} MB"
                }
                val speedBytes = obj["raw-input-rate"]?.jsonPrimitive?.doubleOrNull
                if (speedBytes != null && speedBytes > 0.0) {
                    cacheSpeed = "${formatFixed(speedBytes / (1024.0 * 1024.0), 1)} MB/s"
                }
            }
        }
        val cacheLimit = propLong("demuxer-max-bytes")?.let { "${formatFixed(it / (1024.0 * 1024.0), 1)} MB" }
        val usedMemMb = currentAppMemoryMb()

        return PlayerDiagnostics(
            video = VideoDiagnostics(
                codec = videoCodec,
                resolution = resolution,
                fps = containerFps?.let { formatFixed(it, 2) },
                bitrate = videoBitrate,
                decoder = hwdec,
                vo = activeVo,
                aspect = aspect
            ),
            audio = AudioDiagnostics(
                codec = audioCodec,
                sampleRate = sampleRate,
                channels = channels,
                bitrate = audioBitrate
            ),
            color = ColorDiagnostics(
                pixelFormat = pixelFmt,
                matrix = matrix,
                primaries = primaries,
                transfer = transfer
            ),
            hdr = hdrDiagnostics,
            performance = PerformanceDiagnostics(
                renderFps = renderFps,
                displayFps = displayFps,
                avSync = avSync,
                droppedFrames = dropped
            ),
            buffer = BufferDiagnostics(
                duration = cacheDuration,
                cacheUsed = cacheUsedMb,
                cacheLimit = cacheLimit,
                speed = cacheSpeed
            ),
            app = AppDiagnostics(
                player = if (activeVo != null) "MPV ($activeVo)" else "MPV",
                source = sourceLabel,
                memory = usedMemMb?.let { "${formatFixed(it, 1)} MB" }
            )
        )
    }

    private fun formatBitrate(bps: Double): String {
        if (bps <= 0.0) return "0 kbps"
        return if (bps >= 1_000_000.0) {
            "${formatFixed(bps / 1_000_000.0, 1)} Mbps"
        } else {
            "${formatFixed(bps / 1_000.0, 0)} kbps"
        }
    }

    private fun formatFixed(value: Double, decimals: Int): String {
        if (!value.isFinite()) return "0"
        if (decimals <= 0) return value.roundToLong().toString()
        var scale = 1L
        repeat(decimals) { scale *= 10L }
        val scaled = (value * scale).roundToLong()
        val sign = if (scaled < 0L) "-" else ""
        val absScaled = abs(scaled)
        val whole = absScaled / scale
        val frac = (absScaled % scale).toString().padStart(decimals, '0')
        return "$sign$whole.$frac"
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

    companion object {
        private const val DIAGNOSTICS_POLL_MS = 1_500L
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
