package moe.styx.styx2m.player

import com.russhwolf.settings.set
import moe.styx.common.compose.settings
import moe.styx.common.compose.utils.MpvPreferences

enum class DebandMode(val key: String, val label: String) {
    OFF("off", "Off"),
    AUTO("auto", "Auto"),
    ON("on", "On");

    fun resolveEnabled(bitDepth: Int?): Boolean = when (this) {
        OFF -> false
        ON -> true
        AUTO -> bitDepth == 8
    }

    companion object {
        const val SETTINGS_KEY = "mpv-deband-mode"

        fun fromKey(key: String?): DebandMode? = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }

        fun fromLabel(label: String): DebandMode = entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: OFF

        fun readCurrent(): DebandMode {
            fromKey(settings.getStringOrNull(SETTINGS_KEY))?.let { return it }
            return if (MpvPreferences.getOrDefault().deband) ON else OFF
        }

        fun save(mode: DebandMode) {
            settings[SETTINGS_KEY] = mode.key
        }
    }
}

enum class ShaderPreset(
    val id: String,
    val label: String,
    val shortLabel: String = label,
    val description: String,
    val assetPath: String?,
    val passDescPrefix: String?,
    val skipsOnHdr: Boolean = false
) {
    OFF("none", "Off", description = "No upscaling shader", assetPath = null, passDescPrefix = null),
    ARTCNN_C4F16(
        id = "artcnn_c4f16_neutral",
        label = "ArtCNN C4F16",
        description = "Lightweight neural luma doubler (>1.3× upscale)",
        assetPath = "shaders/artcnn/ArtCNN_C4F16.glsl",
        passDescPrefix = "ArtCNN"
    ),
    ARTCNN_C4F16_DN(
        id = "artcnn_c4f16_dn",
        label = "ArtCNN C4F16 Denoise",
        shortLabel = "ArtCNN C4F16 DN",
        description = "Lightweight luma doubler with denoise (>1.3× upscale)",
        assetPath = "shaders/artcnn/ArtCNN_C4F16_DN.glsl",
        passDescPrefix = "ArtCNN"
    ),
    ARTCNN_C4F16_DS(
        id = "artcnn_c4f16_ds",
        label = "ArtCNN C4F16 Denoise + Sharpen",
        shortLabel = "ArtCNN C4F16 DS",
        description = "Lightweight luma doubler with denoise & sharpen (>1.3× upscale)",
        assetPath = "shaders/artcnn/ArtCNN_C4F16_DS.glsl",
        passDescPrefix = "ArtCNN"
    ),
    ARTCNN_C4F32(
        id = "artcnn_c4f32_neutral",
        label = "ArtCNN C4F32",
        description = "Higher-quality neural luma doubler (>1.3× upscale)",
        assetPath = "shaders/artcnn/ArtCNN_C4F32.glsl",
        passDescPrefix = "ArtCNN"
    ),
    ARTCNN_C4F32_DN(
        id = "artcnn_c4f32_dn",
        label = "ArtCNN C4F32 Denoise",
        shortLabel = "ArtCNN C4F32 DN",
        description = "Higher-quality luma doubler with denoise (>1.3× upscale)",
        assetPath = "shaders/artcnn/ArtCNN_C4F32_DN.glsl",
        passDescPrefix = "ArtCNN"
    ),
    ARTCNN_C4F32_DS(
        id = "artcnn_c4f32_ds",
        label = "ArtCNN C4F32 Denoise + Sharpen",
        shortLabel = "ArtCNN C4F32 DS",
        description = "Higher-quality luma doubler with denoise & sharpen (>1.3× upscale)",
        assetPath = "shaders/artcnn/ArtCNN_C4F32_DS.glsl",
        passDescPrefix = "ArtCNN"
    ),
    NVSCALER(
        id = "nvscaler",
        label = "NVScaler",
        description = "NVIDIA spatial upscaler & sharpener (auto-skips HDR)",
        assetPath = "shaders/nvscaler/NVScaler.glsl",
        passDescPrefix = "NVIDIA Image Scaling",
        skipsOnHdr = true
    );

    val isEnabled: Boolean
        get() = this != OFF

    val isArtCnn: Boolean
        get() = passDescPrefix == "ArtCNN"

    companion object {
        const val SETTINGS_KEY = "mpv-shader-preset"

        fun fromId(id: String?): ShaderPreset = entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: OFF

        fun fromLabel(label: String): ShaderPreset = entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: OFF

        fun readCurrent(): ShaderPreset = fromId(settings.getStringOrNull(SETTINGS_KEY))

        fun save(preset: ShaderPreset) {
            settings[SETTINGS_KEY] = preset.id
        }
    }
}

