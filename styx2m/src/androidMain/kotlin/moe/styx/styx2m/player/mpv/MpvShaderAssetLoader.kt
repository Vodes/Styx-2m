package moe.styx.styx2m.player.mpv

import android.content.Context
import moe.styx.common.util.Log
import moe.styx.styx2m.player.ShaderPreset
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal object MpvShaderAssetLoader {
    private val verifiedPaths = ConcurrentHashMap<String, String>()

    fun resolveShaderPath(context: Context, preset: ShaderPreset): String? {
        val assetPath = preset.assetPath ?: return null
        verifiedPaths[assetPath]?.let { cached ->
            if (File(cached).exists()) return cached
            verifiedPaths.remove(assetPath)
        }

        return runCatching {
            val bundledBytes = context.assets.open(assetPath).use { it.readBytes() }
            val targetFile = File(File(context.cacheDir, "mpv-shaders"), assetPath)
            targetFile.parentFile?.mkdirs()

            if (!targetFile.exists() || !targetFile.readBytes().contentEquals(bundledBytes)) {
                val pending = File(targetFile.parentFile, "${targetFile.name}.tmp.${System.nanoTime()}")
                try {
                    pending.writeBytes(bundledBytes)
                    if (!pending.renameTo(targetFile)) {
                        targetFile.delete()
                        if (!pending.renameTo(targetFile)) {
                            targetFile.writeBytes(bundledBytes)
                        }
                    }
                } finally {
                    if (pending.exists()) pending.delete()
                }
            }

            targetFile.absolutePath.also { verifiedPaths[assetPath] = it }
        }.onFailure {
            Log.e("MPV", exception = it) { "Failed to extract shader asset: $assetPath" }
        }.getOrNull()
    }
}
