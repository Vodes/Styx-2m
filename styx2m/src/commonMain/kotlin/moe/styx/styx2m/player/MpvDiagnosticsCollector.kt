package moe.styx.styx2m.player

import kotlinx.serialization.json.*
import moe.styx.common.json
import kotlin.concurrent.Volatile
import kotlin.math.roundToInt

internal class MpvDiagnosticsCollector {
    private data class CachedStaticMpvDiagnostics(
        val videoCodec: String?,
        val videoWidth: Long?,
        val videoHeight: Long?,
        val resolution: String?,
        val containerFps: String?,
        val audioCodec: String?,
        val sampleRate: String?,
        val channels: String?,
        val cacheLimit: String?
    )

    private data class OsdDimensions(
        val width: Int,
        val height: Int,
        val drawnWidth: Int,
        val drawnHeight: Int
    )

    private data class VoPassInfo(
        val desc: String,
        val avgNs: Long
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
        memoryMb: Double? = null,
        surfaceSize: Pair<Int, Int>? = null,
        displaySize: Pair<Int, Int>? = null,
        processingState: VideoProcessingState? = null
    ): PlayerDiagnostics {
        fun prop(name: String): String? = runCatching { getProperty(name)?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
        fun propDouble(name: String): Double? = prop(name)?.toDoubleOrNull()?.takeIf { it.isFinite() }
        fun propLong(name: String): Long? = prop(name)?.toLongOrNull() ?: propDouble(name)?.toLong()

        val staticMeta = cachedStatic ?: run {
            val videoCodec = prop("video-codec")?.uppercase()
                ?: prop("video-format")?.uppercase()
            val w = propLong("video-params/w")
            val h = propLong("video-params/h")
            val resolution = if (w != null && h != null && w > 0 && h > 0) "${w}x$h" else null
            val containerFps = propDouble("container-fps")?.let { formatFixed(it, 2) }

            val audioCodec = prop("audio-codec-name")?.uppercase()
            val sampleRate = propDouble("audio-params/samplerate")?.let { "${formatFixed(it / 1000.0, 1)} kHz" }
            val channels = prop("audio-params/hr-channels") ?: prop("audio-params/channels")
            val cacheLimit = propLong("demuxer-max-bytes")?.let { "${formatFixed(it / (1024.0 * 1024.0), 1)} MB" }

            CachedStaticMpvDiagnostics(
                videoCodec = videoCodec,
                videoWidth = w,
                videoHeight = h,
                resolution = resolution,
                containerFps = containerFps,
                audioCodec = audioCodec,
                sampleRate = sampleRate,
                channels = channels,
                cacheLimit = cacheLimit
            ).also {
                // Only cache once media metadata has actually populated.
                if (videoCodec != null && resolution != null) {
                    cachedStatic = it
                }
            }
        }

        // Dynamic playback/render properties must be read live so VO, hwdec, color, surface, deband, and shader changes appear immediately.
        val rawHwdec = prop("hwdec-current")
        val hwdec = rawHwdec?.let { if (it == "no") "software" else it }
        val activeVo = prop("current-vo")
        val aspect = prop("video-params/aspect-name")
        val pixelFmt = prop("video-params/hw-pixelformat") ?: prop("video-params/pixelformat")

        val isDvP5 = processingState?.dolbyVisionProfile == 5
        val rawMatrix = prop("video-params/colormatrix")
        val rawPrimaries = prop("video-params/primaries")
        val rawTransfer = prop("video-params/gamma")
        // Profile 5 DV uses proprietary IPTPQc2 with unspecified HEVC VUI, so mpv/MediaCodec defaults to bt.709/bt.1886.
        val matrix = if (isDvP5 && (rawMatrix == null || rawMatrix.equals("auto", true) || rawMatrix.equals("bt.709", true))) {
            "dolbyvision"
        } else {
            rawMatrix
        }
        val primaries = if (isDvP5 && (rawPrimaries == null || rawPrimaries.equals("auto", true) || rawPrimaries.equals("bt.709", true))) {
            "bt.2020"
        } else {
            rawPrimaries
        }
        val transfer = if (isDvP5 && (rawTransfer == null || rawTransfer.equals("auto", true) || rawTransfer.equals("bt.1886", true))) {
            "pq"
        } else {
            rawTransfer
        }
        val colorFormat = when {
            processingState?.isDolbyVision == true ->
                processingState.dolbyVisionProfile?.let { "Dolby Vision (P$it)" } ?: "Dolby Vision"

            transfer?.contains("pq", ignoreCase = true) == true -> "HDR (PQ)"

            transfer?.contains("hlg", ignoreCase = true) == true -> "HLG"

            else -> null
        }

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

        val videoBitrate = propDouble("video-bitrate")?.let(::formatBitrate)
        val audioBitrate = propDouble("audio-bitrate")?.let(::formatBitrate)

        val renderFps = propDouble("estimated-vf-fps")?.let { formatFixed(it, 2) }
        val displayFpsVal = preferredDisplayFps?.takeIf { it > 0.0 }
            ?: propDouble("display-fps")?.takeIf { it > 0.0 }
            ?: fallbackDisplayFps?.takeIf { it > 0.0 }
        val displayFps = displayFpsVal?.let(::formatDisplayFps)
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

        val isGlVo = activeVo == "gpu" || activeVo == "gpu-next"
        val osdDims = parseOsdDimensions(prop("osd-dimensions"))
        val osdSizeStr = osdDims?.let { "${it.width}x${it.height}" }
        val viewSurfaceStr = surfaceSize?.toDimensionString()
        val surfaceStr = when {
            isGlVo -> osdSizeStr ?: viewSurfaceStr
            activeVo == "mediacodec" -> staticMeta.resolution?.let { "$it (direct)" } ?: viewSurfaceStr ?: osdSizeStr
            else -> viewSurfaceStr ?: osdSizeStr
        }
        val drawnStr = if (isGlVo && osdDims != null && osdDims.drawnWidth > 0 && osdDims.drawnHeight > 0) {
            "${osdDims.drawnWidth}x${osdDims.drawnHeight}".takeIf { it != surfaceStr }
        } else {
            null
        }
        val displayStr = displaySize?.toDimensionString()

        val passes = if (isGlVo) parseVoPasses(prop("vo-passes")) else emptyList()
        val debandStatus = processingState?.let { state ->
            formatDebandStatus(
                state = state,
                activeVo = activeVo,
                isGlVo = isGlVo,
                mpvDebandEnabled = prop("deband") == "yes",
                iterations = prop("deband-iterations")
            )
        }
        val shaderStatus = processingState?.let { state ->
            val targetW = osdDims?.drawnWidth?.takeIf { it > 0 } ?: surfaceSize?.first ?: 0
            val targetH = osdDims?.drawnHeight?.takeIf { it > 0 } ?: surfaceSize?.second ?: 0
            formatShaderStatus(
                state = state,
                activeVo = activeVo,
                isGlVo = isGlVo,
                rawHwdec = rawHwdec,
                loadedShaders = prop("glsl-shaders"),
                passes = passes,
                videoW = staticMeta.videoWidth ?: 0L,
                videoH = staticMeta.videoHeight ?: 0L,
                outputW = targetW,
                outputH = targetH
            )
        }

        val renderDiagnostics = RenderDiagnostics(
            surface = surfaceStr,
            videoOutput = drawnStr,
            display = displayStr,
            deband = debandStatus,
            shader = shaderStatus
        ).takeIf { it.hasData() }

        return PlayerDiagnostics(
            video = VideoDiagnostics(
                codec = staticMeta.videoCodec,
                resolution = staticMeta.resolution,
                fps = staticMeta.containerFps,
                bitrate = videoBitrate,
                decoder = hwdec,
                vo = activeVo,
                aspect = aspect
            ),
            audio = AudioDiagnostics(
                codec = staticMeta.audioCodec,
                sampleRate = staticMeta.sampleRate,
                channels = staticMeta.channels,
                bitrate = audioBitrate
            ),
            color = ColorDiagnostics(
                pixelFormat = pixelFmt,
                format = colorFormat,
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
            render = renderDiagnostics,
            buffer = BufferDiagnostics(
                duration = cacheDuration,
                cacheUsed = cacheUsedMb,
                cacheLimit = staticMeta.cacheLimit,
                speed = cacheSpeed
            ),
            app = AppDiagnostics(
                player = if (activeVo != null) "MPV ($activeVo)" else "MPV",
                source = sourceLabel,
                memory = memoryMb?.let { "${formatFixed(it, 1)} MB" }
            )
        )
    }

    private fun parseOsdDimensions(raw: String?): OsdDimensions? {
        if (raw.isNullOrBlank()) return null
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val w = obj["w"]?.jsonPrimitive?.intOrNull ?: return null
        val h = obj["h"]?.jsonPrimitive?.intOrNull ?: return null
        if (w <= 0 || h <= 0) return null
        val ml = obj["ml"]?.jsonPrimitive?.intOrNull ?: 0
        val mr = obj["mr"]?.jsonPrimitive?.intOrNull ?: 0
        val mt = obj["mt"]?.jsonPrimitive?.intOrNull ?: 0
        val mb = obj["mb"]?.jsonPrimitive?.intOrNull ?: 0
        return OsdDimensions(
            width = w,
            height = h,
            drawnWidth = (w - ml - mr).coerceAtLeast(0),
            drawnHeight = (h - mt - mb).coerceAtLeast(0)
        )
    }

    private fun parseVoPasses(raw: String?): List<VoPassInfo> {
        if (raw.isNullOrBlank()) return emptyList()
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        for (bucket in listOf("fresh", "redraw")) {
            val arr = obj[bucket] as? JsonArray ?: continue
            val parsed = arr.mapNotNull { entry ->
                val pass = entry as? JsonObject ?: return@mapNotNull null
                val desc = pass["desc"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                VoPassInfo(desc = desc, avgNs = pass["avg"]?.jsonPrimitive?.longOrNull ?: 0L)
            }
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    private fun formatDebandStatus(
        state: VideoProcessingState,
        activeVo: String?,
        isGlVo: Boolean,
        mpvDebandEnabled: Boolean,
        iterations: String?
    ): String = when {
        state.debandMode == DebandMode.OFF && !mpvDebandEnabled -> "Off"

        state.isDolbyVision && state.debandMode != DebandMode.OFF -> "Skipped (DV)"

        state.debandMode == DebandMode.AUTO && !state.debandActive ->
            state.effectiveBitDepth?.let { "Auto (Off · ${it}b)" } ?: "Auto (Off)"

        !isGlVo && activeVo != null -> "Inactive ($activeVo)"

        !mpvDebandEnabled -> "Inactive"

        else -> {
            val prefix = if (state.debandMode == DebandMode.AUTO) "Auto · " else ""
            val iter = iterations?.let { " ($it×)" }.orEmpty()
            "${prefix}On$iter"
        }
    }

    private fun formatShaderStatus(
        state: VideoProcessingState,
        activeVo: String?,
        isGlVo: Boolean,
        rawHwdec: String?,
        loadedShaders: String?,
        passes: List<VoPassInfo>,
        videoW: Long,
        videoH: Long,
        outputW: Int,
        outputH: Int
    ): String {
        val preset = state.shaderPreset
        if (!preset.isEnabled && loadedShaders.isNullOrBlank()) return "Off"
        if (state.isDolbyVision && preset.isEnabled) return "${preset.shortLabel} (Skipped: DV)"
        if (state.shaderSkippedForHdr) return "${preset.shortLabel} (Skipped: HDR)"
        if (!isGlVo && activeVo != null) return "${preset.shortLabel} (Inactive: $activeVo)"
        if (loadedShaders.isNullOrBlank()) return "${preset.shortLabel} (Not loaded)"

        val prefix = preset.passDescPrefix
        val matching = if (prefix != null) passes.filter { it.desc.startsWith(prefix, ignoreCase = true) } else emptyList()
        if (matching.isNotEmpty()) {
            val avgMs = matching.sumOf { it.avgNs } / 1_000_000.0
            return if (avgMs >= 0.05) "${preset.shortLabel} (${formatFixed(avgMs, 1)}ms)" else "${preset.shortLabel} (Active)"
        }
        if (rawHwdec == "mediacodec") return "${preset.shortLabel} (No LUMA)"
        if (videoW > 0L && videoH > 0L && outputW > 0 && outputH > 0) {
            if (preset.isArtCnn && (outputW.toDouble() / videoW <= 1.3 || outputH.toDouble() / videoH <= 1.3)) {
                return "${preset.shortLabel} (Idle: ≤1.3×)"
            }
            if (preset == ShaderPreset.NVSCALER && outputW.toLong() * outputH <= videoW * videoH) {
                return "${preset.shortLabel} (Idle: 1×)"
            }
        }
        return if (passes.isEmpty()) "${preset.shortLabel} (Loaded)" else "${preset.shortLabel} (Not running)"
    }
}