enum class GlRenderResolutionMode(val key: String, val label: String) {
    AUTO("auto", "Auto"),
    DISPLAY("display", "Display"),
    WINDOW("window", "Window");

    companion object {
        const val SETTINGS_KEY = "mpv-gl-render-resolution"

        fun fromKey(key: String?): GlRenderResolutionMode? =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) }

        fun fromLabel(label: String): GlRenderResolutionMode =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: AUTO

        fun readCurrent(): GlRenderResolutionMode =
            fromKey(settings.getStringOrNull(SETTINGS_KEY)) ?: AUTO

        fun save(mode: GlRenderResolutionMode) {
            settings[SETTINGS_KEY] = mode.key
        }
    }
}

data class VideoProcessingState(
    val debandMode: DebandMode = DebandMode.OFF,
    val shaderPreset: ShaderPreset = ShaderPreset.OFF,
    val effectiveBitDepth: Int? = null,
    val isDolbyVision: Boolean = false,
    val dolbyVisionProfile: Int? = null,
    val isHdr: Boolean = false
) {
    val debandActive: Boolean
        get() = !isDolbyVision && debandMode.resolveEnabled(effectiveBitDepth)

    val shaderSkippedForHdr: Boolean
        get() = !isDolbyVision && shaderPreset.skipsOnHdr && isHdr

    val shaderActive: Boolean
        get() = !isDolbyVision && shaderPreset.isEnabled && !shaderSkippedForHdr

    fun formatShaderValue(compact: Boolean = false): String = when {
        !shaderPreset.isEnabled -> "Off"
        isDolbyVision -> "${shaderPreset.shortLabel} (DV)"
        shaderSkippedForHdr -> "${shaderPreset.shortLabel} (HDR)"
        compact -> shaderPreset.shortLabel
        else -> shaderPreset.label
    }
}

internal const val DOLBY_VISION_BYPASS_NOTICE = "Deband and shaders are bypassed during Dolby Vision playback."

internal fun inferBitDepthFromPixelFormat(pixelFormat: String?): Int? {
    val fmt = pixelFormat?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    if (fmt == "mediacodec" || fmt.startsWith("rgb") || fmt.startsWith("bgr") || fmt.startsWith("argb") || fmt.startsWith("abgr")) {
        return null
    }
    return when {
        fmt.contains("p16") || fmt == "p016" || fmt == "p216" || fmt == "p416" -> 16
        fmt.contains("p12") || fmt == "p012" || fmt == "p212" || fmt == "p412" -> 12
        fmt.contains("p10") || fmt == "p010" || fmt == "p210" || fmt == "p410" || fmt == "y210" || fmt == "y410" -> 10
        fmt in EIGHT_BIT_PIXEL_FORMATS -> 8
        else -> null
    }
}

internal fun inferBitDepthFromCodecProfile(codec: String?, codecProfile: String?): Int? {
    val normalizedCodec = codec?.trim()?.lowercase()
    val profile = codecProfile?.trim()?.lowercase()
    if (profile != null) {
        when {
            profile.contains("12") -> return 12
            profile.contains("10") -> return 10
            normalizedCodec == "vp9" && (profile == "profile 2" || profile == "profile 3") -> return 10
            normalizedCodec == "vp9" && (profile == "profile 0" || profile == "profile 1") -> return 8
            normalizedCodec == "h264" && profile in H264_EIGHT_BIT_PROFILES -> return 8
            normalizedCodec == "hevc" && (profile == "main" || profile == "main still picture") -> return 8
        }
    }
    return when (normalizedCodec) {
        "vp8", "mpeg2video", "mpeg4" -> 8
        else -> null
    }
}

internal fun resolveEffectiveBitDepth(
    pixelFormat: String?,
    hwPixelFormat: String?,
    codec: String?,
    codecProfile: String?,
    mediaInfoHint: Int?
): Int? = inferBitDepthFromPixelFormat(hwPixelFormat)
    ?: inferBitDepthFromPixelFormat(pixelFormat)
    ?: inferBitDepthFromCodecProfile(codec, codecProfile)
    ?: mediaInfoHint?.takeIf { it > 0 }

private val EIGHT_BIT_PIXEL_FORMATS = setOf(
    "nv12",
    "nv21",
    "yuv420p",
    "yuvj420p",
    "yuv422p",
    "yuvj422p",
    "yuv444p",
    "yuvj444p",
    "yuv410p",
    "yuv411p",
    "yuyv422",
    "uyvy422",
    "gray"
)

private val H264_EIGHT_BIT_PROFILES = setOf(
    "baseline",
    "constrained baseline",
    "main",
    "extended",
    "high",
    "progressive high",
    "constrained high"
)
