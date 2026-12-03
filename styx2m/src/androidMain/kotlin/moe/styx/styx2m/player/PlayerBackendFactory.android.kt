package moe.styx.styx2m.player

import android.os.Debug
import com.russhwolf.settings.get
import moe.styx.common.compose.settings
import moe.styx.common.util.Log
import moe.styx.styx2m.player.media3.Media3AndroidBackend
import moe.styx.styx2m.player.mpv.MpvAndroidBackend

internal fun currentProcessMemoryMb(): Double {
    val runtime = Runtime.getRuntime()
    return ((runtime.totalMemory() - runtime.freeMemory()) + Debug.getNativeHeapAllocatedSize()) / (1024.0 * 1024.0)
}

actual fun createPlayerBackend(sink: PlayerBackendSink): PlayerBackendWithSurface = when (val selectedBackend = settings["player-backend", "auto"]) {
    "auto", "mpv" -> MpvAndroidBackend(sink)

    "media3" -> Media3AndroidBackend(sink)

    else -> {
        Log.w("PlayerBackend") { "Unknown player backend '$selectedBackend', falling back to mpv." }
        MpvAndroidBackend(sink)
    }
}
