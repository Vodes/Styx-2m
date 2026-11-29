package moe.styx.styx2m.player

import android.content.Context
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.findActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

private class AndroidPlayerSystemController(
    private val context: Context
) : PlayerSystemController {
    private val activity = context.findActivity()
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var brightnessOverrideApplied = false

    override fun getBrightness(): Float {
        val windowBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
        if (windowBrightness in 0f..1f) {
            return windowBrightness
        }
        val sysBrightness = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0.5f)
        return sysBrightness.coerceIn(0.01f, 1f)
    }

    override fun setBrightness(value: Float) {
        val window = activity?.window ?: return
        val clamped = value.coerceIn(0.01f, 1f)
        val lp = window.attributes
        lp.screenBrightness = clamped
        window.attributes = lp
        brightnessOverrideApplied = true
    }

    override fun getVolume(): Float {
        val am = audioManager ?: return 0.5f
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (current.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }

    override fun setVolume(value: Float) {
        val am = audioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (value.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
    }

    fun restoreBrightness() {
        if (!brightnessOverrideApplied) return
        val window = activity?.window ?: return
        val lp = window.attributes
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
        brightnessOverrideApplied = false
    }
}

@Composable
actual fun rememberPlayerSystemController(): PlayerSystemController {
    val context = LocalContext.current
    val controller = remember(context) { AndroidPlayerSystemController(context) }
    DisposableEffect(controller) {
        onDispose {
            controller.restoreBrightness()
        }
    }
    return controller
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
    val context = LocalContext.current
    val latestPosition by rememberUpdatedState(positionSeconds)
    val latestOnPlay by rememberUpdatedState(onPlay)
    val latestOnPause by rememberUpdatedState(onPause)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestOnPrevious by rememberUpdatedState(onPrevious)

    val mediaSession = remember(context) {
        runCatching {
            MediaSession(context.applicationContext, "Styx2mPlayer").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onPlay() {
                        latestOnPlay()
                    }

                    override fun onPause() {
                        latestOnPause()
                    }

                    override fun onStop() {
                        latestOnPause()
                    }

                    override fun onSeekTo(pos: Long) {
                        latestOnSeekTo((pos / 1000L).coerceAtLeast(0L))
                    }

                    override fun onFastForward() {
                        latestOnSeekTo(latestPosition + 10L)
                    }

                    override fun onRewind() {
                        latestOnSeekTo((latestPosition - 5L).coerceAtLeast(0L))
                    }

                    override fun onSkipToNext() {
                        latestOnNext()
                    }

                    override fun onSkipToPrevious() {
                        latestOnPrevious()
                    }
                })
                isActive = true
            }
        }.onFailure {
            Log.w("MediaSession") { "Failed to create Android MediaSession: ${it.message}" }
        }.getOrNull()
    }

    DisposableEffect(mediaSession) {
        onDispose {
            runCatching {
                mediaSession?.isActive = false
                mediaSession?.release()
            }
        }
    }

    LaunchedEffect(mediaSession, title, subtitle, artworkPath, durationSeconds) {
        val session = mediaSession ?: return@LaunchedEffect
        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, durationSeconds.coerceAtLeast(0L) * 1000L)

        if (!subtitle.isNullOrBlank()) {
            builder.putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, subtitle)
            builder.putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
        }

        if (!artworkPath.isNullOrBlank()) {
            runCatching {
                val file = File(artworkPath)
                if (file.isFile) {
                    BitmapFactory.decodeFile(file.absolutePath)?.let { bmp ->
                        builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmp)
                    }
                }
            }
        }

        runCatching { session.setMetadata(builder.build()) }
    }

    LaunchedEffect(mediaSession, playbackStatus, positionSeconds, hasNext, hasPrevious) {
        val session = mediaSession ?: return@LaunchedEffect
        val state = when (playbackStatus) {
            PlaybackStatus.Playing -> PlaybackState.STATE_PLAYING
            PlaybackStatus.Paused -> PlaybackState.STATE_PAUSED
            PlaybackStatus.Buffering, PlaybackStatus.Seeking -> PlaybackState.STATE_BUFFERING
            PlaybackStatus.EOF -> PlaybackState.STATE_STOPPED
            PlaybackStatus.Idle, PlaybackStatus.Ready -> PlaybackState.STATE_NONE
        }
        val speed = if (playbackStatus is PlaybackStatus.Playing) 1.0f else 0.0f
        var actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_FAST_FORWARD or
            PlaybackState.ACTION_REWIND
        if (hasNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (hasPrevious) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS

        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(state, positionSeconds.coerceAtLeast(0L) * 1000L, speed)
            .build()

        runCatching { session.setPlaybackState(playbackState) }
    }
}

actual fun currentClockTimeString(offsetSeconds: Long): String {
    val calendar = Calendar.getInstance()
    if (offsetSeconds != 0L) {
        calendar.add(Calendar.SECOND, offsetSeconds.toInt())
    }
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(calendar.time)
}

@Composable
actual fun PlayerBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}
