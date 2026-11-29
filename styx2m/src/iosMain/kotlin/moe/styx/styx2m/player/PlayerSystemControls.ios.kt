package moe.styx.styx2m.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.dateByAddingTimeInterval
import platform.UIKit.UIScreen

private class IosPlayerSystemController : PlayerSystemController {
    private var virtualVolume = 0.5f

    override fun getBrightness(): Float {
        return UIScreen.mainScreen.brightness.toFloat().coerceIn(0f, 1f)
    }

    override fun setBrightness(value: Float) {
        UIScreen.mainScreen.brightness = value.coerceIn(0.01f, 1f).toDouble()
    }

    override fun getVolume(): Float = virtualVolume

    override fun setVolume(value: Float) {
        virtualVolume = value.coerceIn(0f, 1f)
    }
}

@Composable
actual fun rememberPlayerSystemController(): PlayerSystemController {
    return remember { IosPlayerSystemController() }
}

@Composable
actual fun PlayerMediaSessionEffect(
    title: String,
    subtitle: String?,
    artworkPath: String?,
    durationSeconds: Long,
    positionSeconds: Long,
    playbackStatus: PlaybackStatus,
    hasNext: Boolean,
    hasPrevious: Boolean,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit
) {
    // Hook ready for MPNowPlayingInfoCenter / MPRemoteCommandCenter on iOS.
}

actual fun currentClockTimeString(offsetSeconds: Long): String {
    val formatter = NSDateFormatter().apply {
        dateFormat = "HH:mm"
    }
    val date = NSDate().dateByAddingTimeInterval(offsetSeconds.toDouble())
    return formatter.stringFromDate(date)
}

@Composable
actual fun PlayerBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
