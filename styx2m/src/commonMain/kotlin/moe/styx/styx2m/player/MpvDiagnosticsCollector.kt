package moe.styx.styx2m.player

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import moe.styx.common.json
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.roundToInt

internal class MpvDiagnosticsCollector {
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
    private var cachedStatic: CachedStaticMpvDiagnostics? = null

    fun reset() {
        cachedStatic = null
    }

    fun collect(
        sourceLabel: String,
        getProperty: (String) -> String?,
        preferredDisplayFps: Double? = null,
        fallbackDisplayFps: Double? = null,
        memoryMb: Double? = null
    ): PlayerDiagnostics {
        fun prop(name: String): String? = runCatching { getProperty(name)?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
        fun propDouble(name: String): Double? = prop(name)?.toDoubleOrNull()?.takeIf { it.isFinite() }
        fun propLong(name: String): Long? = prop(name)?.toLongOrNull() ?: propDouble(name)?.toLong()

        val staticMeta = cachedStatic ?: run {
            val videoCodec = prop("video-codec")?.uppercase()
                ?: prop("video-format")?.uppercase()
            val w = propLong("video-params/w")
            val h = propLong("video-params/h")
            val resolution = if (w != null && h != null && w > 0 && h > 0) "${w}x${h}" else null
            val containerFps = propDouble("container-fps")?.let { formatFixed(it, 2) }
            val hwdec = prop("hwdec-current")?.let { if (it == "no") "software" else it }
            val activeVo = prop("current-vo")
            val aspect = prop("video-params/aspect-name")

            val audioCodec = prop("audio-codec-name")?.uppercase()
            val sampleRate = propDouble("audio-params/samplerate")?.let { "${formatFixed(it / 1000.0, 1)} kHz" }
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
                    minLuma = minLuma?.let { "${formatFixed(it, 4)} cd/m²" },
                    maxCll = maxCll?.let { "${it.roundToInt()} cd/m²" },
                    maxFall = maxFall?.let { "${it.roundToInt()} cd/m²" }
                )
            } else {
                null
            }
            val cacheLimit = propLong("demuxer-max-bytes")?.let { "${formatFixed(it / (1024.0 * 1024.0), 1)} MB" }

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
                    cachedStatic = it
                }
            }
        }

        val videoBitrate = propDouble("video-bitrate")?.let(::formatBitrate)
        val audioBitrate = propDouble("audio-bitrate")?.let(::formatBitrate)

        val renderFps = propDouble("estimated-vf-fps")?.let { formatFixed(it, 2) }
        val displayFpsVal = preferredDisplayFps?.takeIf { it > 0.0 }
            ?: propDouble("display-fps")?.takeIf { it > 0.0 }
            ?: fallbackDisplayFps?.takeIf { it > 0.0 }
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
                memory = memoryMb?.let { "${formatFixed(it, 1)} MB" }
            )
        )
    }
}
