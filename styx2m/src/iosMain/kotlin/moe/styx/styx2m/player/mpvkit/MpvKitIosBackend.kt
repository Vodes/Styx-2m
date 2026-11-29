package moe.styx.styx2m.player.mpvkit

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import moe.styx.common.compose.utils.MpvPreferences
import moe.styx.common.data.MediaPreferences
import moe.styx.common.json
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.Track
import moe.styx.styx2m.misc.toPlayerTrack
import moe.styx.styx2m.player.PlaybackSource
import moe.styx.styx2m.player.PlaybackStatus
import moe.styx.styx2m.player.PlayerBackendCapabilities
import moe.styx.styx2m.player.PlayerBackendId
import moe.styx.styx2m.player.PlayerBackendSink
import moe.styx.styx2m.player.PlayerBackendWithSurface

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
        supportsHttpStreams = true
    )

    private var libWasLoaded = false
    private var playerInitialized = false
    private var isPaused = false
    private var playbackStatus: PlaybackStatus = PlaybackStatus.Idle
    private var pendingLoad: Pair<PlaybackSource, Long>? = null

    override fun load(source: PlaybackSource, startAt: Long) {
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

    override fun showMessage(message: String, durationMillis: Int) {
        if (libWasLoaded) bridge.showMessage(message, durationMillis)
    }

    override fun release() {
        runCatching {
            bridge.onPropertyChange = null
            bridge.onEvent = null
            if (libWasLoaded) bridge.destroy()
        }.onFailure {
            sink.onError("MPV", "Failed to release mpv.", it)
        }
        libWasLoaded = false
        playerInitialized = false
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
                    val paused = value as? Boolean ?: return@letProperty
                    isPaused = paused
                    if (isNotBuffering()) updateStatus(if (paused) PlaybackStatus.Paused else PlaybackStatus.Playing)
                }
                "paused-for-cache" -> {
                    val buffering = value as? Boolean ?: return@letProperty
                    if (playerInitialized) {
                        updateStatus(
                            if (buffering) PlaybackStatus.Buffering
                            else if (isPaused) PlaybackStatus.Paused
                            else PlaybackStatus.Playing
                        )
                    }
                }
                "seeking" -> {
                    val seeking = value as? Boolean ?: return@letProperty
                    if (isNotBuffering()) {
                        updateStatus(
                            if (seeking) PlaybackStatus.Seeking
                            else if (isPaused) PlaybackStatus.Paused
                            else PlaybackStatus.Playing
                        )
                    }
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
                    updateStatus(if (isPaused) PlaybackStatus.Paused else PlaybackStatus.Playing)
                }
                "playback-restart" -> {
                    if (!playerInitialized) {
                        playerInitialized = true
                        bridge.setPaused(false)
                    }
                }
                "end-file" -> updateStatus(PlaybackStatus.EOF)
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

    private fun updateStatus(status: PlaybackStatus) {
        playbackStatus = status
        sink.onPlaybackStatus(status)
    }

    private fun isNotBuffering(): Boolean = playbackStatus !is PlaybackStatus.Buffering

    private fun canChangeTrack(): Boolean {
        return playerInitialized && playbackStatus in arrayOf(PlaybackStatus.Playing, PlaybackStatus.Paused)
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
