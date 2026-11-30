package moe.styx.styx2m.player.mpvkit

import platform.UIKit.UIView

var instantiateMpvKitBridge: (() -> MpvKitPlayerBridge)? = null

abstract class MpvKitPlayerBridge {
    var onPropertyChange: ((name: String, value: Any?) -> Unit)? = null
    var onEvent: ((eventName: String) -> Unit)? = null

    abstract fun create(
        hardwareDecoding: Boolean,
        slang: String,
        alang: String,
    )

    abstract fun destroy()
    abstract fun getPlayerView(): UIView
    abstract fun resizeSurface(width: Int, height: Int)

    abstract fun loadFile(path: String, startAt: Double)
    abstract fun loadUrl(url: String, startAt: Double)
    abstract fun setPaused(paused: Boolean)
    abstract fun seekTo(positionSeconds: Double)
    abstract fun setAudioTrack(id: Int)
    abstract fun setSubtitleTrack(id: Int)
    abstract fun showMessage(message: String, durationMillis: Int)
}
