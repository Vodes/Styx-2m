package moe.styx.styx2m.player

enum class VideoAspectMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    STRETCH("Stretch")
}

data class VideoDiagnostics(
    val codec: String? = null,
    val resolution: String? = null,
    val fps: String? = null,
    val bitrate: String? = null,
    val decoder: String? = null,
    val vo: String? = null,
    val aspect: String? = null
) {
    fun hasData(): Boolean =
        listOf(codec, resolution, fps, bitrate, decoder, vo, aspect).any { !it.isNullOrBlank() }
}

data class AudioDiagnostics(
    val codec: String? = null,
    val sampleRate: String? = null,
    val channels: String? = null,
    val bitrate: String? = null
) {
    fun hasData(): Boolean =
        listOf(codec, sampleRate, channels, bitrate).any { !it.isNullOrBlank() }
}

data class ColorDiagnostics(
    val pixelFormat: String? = null,
    val matrix: String? = null,
    val primaries: String? = null,
    val transfer: String? = null
) {
    fun hasData(): Boolean =
        listOf(pixelFormat, matrix, primaries, transfer).any { !it.isNullOrBlank() }
}

data class HdrDiagnostics(
    val maxLuma: String? = null,
    val minLuma: String? = null,
    val maxCll: String? = null,
    val maxFall: String? = null
) {
    fun hasData(): Boolean =
        listOf(maxLuma, minLuma, maxCll, maxFall).any { !it.isNullOrBlank() }
}

data class PerformanceDiagnostics(
    val renderFps: String? = null,
    val displayFps: String? = null,
    val avSync: String? = null,
    val droppedFrames: String? = null
) {
    fun hasData(): Boolean =
        listOf(renderFps, displayFps, avSync, droppedFrames).any { !it.isNullOrBlank() }
}

data class BufferDiagnostics(
    val duration: String? = null,
    val cacheUsed: String? = null,
    val cacheLimit: String? = null,
    val speed: String? = null
) {
    fun hasData(): Boolean =
        listOf(duration, cacheUsed, cacheLimit, speed).any { !it.isNullOrBlank() }
}

data class AppDiagnostics(
    val player: String? = null,
    val source: String? = null,
    val memory: String? = null
) {
    fun hasData(): Boolean =
        listOf(player, source, memory).any { !it.isNullOrBlank() }
}

data class PlayerDiagnostics(
    val video: VideoDiagnostics? = null,
    val audio: AudioDiagnostics? = null,
    val color: ColorDiagnostics? = null,
    val hdr: HdrDiagnostics? = null,
    val performance: PerformanceDiagnostics? = null,
    val buffer: BufferDiagnostics? = null,
    val app: AppDiagnostics? = null
) {
    fun hasData(): Boolean =
        video?.hasData() == true ||
                audio?.hasData() == true ||
                color?.hasData() == true ||
                hdr?.hasData() == true ||
                performance?.hasData() == true ||
                buffer?.hasData() == true ||
                app?.hasData() == true
}
