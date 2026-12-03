package moe.styx.styx2m.player

import moe.styx.styx2m.misc.Chapter

enum class PlayerBackendId {
    MPV,
    MEDIA3
}

data class PlayerBackendCapabilities(
    val supportsCacheEnd: Boolean = false,
    val supportsChapters: Boolean = false,
    val supportsAudioTrackSelection: Boolean = true,
    val supportsSubtitleTrackSelection: Boolean = true,
    val supportsLocalFiles: Boolean = true,
    val supportsHttpStreams: Boolean = true,
    val supportsPlaybackSpeed: Boolean = false,
    val supportsAspectMode: Boolean = false,
    val supportsSubtitleDelay: Boolean = false,
    val supportsDiagnostics: Boolean = false,
    val supportsDeband: Boolean = false,
    val supportsShaders: Boolean = false
) {
    val hasSettings: Boolean
        get() = supportsDiagnostics ||
            supportsPlaybackSpeed ||
            supportsAspectMode ||
            supportsSubtitleDelay ||
            supportsDeband ||
            supportsShaders
}

interface PlayerBackend {
    val id: PlayerBackendId
    val capabilities: PlayerBackendCapabilities

    fun load(source: PlaybackSource, startAt: Long)
    fun setPlaying(playing: Boolean)
    fun seek(position: Long)
    fun setAudioTrack(id: Int)
    fun setSubtitleTrack(id: Int)
    fun setPlaybackSpeed(speed: Float) = Unit
    fun setAspectMode(mode: VideoAspectMode) = Unit
    fun setSubtitleDelayMs(delayMs: Long) = Unit
    fun setDiagnosticsEnabled(enabled: Boolean) = Unit
    fun setCurrentMediaBitDepthHint(bitDepth: Int?) = Unit
    fun setDebandMode(mode: DebandMode) = Unit
    fun setShaderPreset(preset: ShaderPreset) = Unit
    fun showMessage(message: String, durationMillis: Int = 5000)
    fun release()
}

interface PlayerBackendSink {
    fun onPlaybackStatus(status: PlaybackStatus)
    fun onMediaTitle(title: String)
    fun onProgress(seconds: Long)
    fun onDuration(seconds: Long)
    fun onCacheEnd(seconds: Long)
    fun onPlaybackPercent(percent: Float)
    fun onTracks(tracks: List<PlayerTrack>)
    fun onChapters(chapters: List<Chapter>)
    fun onDiagnostics(diagnostics: PlayerDiagnostics) = Unit
    fun onVideoProcessingState(state: VideoProcessingState) = Unit
    fun onError(source: String, message: String, throwable: Throwable? = null)
}
