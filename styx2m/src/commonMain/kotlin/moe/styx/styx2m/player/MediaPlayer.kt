package moe.styx.styx2m.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.xxfast.kstore.extensions.getOrEmpty
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import moe.styx.common.compose.extensions.joinAndSyncProgress
import moe.styx.common.compose.files.Storage
import moe.styx.common.compose.utils.MpvPreferences
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.data.MediaEntry
import moe.styx.common.data.MediaPreferences
import moe.styx.common.extension.eqI
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.updateWatchedForID

class MediaPlayer(val initialEntryID: String, val startAt: Long = 0L) : PlayerBackendSink {
    val currentEntry = MutableStateFlow(initialEntryID)
    val mediaTitle = MutableStateFlow("")
    val cacheEnd = MutableStateFlow(0L)
    val progress = MutableStateFlow(0L)
    val fileLength = MutableStateFlow(0L)
    val trackList = MutableStateFlow(emptyList<PlayerTrack>())
    val chapters = MutableStateFlow(emptyList<Chapter>())
    val playbackStatus = MutableStateFlow<PlaybackStatus>(PlaybackStatus.Idle)
    val diagnostics = MutableStateFlow<PlayerDiagnostics?>(null)
    val playbackSpeed = MutableStateFlow(1.0f)
    val aspectMode = MutableStateFlow(VideoAspectMode.FIT)
    val subtitleDelayMs = MutableStateFlow(0L)
    val videoProcessingState = MutableStateFlow(
        VideoProcessingState(
            debandMode = DebandMode.readCurrent(),
            shaderPreset = ShaderPreset.readCurrent()
        )
    )
    val seekTick = MutableStateFlow(0)
    var playbackPercent = 0.0F
    var mainVm: MainDataViewModel? = null

    private val sinkScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val backend: PlayerBackendWithSurface = createPlayerBackend(this)
    private var shouldApplyInitialStart = true
    private var mediaPreferences: MediaPreferences? = null
    private var manualAudioOverrideId: Int? = null
    private var manualSubtitleOverrideId: Int? = null
    private var lastAutomaticTrackSelectionKey: String? = null

    val capabilities: PlayerBackendCapabilities
        get() = backend.capabilities

    fun setPlaying(playing: Boolean) {
        backend.setPlaying(playing)
    }

    fun seek(position: Long) {
        seekTick.value += 1
        backend.seek(position)
    }

    fun setSubtitleTrack(id: Int) {
        manualSubtitleOverrideId = id
        lastAutomaticTrackSelectionKey = null
        backend.setSubtitleTrack(id)
    }

