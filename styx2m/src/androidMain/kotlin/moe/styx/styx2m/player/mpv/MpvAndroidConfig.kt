package moe.styx.styx2m.player.mpv

import android.content.Context
import android.os.Build
import android.view.Display
import android.view.WindowManager
import com.edde746.mpv.GpuVoPolicy
import com.edde746.mpv.MpvPlayer
import com.edde746.mpv.MpvPlayerConfig
import com.edde746.mpv.PropertyFormat
import com.russhwolf.settings.get
import kotlinx.serialization.json.*
import moe.styx.common.compose.AppContextImpl.appConfig
import moe.styx.common.compose.settings
import moe.styx.common.compose.utils.MpvPreferences
import moe.styx.common.data.MediaPreferences
import moe.styx.common.extension.eqI
import moe.styx.common.json
import moe.styx.common.util.Log
import moe.styx.common.util.SYSTEMFILES
import moe.styx.styx2m.R
import okio.Path.Companion.toPath
import java.io.FileOutputStream

internal data class MpvSessionConfig(
    val usesMediaCodecVo: Boolean,
    val glFallbackDriver: String,
    val baseHwdec: String,
    val isTv: Boolean,
    val displayRefreshRate: Float?,
    val displaySupportsDv: Boolean,
    val preferences: MpvPreferences,
    val mediaPreferences: MediaPreferences?
) {
    companion object {
        fun resolveDualSurfaceMode(): Boolean {
            val voMode = settings[MpvAndroidBackend.MPV_VO_MODE_KEY, MpvAndroidBackend.MPV_VO_MODE_DEFAULT]
            val hwdecSetting = settings["hwdec", "copy"]
            return voMode == MpvAndroidBackend.MPV_VO_MODE_MEDIACODEC && hwdecSetting != "no"
        }

        fun capture(
            context: Context,
            mediaPreferences: MediaPreferences?,
            dualSurfaceEnabled: Boolean
        ): MpvSessionConfig {
            val display = currentDisplay(context)
            val pref = MpvPreferences.getOrDefault()
            val hwdecSetting = settings["hwdec", "copy"]
            val baseHwdec = if (dualSurfaceEnabled) {
                "mediacodec"
            } else {
                when (hwdecSetting) {
                    "yes" -> "mediacodec"
                    "copy" -> "mediacodec-copy"
                    else -> "no"
                }
            }
            return MpvSessionConfig(
                usesMediaCodecVo = dualSurfaceEnabled,
                glFallbackDriver = pref.videoOutputDriver.ifBlank { "gpu" },
                baseHwdec = baseHwdec,
                isTv = settings["is-tv", false],
                displayRefreshRate = if (dualSurfaceEnabled) display?.mode?.refreshRate?.takeIf { it > 0f } else null,
                displaySupportsDv = displaySupportsDolbyVision(display),
                preferences = pref,
                mediaPreferences = mediaPreferences
            )
        }
    }
}

internal data class InitialRenderState(
    val initialGlVo: String,
    val cheapRenderTierApplied: Boolean,
    val initialDecoderOptions: String?
)

internal data class PendingVideoTrackInfo(
    val codec: String?,
    val codecProfile: String?,
    val doviProfile: Int?
)

