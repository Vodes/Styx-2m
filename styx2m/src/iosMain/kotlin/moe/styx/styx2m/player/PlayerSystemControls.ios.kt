package moe.styx.styx2m.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.outputVolume
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.dateByAddingTimeInterval
import platform.MediaPlayer.MPChangePlaybackPositionCommandEvent
import platform.MediaPlayer.MPMediaItemArtwork
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyArtwork
import platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoMediaTypeVideo
import platform.MediaPlayer.MPNowPlayingInfoPropertyDefaultPlaybackRate
import platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime
import platform.MediaPlayer.MPNowPlayingInfoPropertyMediaType
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPRemoteCommand
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandHandlerStatusCommandFailed
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
import platform.MediaPlayer.MPVolumeView
import platform.UIKit.UIApplication
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIImage
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UISceneActivationStateForegroundInactive
import platform.UIKit.UIScreen
import platform.UIKit.UISlider
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene

@OptIn(ExperimentalForeignApi::class)
private class IosPlayerSystemController : PlayerSystemController {
    private var initialBrightness: Double? = null
    private var fallbackVolume: Float = runCatching {
        AVAudioSession.sharedInstance().outputVolume.coerceIn(0f, 1f)
    }.getOrDefault(0.5f)
    private var volumeView: MPVolumeView? = null

    fun attachVolumeView() {
        ensureVolumeViewAttached()
    }

    override fun getBrightness(): Float {
        return UIScreen.mainScreen.brightness.toFloat().coerceIn(0f, 1f)
    }

    override fun setBrightness(value: Float) {
        if (initialBrightness == null) {
            initialBrightness = UIScreen.mainScreen.brightness
        }
        UIScreen.mainScreen.brightness = value.coerceIn(0.01f, 1f).toDouble()
    }

    override fun getVolume(): Float {
        val slider = findVolumeSlider()
        return if (slider != null) {
            AVAudioSession.sharedInstance().outputVolume.coerceIn(0f, 1f)
        } else {
            fallbackVolume
        }
    }

    override fun setVolume(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        fallbackVolume = clamped
        val slider = findVolumeSlider() ?: return
        slider.setValue(clamped, animated = false)
        slider.sendActionsForControlEvents(UIControlEventTouchUpInside)
    }

    fun dispose() {
        restoreBrightness()
        volumeView?.removeFromSuperview()
        volumeView = null
    }

    private fun restoreBrightness() {
        val original = initialBrightness ?: return
        initialBrightness = null
        UIScreen.mainScreen.brightness = original.coerceIn(0.0, 1.0)
    }

    private fun ensureVolumeViewAttached(): MPVolumeView {
        val existing = volumeView ?: MPVolumeView(frame = CGRectMake(-2000.0, -2000.0, 1.0, 1.0)).apply {
            clipsToBounds = true
            alpha = 0.01
            hidden = false
            userInteractionEnabled = false
        }.also { volumeView = it }

        if (existing.superview == null) {
            activeKeyWindow()?.addSubview(existing)
        }
        return existing
    }

    private fun findVolumeSlider(): UISlider? {
        val view = ensureVolumeViewAttached()
        return view.subviews.firstOrNull { it is UISlider } as? UISlider
    }

    private fun activeKeyWindow(): UIWindow? {
        val scenes = UIApplication.sharedApplication.connectedScenes.mapNotNull { it as? UIWindowScene }
        val foregroundScene = scenes.firstOrNull {
            it.activationState == UISceneActivationStateForegroundActive ||
                    it.activationState == UISceneActivationStateForegroundInactive
        } ?: scenes.firstOrNull()
        val windows = foregroundScene?.windows?.mapNotNull { it as? UIWindow }.orEmpty()
        return windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull()
    }
}

@Composable
actual fun rememberPlayerSystemController(): PlayerSystemController {
    val controller = remember { IosPlayerSystemController() }
    DisposableEffect(controller) {
        controller.attachVolumeView()
        onDispose {
            controller.dispose()
        }
    }
    return controller
}

