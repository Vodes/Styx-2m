package moe.styx.styx2m.player

import androidx.compose.runtime.Composable

interface PlayerSystemController {
    fun getBrightness(): Float
    fun setBrightness(value: Float)
    fun getVolume(): Float
    fun setVolume(value: Float)
}

@Composable
expect fun rememberPlayerSystemController(): PlayerSystemController

@Composable
expect fun PlayerMediaSessionEffect(
    title: String,
    subtitle: String?,
    artworkPath: String?,
    durationSeconds: Long,
    positionProvider: () -> Long,
    seekTick: Int,
    playbackStatus: PlaybackStatus,
    hasNext: Boolean,
    hasPrevious: Boolean,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit
)

expect fun currentClockTimeString(offsetSeconds: Long = 0L): String

@Composable
expect fun PlayerBackHandler(enabled: Boolean, onBack: () -> Unit)
