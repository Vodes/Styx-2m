package moe.styx.styx2m.player

import moe.styx.common.util.Log
import moe.styx.styx2m.player.mpvkit.MpvKitIosBackend
import moe.styx.styx2m.player.mpvkit.instantiateMpvKitBridge

actual fun createPlayerBackend(sink: PlayerBackendSink): PlayerBackendWithSurface {
    val bridgeFactory = instantiateMpvKitBridge
    if (bridgeFactory == null) {
        Log.w("PlayerBackend") { "MPV bridge is not registered; using no-op iOS player backend." }
        return UnimplementedIosPlayerBackend(PlayerBackendId.MPV)
    }

    return MpvKitIosBackend(sink, bridgeFactory())
}