internal fun MpvPlayerConfig.applyMpvInitialOptions(
    config: MpvSessionConfig,
    configDir: String,
    hasTextureNorm16: Boolean
): InitialRenderState {
    val pref = config.preferences
    setOption("config", "yes")
    setOption("config-dir", configDir)
    setOption("profile", pref.getPlatformProfile())
    if (pref.profile == "normal") {
        setOption("scale", "catmull_rom")
        setOption("cscale", "bilinear")
        setOption("dscale", "bilinear")
    }

    setOption("dither", if (pref.profile == "high") "fruit" else "ordered")
    setOption("gpu-api", pref.gpuAPI)
    setOption("gpu-context", "android")
    setOption("opengl-es", "yes")

    val useCheapGlTier = GpuVoPolicy.needsCheapRenderTier(
        glVoActive = !config.usesMediaCodecVo,
        textureNorm16 = hasTextureNorm16
    )
    val initialGlVo = if (useCheapGlTier && config.glFallbackDriver == "gpu-next") "gpu" else config.glFallbackDriver
    setOption("vo", if (config.usesMediaCodecVo) "mediacodec,gpu" else initialGlVo)
    if (useCheapGlTier) {
        GpuVoPolicy.CHEAP_RENDER_OPTIONS.forEach { (option, value) ->
            if (option != "tone-mapping") {
                setOption(option, value)
            }
        }
    }

    if (config.usesMediaCodecVo) {
        config.displayRefreshRate?.let { fps ->
            setOption("display-fps-override", fps.toString())
        }
        if (raisesGraphicsBlackInDolbyVision()) {
            setOption("vo-mediacodec-letterbox-fill", "no")
        }
        if (videoPlaneLagsGraphics(config.isTv)) {
            setOption("vo-mediacodec-osd-vsync-delay", "1")
        }
    }

    val initialDecoderOptions = if (config.baseHwdec != "no") {
        mediaCodecDecoderOptions(dvOptions = null).also { opts ->
            setOption("vd-lavc-o", opts)
            setOption("vd-queue-enable", "yes")
            setOption("vd-queue-max-samples", "12")
            setOption("vd-queue-max-secs", "0.5")
            setOption("vd-queue-max-bytes", "48MiB")
        }
    } else {
        null
    }

    setOption("tls-verify", "no")
    setOption("blend-subtitles", if (pref.blendSubs) "yes" else "no")
    setOption("cache", "yes")
    setOption("demuxer-max-bytes", "50MiB")
    setOption("demuxer-max-back-bytes", "32MiB")
    setOption("keep-open", "always")
    setOption("ytdl", "no")
    setOption("save-position-on-quit", "no")
    setOption("sub-font-provider", "none")
    setOption("hwdec", config.baseHwdec)
    setOption("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
    setOption("deband", "no")
    setOption("deband-iterations", pref.debandIterations)
    setOption("dither-depth", if (pref.dither10bit) "10" else "8")
    setOption("slang", pref.getSlangArg(config.mediaPreferences))
    setOption("alang", pref.getAlangArg(config.mediaPreferences))

    return InitialRenderState(
        initialGlVo = initialGlVo,
        cheapRenderTierApplied = useCheapGlTier,
        initialDecoderOptions = initialDecoderOptions
    )
}

internal fun MpvPlayer.observeMpvProperties(config: MpvSessionConfig) {
    val observed = buildList {
        add("track-list" to PropertyFormat.String)
        add("chapter-list" to PropertyFormat.String)
        add("paused-for-cache" to PropertyFormat.Flag)
        add("eof-reached" to PropertyFormat.Flag)
        add("seekable" to PropertyFormat.Flag)
        add("time-pos" to PropertyFormat.Int64)
        add("percent-pos" to PropertyFormat.Double)
        add("duration" to PropertyFormat.Int64)
        add("pause" to PropertyFormat.Flag)
        add("seeking" to PropertyFormat.Flag)
        add("demuxer-cache-time" to PropertyFormat.Int64)
        add("metadata/by-key/title" to PropertyFormat.String)
        add("container-fps" to PropertyFormat.Double)
        add("video-params/pixelformat" to PropertyFormat.String)
        add("video-params/hw-pixelformat" to PropertyFormat.String)
        add("video-params/gamma" to PropertyFormat.String)
        add("video-params/colormatrix" to PropertyFormat.String)
        add("video-params/primaries" to PropertyFormat.String)
        if (config.usesMediaCodecVo || config.baseHwdec != "no") {
            add("hwdec-current" to PropertyFormat.String)
        }
        if (config.usesMediaCodecVo) {
            add("dwidth" to PropertyFormat.Int64)
            add("dheight" to PropertyFormat.Int64)
            add("vo-format-rejected" to PropertyFormat.Flag)
        }
    }
    observed.forEach { (name, format) ->
        observeProperty(name, format)
    }
}

internal fun ensureMpvConfigDirWithFont(context: Context): String {
    val configDir = appConfig().appStoragePath.toPath() / "mpv"
    SYSTEMFILES.createDirectory(configDir)
    if ((SYSTEMFILES.listOrNull(configDir) ?: emptyList()).find { it.name eqI "subfont.ttf" } == null) {
        runCatching {
            val outputFile = configDir / "subfont.ttf"
            context.resources.openRawResource(R.raw.subfont).use { fontStream ->
                FileOutputStream(outputFile.toFile()).use { out ->
                    fontStream.copyTo(out)
                }
            }
        }.onFailure {
            Log.e("MPV", exception = it) { "Failed to copy font to mpv config dir." }
        }.onSuccess {
            Log.i("MPV") { "Copied subfont.ttf file to mpv config dir." }
        }
    }
    return configDir.toString()
}

internal fun mediaCodecDecoderOptions(dvOptions: GpuVoPolicy.DvDecoderOptions?): String = buildString {
    append("ndk_codec=0")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        append(",async=1")
    }
    append(",priority=0")
    if (dvOptions != null) {
        append(",dolby_vision=").append(if (dvOptions.dolbyVision) "1" else "0")
        append(",dv_p7_mode=").append(dvOptions.p7Mode)
    }
}

internal fun MpvPlayer.readPendingVideoTrack(): PendingVideoTrackInfo? {
    val trackListJson = getString("track-list") ?: return null
    val array = runCatching { json.parseToJsonElement(trackListJson) as? JsonArray }.getOrNull() ?: return null
    val videoTracks = array.mapNotNull { element ->
        val obj = element.jsonObject
        if (obj["type"]?.jsonPrimitive?.contentOrNull != "video") return@mapNotNull null
        val id = obj["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
        id to obj
    }
    if (videoTracks.isEmpty()) return null

    val selectedId = GpuVoPolicy.pendingVideoTrackId(
        vid = getString("vid"),
        pendingVid = getString("pending-vid"),
        videoTrackIds = videoTracks.map { it.first }
    ) ?: return null

    val trackObj: JsonObject = videoTracks.firstOrNull { it.first == selectedId }?.second ?: return null
    return PendingVideoTrackInfo(
        codec = trackObj["codec"]?.jsonPrimitive?.contentOrNull,
        codecProfile = trackObj["codec-profile"]?.jsonPrimitive?.contentOrNull,
        doviProfile = trackObj["dolby-vision-profile"]?.jsonPrimitive?.intOrNull
    )
}

private fun currentDisplay(context: Context): Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
    runCatching { context.display }.getOrNull()
} else {
    @Suppress("DEPRECATION")
    (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
}

private fun displaySupportsDolbyVision(display: Display?): Boolean {
    val hdrTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        display?.mode?.supportedHdrTypes
    } else {
        @Suppress("DEPRECATION")
        display?.hdrCapabilities?.supportedHdrTypes
    }
    return hdrTypes?.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) == true
}

private fun raisesGraphicsBlackInDolbyVision(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    return Build.SOC_MANUFACTURER.equals("Amlogic", ignoreCase = true) &&
        !Build.MANUFACTURER.equals("Amazon", ignoreCase = true)
}

private fun videoPlaneLagsGraphics(isTv: Boolean): Boolean {
    if (!isTv || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    return Build.SOC_MANUFACTURER.equals("Amlogic", ignoreCase = true) ||
        Build.SOC_MANUFACTURER.equals("Mediatek", ignoreCase = true)
}
