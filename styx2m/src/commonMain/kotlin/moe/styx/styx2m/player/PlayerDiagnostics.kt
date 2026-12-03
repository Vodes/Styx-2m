package moe.styx.styx2m.player

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal const val DIAGNOSTICS_POLL_MS = 1_500L

internal fun formatFixed(value: Double, decimals: Int): String {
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

internal fun formatBitrate(bps: Double): String {
    if (bps <= 0.0) return "0 kbps"
    return if (bps >= 1_000_000.0) {
        "${formatFixed(bps / 1_000_000.0, 1)} Mbps"
    } else {
        "${formatFixed(bps / 1_000.0, 0)} kbps"
    }
}

internal fun formatDisplayFps(fps: Double): String =
    if (abs(fps - fps.roundToInt()) < 0.05) "${fps.roundToInt()}" else formatFixed(fps, 2)

internal fun Pair<Int, Int>.toDimensionString(): String = "${first}x$second"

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
    val format: String? = null,
    val matrix: String? = null,
    val primaries: String? = null,
    val transfer: String? = null
) {
    fun hasData(): Boolean =
        !pixelFormat.isNullOrBlank() || !format.isNullOrBlank() || !matrix.isNullOrBlank() ||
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

data class RenderDiagnostics(
    val surface: String? = null,
    val videoOutput: String? = null,
    val display: String? = null,
    val deband: String? = null,
    val shader: String? = null
) {
    fun hasData(): Boolean =
        !surface.isNullOrBlank() || !videoOutput.isNullOrBlank() || !display.isNullOrBlank() ||
            !deband.isNullOrBlank() || !shader.isNullOrBlank()
}

data class PlayerDiagnostics(
    val video: VideoDiagnostics? = null,
    val audio: AudioDiagnostics? = null,
    val color: ColorDiagnostics? = null,
    val hdr: HdrDiagnostics? = null,
    val performance: PerformanceDiagnostics? = null,
    val render: RenderDiagnostics? = null,
    val buffer: BufferDiagnostics? = null,
    val app: AppDiagnostics? = null
) {
    fun hasData(): Boolean =
        video?.hasData() == true ||
            audio?.hasData() == true ||
            color?.hasData() == true ||
            hdr?.hasData() == true ||
            performance?.hasData() == true ||
            render?.hasData() == true ||
            buffer?.hasData() == true ||
            app?.hasData() == true
}
