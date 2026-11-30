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
        !codec.isNullOrBlank() || !resolution.isNullOrBlank() || !fps.isNullOrBlank() ||
                !bitrate.isNullOrBlank() || !decoder.isNullOrBlank() || !vo.isNullOrBlank() ||
                !aspect.isNullOrBlank()
}

data class AudioDiagnostics(
    val codec: String? = null,
    val sampleRate: String? = null,
    val channels: String? = null,
    val bitrate: String? = null
) {
    fun hasData(): Boolean =
        !codec.isNullOrBlank() || !sampleRate.isNullOrBlank() ||
                !channels.isNullOrBlank() || !bitrate.isNullOrBlank()
}

data class ColorDiagnostics(
    val pixelFormat: String? = null,
    val matrix: String? = null,
    val primaries: String? = null,
    val transfer: String? = null
) {
    fun hasData(): Boolean =
        !pixelFormat.isNullOrBlank() || !matrix.isNullOrBlank() ||
                !primaries.isNullOrBlank() || !transfer.isNullOrBlank()
}

data class HdrDiagnostics(
    val maxLuma: String? = null,
    val minLuma: String? = null,
    val maxCll: String? = null,
    val maxFall: String? = null
) {
    fun hasData(): Boolean =
        !maxLuma.isNullOrBlank() || !minLuma.isNullOrBlank() ||
                !maxCll.isNullOrBlank() || !maxFall.isNullOrBlank()
}

data class PerformanceDiagnostics(
    val renderFps: String? = null,
    val displayFps: String? = null,
    val avSync: String? = null,
    val droppedFrames: String? = null
) {
    fun hasData(): Boolean =
        !renderFps.isNullOrBlank() || !displayFps.isNullOrBlank() ||
                !avSync.isNullOrBlank() || !droppedFrames.isNullOrBlank()
}

data class BufferDiagnostics(
    val duration: String? = null,
    val cacheUsed: String? = null,
    val cacheLimit: String? = null,
    val speed: String? = null
) {
    fun hasData(): Boolean =
        !duration.isNullOrBlank() || !cacheUsed.isNullOrBlank() ||
                !cacheLimit.isNullOrBlank() || !speed.isNullOrBlank()
}

data class AppDiagnostics(
    val player: String? = null,
    val source: String? = null,
    val memory: String? = null
) {
    fun hasData(): Boolean =
        !player.isNullOrBlank() || !source.isNullOrBlank() || !memory.isNullOrBlank()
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