    fun setAudioTrack(id: Int) {
        manualAudioOverrideId = id
        lastAutomaticTrackSelectionKey = null
        backend.setAudioTrack(id)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4.0f)
        playbackSpeed.value = clamped
        backend.setPlaybackSpeed(clamped)
    }

    fun setAspectMode(mode: VideoAspectMode) {
        aspectMode.value = mode
        backend.setAspectMode(mode)
    }

    fun setSubtitleDelayMs(delayMs: Long) {
        subtitleDelayMs.value = delayMs
        backend.setSubtitleDelayMs(delayMs)
    }

    fun setDiagnosticsEnabled(enabled: Boolean) {
        backend.setDiagnosticsEnabled(enabled)
    }

    fun setDebandMode(mode: DebandMode) {
        DebandMode.save(mode)
        videoProcessingState.value = videoProcessingState.value.copy(debandMode = mode)
        backend.setDebandMode(mode)
    }

    fun setShaderPreset(preset: ShaderPreset) {
        ShaderPreset.save(preset)
        videoProcessingState.value = videoProcessingState.value.copy(shaderPreset = preset)
        backend.setShaderPreset(preset)
    }

    fun playEntry(mediaEntry: MediaEntry, scope: CoroutineScope) {
        updateWatchedForID(currentEntry.value, progress.value, playbackPercent)
        if (mainVm != null) {
            val mainVm = mainVm!!
            mainVm.updateData().joinAndSyncProgress(currentEntry.value, mainVm)
        } else
            Log.w(source = "MediaPlayer") { "MainVM was null!" }
        internalPlayEntry(mediaEntry, scope)
    }

    private fun internalPlayEntry(mediaEntry: MediaEntry, scope: CoroutineScope) {
        manualAudioOverrideId = null
        manualSubtitleOverrideId = null
        lastAutomaticTrackSelectionKey = null
        diagnostics.value = null
        scope.launch {
            currentEntry.emit(mediaEntry.GUID)
        }
    }

    @Composable
    fun PlayerComponent(entryList: List<MediaEntry>, preferences: MediaPreferences?) {
        val curEntryID by currentEntry.collectAsState()
        mediaPreferences = preferences
        backend.RenderSurface(Modifier, preferences)

        LaunchedEffect(preferences) {
            mediaPreferences = preferences
            lastAutomaticTrackSelectionKey = null
            applyAutomaticTrackSelection(trackList.value)
        }

        LaunchedEffect(curEntryID) {
            val mediaInfo = runCatching {
                Storage.stores.mediainfoStore.getOrEmpty().find { it.entryID eqI curEntryID }
            }.getOrNull()
            val bitDepthHint = mediaInfo?.videoBitdepth?.takeIf { it > 0 }
            videoProcessingState.value = videoProcessingState.value.copy(
                effectiveBitDepth = bitDepthHint,
                isDolbyVision = false,
                dolbyVisionProfile = null,
                isHdr = false
            )
            backend.setCurrentMediaBitDepthHint(bitDepthHint)

            val source = PlaybackSourceResolver.resolve(curEntryID, entryList)
            if (source is PlaybackSource.LocalFile) {
                delay(1)
            }
            val entryStart = if (shouldApplyInitialStart && curEntryID == initialEntryID) startAt else 0L
            shouldApplyInitialStart = false
            backend.load(source, entryStart)
        }
    }

    fun releasePlayer() {
        sinkScope.cancel()
        backend.release()
    }

    override fun onPlaybackStatus(status: PlaybackStatus) {
        playbackStatus.value = status
    }

    override fun onMediaTitle(title: String) {
        mediaTitle.value = title
    }

    override fun onProgress(seconds: Long) {
        progress.value = seconds
    }

    override fun onDuration(seconds: Long) {
        fileLength.value = seconds
    }

    override fun onCacheEnd(seconds: Long) {
        cacheEnd.value = seconds
    }

    override fun onPlaybackPercent(percent: Float) {
        playbackPercent = percent
    }

    override fun onTracks(tracks: List<PlayerTrack>) {
        trackList.value = tracks
        if (backend.id == PlayerBackendId.MEDIA3) {
            sinkScope.launch {
                applyAutomaticTrackSelection(tracks)
            }
        }
    }

    override fun onChapters(chapters: List<Chapter>) {
        this.chapters.value = chapters.normalizedSorted()
    }

    override fun onDiagnostics(diagnostics: PlayerDiagnostics) {
        this.diagnostics.value = diagnostics
    }

    override fun onVideoProcessingState(state: VideoProcessingState) {
        this.videoProcessingState.value = state
    }

    override fun onError(source: String, message: String, throwable: Throwable?) {
        Log.e(source, throwable) { message }
    }

    private fun applyAutomaticTrackSelection(tracks: List<PlayerTrack>) {
        if (backend.id != PlayerBackendId.MEDIA3) return
        if (tracks.none { it.type == PlayerTrackType.AUDIO || it.type == PlayerTrackType.SUBTITLE }) return

        val key = automaticTrackSelectionKey(tracks)
        if (lastAutomaticTrackSelectionKey == key) return
        lastAutomaticTrackSelectionKey = key

        val result = TrackPreferenceSelector.select(
            TrackSelectionInput(
                tracks = tracks,
                mediaPreferences = mediaPreferences,
                languagePreferences = playerLanguagePreferences(),
                manualAudioOverrideId = manualAudioOverrideId,
                manualSubtitleOverrideId = manualSubtitleOverrideId
            )
        )

        if (manualAudioOverrideId == null && result.audioTrackId != null) {
            val selectedAudioId = tracks.firstOrNull { it.type == PlayerTrackType.AUDIO && it.isSelected }?.id
            if (selectedAudioId != result.audioTrackId) {
                backend.setAudioTrack(result.audioTrackId)
            }
        }

        if (manualSubtitleOverrideId == null) {
            val selectedSubtitleId = tracks.firstOrNull { it.type == PlayerTrackType.SUBTITLE && it.isSelected }?.id
            when {
                result.subtitlesDisabled && selectedSubtitleId != null -> backend.setSubtitleTrack(-1)

                !result.subtitlesDisabled && result.subtitleTrackId != null && selectedSubtitleId != result.subtitleTrackId ->
                    backend.setSubtitleTrack(result.subtitleTrackId)
            }
        }
    }

    private fun playerLanguagePreferences(): PlayerLanguagePreferences {
        val pref = MpvPreferences.getOrDefault()
        return PlayerLanguagePreferences(
            preferredAudioLanguages = pref.getAlangArg(mediaPreferences).split(","),
            preferredSubtitleLanguages = pref.getSlangArg(mediaPreferences).split(",")
        )
    }

    private fun automaticTrackSelectionKey(tracks: List<PlayerTrack>): String = buildString {
        append(currentEntry.value)
        append('|')
        append(mediaPreferences.hashCode())
        append('|')
        append(manualAudioOverrideId)
        append('|')
        append(manualSubtitleOverrideId)
        tracks.forEach { track ->
            append('|')
            append(track.id)
            append(':')
            append(track.type)
            append(':')
            append(track.language)
            append(':')
            append(track.title)
            append(':')
            append(track.isDefault)
            append(':')
            append(track.isForced)
            append(':')
            append(track.isSelected)
        }
    }
}

sealed class PlaybackStatus {
    data object Idle : PlaybackStatus()
    data object Playing : PlaybackStatus()
    data object Paused : PlaybackStatus()
    data object EOF : PlaybackStatus()
    data object Buffering : PlaybackStatus()
    data object Seeking : PlaybackStatus()
}
