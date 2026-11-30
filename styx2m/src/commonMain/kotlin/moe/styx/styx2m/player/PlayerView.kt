package moe.styx.styx2m.player

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import io.github.hristogochev.vortex.screen.ScreenTransition
import kotlinx.coroutines.flow.combine
import moe.styx.common.compose.extensions.findNext
import moe.styx.common.compose.extensions.findPrevious
import moe.styx.common.compose.extensions.joinAndSyncProgress
import moe.styx.common.compose.lifecycle.ObserveLifecycleEvents
import moe.styx.common.compose.navigation.Screen
import moe.styx.common.compose.navigation.ScreenKey
import moe.styx.common.compose.navigation.rememberNavigatorScreenModel
import moe.styx.common.compose.threads.Heartbeats
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.utils.LocalIsTv
import moe.styx.common.compose.viewmodels.ListPosViewModel
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.data.MediaActivity
import moe.styx.common.extension.eqI
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.misc.KeepScreenOn
import moe.styx.styx2m.misc.updateWatchedForID
import moe.styx.styx2m.player.touch.TouchPlayerContent
import moe.styx.styx2m.player.tv.TvPlayerContent
import kotlin.jvm.Transient

class PlayerView(
    val entryID: String,
    private val startAt: Long = 0L,
    override val onAppearTransition: ScreenTransition? = null
) : Screen {
    override val key: ScreenKey
        get() = "player-$entryID-$startAt"

    @Transient
    var mediaPlayer: MediaPlayer = MediaPlayer(entryID, startAt)

    @Composable
    override fun Content() {
        val nav = LocalGlobalNavigator.current
        val isTv = LocalIsTv.current
        val scope = rememberCoroutineScope()
        val sm = nav.rememberNavigatorScreenModel("main-vm") { MainDataViewModel() }
        val storage by sm.storageFlow.collectAsState()
        val (_, mediaStorage) = remember(storage) { sm.getMediaStorageForEntryID(entryID, storage) }

        KeepScreenOn()

        ObserveLifecycleEvents { event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                mediaPlayer.setPlaying(false)
            }
        }

        LaunchedEffect(Unit) {
            mediaPlayer.mainVm = sm
        }

        val currentEntryState by mediaPlayer.currentEntry.collectAsState()
        val playbackStatus by mediaPlayer.playbackStatus.collectAsState()
        val mediaTitle by mediaPlayer.mediaTitle.collectAsState()
        val fileLength by mediaPlayer.fileLength.collectAsState()
        val seekTick by mediaPlayer.seekTick.collectAsState()

        val currentEntry = remember(currentEntryState, mediaStorage.entries) {
            mediaStorage.entries.find { it.GUID eqI currentEntryState }
        }
        val next =
            remember(currentEntry, mediaStorage.media) { currentEntry?.let { mediaStorage.entries.findNext(currentEntry, mediaStorage.media) } }
        val prev =
            remember(currentEntry, mediaStorage.media) { currentEntry?.let { mediaStorage.entries.findPrevious(currentEntry, mediaStorage.media) } }

        val tvEpisodeListPosModel = if (isTv && mediaStorage.media.GUID.isNotBlank()) {
            nav.rememberNavigatorScreenModel("tv-episode-pos-${mediaStorage.media.GUID}") { ListPosViewModel() }
        } else {
            null
        }

        DisposableEffect(Unit) {
            onDispose {
                val activeEntryId = mediaPlayer.currentEntry.value
                if (tvEpisodeListPosModel != null && activeEntryId.isNotBlank()) {
                    tvEpisodeListPosModel.focusedKey = activeEntryId
                    tvEpisodeListPosModel.restoreFocus = true
                }
                mediaPlayer.releasePlayer()
                Heartbeats.mediaActivity = null
                updateWatchedForID(activeEntryId, mediaPlayer.progress.value, mediaPlayer.playbackPercent)
                sm.updateData(true).joinAndSyncProgress(activeEntryId, sm)
            }
        }

        LaunchedEffect(mediaPlayer, currentEntry) {
            if (currentEntry == null) return@LaunchedEffect
            combine(mediaPlayer.progress, mediaPlayer.playbackStatus) { progress, status ->
                MediaActivity(currentEntry.GUID, progress, status == PlaybackStatus.Playing)
            }.collect { activity ->
                Heartbeats.mediaActivity = activity
            }
        }

        val sessionSubtitle = remember(mediaStorage.media, currentEntry) {
            if (mediaStorage.media.isSeries.toBoolean() && currentEntry != null) {
                buildList {
                    if (currentEntry.entryNumber.isNotBlank()) add("Episode ${currentEntry.entryNumber}")
                    val epName = currentEntry.nameEN?.takeIf { it.isNotBlank() } ?: currentEntry.nameDE?.takeIf { it.isNotBlank() }
                    if (!epName.isNullOrBlank()) add(epName)
                }.joinToString(" · ").takeIf { it.isNotBlank() }
            } else {
                null
            }
        }

        PlayerMediaSessionEffect(
            title = mediaStorage.media.name.ifBlank { mediaTitle.ifBlank { "Styx2m" } },
            subtitle = sessionSubtitle,
            artworkPath = mediaStorage.image?.let { img ->
                // Pass cached local image path if available in app image cache directory.
                null
            },
            durationSeconds = fileLength,
            positionProvider = { mediaPlayer.progress.value },
            seekTick = seekTick,
            playbackStatus = playbackStatus,
            hasNext = next != null,
            hasPrevious = prev != null,
            onPlay = { mediaPlayer.setPlaying(true) },
            onPause = { mediaPlayer.setPlaying(false) },
            onSeekTo = { position ->
                mediaPlayer.seek(clampSeekPosition(position, mediaPlayer.fileLength.value))
            },
            onNext = { next?.let { mediaPlayer.playEntry(it, scope) } },
            onPrevious = { prev?.let { mediaPlayer.playEntry(it, scope) } }
        )

        var isRotationLocked by rememberSaveable { mutableStateOf(false) }

        RequestPlayerRotationLock(isRotationLocked)
        HandlePlayerInsets()

        if (isTv) {
            TvPlayerContent(
                nav = nav,
                mediaPlayer = mediaPlayer,
                mediaStorage = mediaStorage,
                playbackStatus = playbackStatus,
                currentEntry = currentEntry,
                nextEntry = next,
                previousEntry = prev
            )
        } else {
            TouchPlayerContent(
                nav = nav,
                mediaPlayer = mediaPlayer,
                mediaStorage = mediaStorage,
                playbackStatus = playbackStatus,
                currentEntry = currentEntry,
                nextEntry = next,
                previousEntry = prev,
                isRotationLocked = isRotationLocked,
                onToggleRotationLock = { isRotationLocked = !isRotationLocked }
            )
        }
    }
}
