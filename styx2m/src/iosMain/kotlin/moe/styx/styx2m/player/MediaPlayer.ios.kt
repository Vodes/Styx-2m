package moe.styx.styx2m.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import moe.styx.common.data.MediaEntry
import moe.styx.common.data.MediaPreferences
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.Chapter

actual class MediaPlayer actual constructor(initialEntryID: String, startAt: Long) :
    AMediaPlayer(initialEntryID, startAt),
    PlayerBackendSink {

    private val sinkScope = CoroutineScope(Dispatchers.Main)
    private val backend: PlayerBackendWithSurface = createPlayerBackend(this)
    private var shouldApplyInitialStart = true

    actual override val capabilities: PlayerBackendCapabilities
        get() = backend.capabilities

    actual override fun setPlaying(playing: Boolean) {
        backend.setPlaying(playing)
    }

    actual override fun seek(position: Long) {
        backend.seek(position)
    }

    actual override fun setSubtitleTrack(id: Int) {
        backend.setSubtitleTrack(id)
    }

    actual override fun setAudioTrack(id: Int) {
        backend.setAudioTrack(id)
    }

    actual override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4.0f)
        playbackSpeed.value = clamped
        backend.setPlaybackSpeed(clamped)
    }

    actual override fun setAspectMode(mode: VideoAspectMode) {
        aspectMode.value = mode
        backend.setAspectMode(mode)
    }

    actual override fun setSubtitleDelayMs(delayMs: Long) {
        subtitleDelayMs.value = delayMs
        backend.setSubtitleDelayMs(delayMs)
    }

    actual override fun setDiagnosticsEnabled(enabled: Boolean) {
        backend.setDiagnosticsEnabled(enabled)
    }

    actual override fun internalPlayEntry(mediaEntry: MediaEntry, scope: CoroutineScope) {
        diagnostics.value = null
        scope.launch {
            currentEntry.emit(mediaEntry.GUID)
        }
    }

    @Composable
    actual override fun PlayerComponent(entryList: List<MediaEntry>, preferences: MediaPreferences?) {
        val curEntryID by currentEntry.collectAsState()
        backend.RenderSurface(Modifier, preferences)

        LaunchedEffect(curEntryID) {
            val source = PlaybackSourceResolver.resolve(curEntryID, entryList)
            val entryStart = if (shouldApplyInitialStart && curEntryID == initialEntryID) startAt else 0L
            shouldApplyInitialStart = false
            backend.load(source, entryStart)
        }
    }

    actual override fun releasePlayer() {
        backend.release()
    }

    override fun onPlaybackStatus(status: PlaybackStatus) {
        sinkScope.launch { playbackStatus.emit(status) }
    }

    override fun onMediaTitle(title: String) {
        sinkScope.launch { mediaTitle.emit(title) }
    }

    override fun onProgress(seconds: Long) {
        sinkScope.launch { progress.emit(seconds) }
    }

    override fun onDuration(seconds: Long) {
        sinkScope.launch { fileLength.emit(seconds) }
    }

    override fun onCacheEnd(seconds: Long) {
        sinkScope.launch { cacheEnd.emit(seconds) }
    }

    override fun onPlaybackPercent(percent: Float) {
        playbackPercent = percent
    }

    override fun onTracks(tracks: List<PlayerTrack>) {
        sinkScope.launch { trackList.emit(tracks) }
    }

    override fun onChapters(chapters: List<Chapter>) {
        sinkScope.launch { this@MediaPlayer.chapters.emit(chapters) }
    }

    override fun onDiagnostics(diagnostics: PlayerDiagnostics) {
        sinkScope.launch { this@MediaPlayer.diagnostics.emit(diagnostics) }
    }

    override fun onError(source: String, message: String, throwable: Throwable?) {
        Log.e(source, throwable) { message }
    }
}