@OptIn(ExperimentalForeignApi::class)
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
    val latestPlaybackStatus by rememberUpdatedState(playbackStatus)
    val latestHasNext by rememberUpdatedState(hasNext)
    val latestHasPrevious by rememberUpdatedState(hasPrevious)
    val latestOnPlay by rememberUpdatedState(onPlay)
    val latestOnPause by rememberUpdatedState(onPause)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestOnPrevious by rememberUpdatedState(onPrevious)

    val artwork = remember(artworkPath) {
        artworkPath?.takeIf { it.isNotBlank() }?.let { path ->
            runCatching {
                UIImage.imageWithContentsOfFile(path)?.let { image ->
                    MPMediaItemArtwork(boundsSize = image.size) { _ -> image }
                }
            }.getOrNull()
        }
    }

    DisposableEffect(Unit) {
        val commandCenter = MPRemoteCommandCenter.sharedCommandCenter()
        val registeredTargets = mutableListOf<Pair<MPRemoteCommand, Any>>()

        fun register(command: MPRemoteCommand, enabled: Boolean, handler: (Any?) -> Long) {
            command.enabled = enabled
            val token = command.addTargetWithHandler { event -> handler(event) }
            registeredTargets.add(command to token)
        }

        register(commandCenter.playCommand, enabled = true) {
            latestOnPlay()
            MPRemoteCommandHandlerStatusSuccess
        }
        register(commandCenter.pauseCommand, enabled = true) {
            latestOnPause()
            MPRemoteCommandHandlerStatusSuccess
        }
        register(commandCenter.togglePlayPauseCommand, enabled = true) {
            if (latestPlaybackStatus.isPausedOrEnded) {
                latestOnPlay()
            } else {
                latestOnPause()
            }
            MPRemoteCommandHandlerStatusSuccess
        }
        register(commandCenter.changePlaybackPositionCommand, enabled = durationSeconds > 0L) { event ->
            val positionEvent = event as? MPChangePlaybackPositionCommandEvent
                ?: return@register MPRemoteCommandHandlerStatusCommandFailed
            latestOnSeekTo(positionEvent.positionTime.toLong().coerceAtLeast(0L))
            MPRemoteCommandHandlerStatusSuccess
        }
        register(commandCenter.nextTrackCommand, enabled = hasNext) {
            if (!latestHasNext) return@register MPRemoteCommandHandlerStatusCommandFailed
            latestOnNext()
            MPRemoteCommandHandlerStatusSuccess
        }
        register(commandCenter.previousTrackCommand, enabled = hasPrevious) {
            if (!latestHasPrevious) return@register MPRemoteCommandHandlerStatusCommandFailed
            latestOnPrevious()
            MPRemoteCommandHandlerStatusSuccess
        }

        onDispose {
            registeredTargets.forEach { (command, token) ->
                command.removeTarget(token)
                command.enabled = false
            }
            MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null
        }
    }

    LaunchedEffect(hasNext, hasPrevious, durationSeconds) {
        val commandCenter = MPRemoteCommandCenter.sharedCommandCenter()
        commandCenter.nextTrackCommand.enabled = hasNext
        commandCenter.previousTrackCommand.enabled = hasPrevious
        commandCenter.changePlaybackPositionCommand.enabled = durationSeconds > 0L
    }

    LaunchedEffect(title, subtitle, artwork, durationSeconds, positionSeconds, playbackStatus) {
        val info = mutableMapOf<Any?, Any>()
        info[MPMediaItemPropertyTitle] = title
        if (!subtitle.isNullOrBlank()) {
            info[MPMediaItemPropertyArtist] = subtitle
        }
        if (artwork != null) {
            info[MPMediaItemPropertyArtwork] = artwork
        }
        if (durationSeconds > 0L) {
            info[MPMediaItemPropertyPlaybackDuration] = durationSeconds.toDouble()
        }
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = positionSeconds.coerceAtLeast(0L).toDouble()
        info[MPNowPlayingInfoPropertyPlaybackRate] = if (playbackStatus is PlaybackStatus.Playing) 1.0 else 0.0
        info[MPNowPlayingInfoPropertyDefaultPlaybackRate] = 1.0
        info[MPNowPlayingInfoPropertyMediaType] = MPNowPlayingInfoMediaTypeVideo
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = info
    }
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
