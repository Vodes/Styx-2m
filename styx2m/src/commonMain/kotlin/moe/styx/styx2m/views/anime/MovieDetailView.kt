package moe.styx.styx2m.views.anime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.russhwolf.settings.set
import moe.styx.common.compose.components.anime.*
import moe.styx.common.compose.components.layout.MainScaffold
import moe.styx.common.compose.extensions.joinAndSyncProgress
import moe.styx.common.compose.extensions.readableSize
import moe.styx.common.compose.http.login
import moe.styx.common.compose.navigation.Navigator
import moe.styx.common.compose.navigation.Screen
import moe.styx.common.compose.navigation.ScreenKey
import moe.styx.common.compose.navigation.rememberNavigatorScreenModel
import moe.styx.common.compose.settings
import moe.styx.common.compose.threads.RequestQueue
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.utils.LocalLayoutSize
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.data.MediaEntry
import moe.styx.common.data.MediaWatched
import moe.styx.common.extension.currentUnixSeconds
import moe.styx.styx2m.components.AboutAndRelations
import moe.styx.styx2m.misc.getProgress
import moe.styx.styx2m.misc.pushMediaView
import moe.styx.styx2m.player.PlayerView

class MovieDetailView(private val mediaID: String) : Screen {

    override val key: ScreenKey
        get() = mediaID

    @Composable
    override fun Content() {
        val nav = LocalGlobalNavigator.current
        val sm = nav.rememberNavigatorScreenModel("main-vm") { MainDataViewModel() }
        val storage by sm.storageFlow.collectAsState()
        val mediaStorage = remember(storage) { sm.getMediaStorageForID(mediaID, storage) }
        val movieEntry = mediaStorage.entries.getOrNull(0)

        if (mediaStorage.image == null) {
            nav.pop()
            return
        }
        val sizes = LocalLayoutSize.current
        val watched = remember(movieEntry, storage.watchedList) {
            movieEntry?.let { storage.watchedByEntryId[it.GUID.lowercase()] }
        }
        var showMediaInfoDialog by remember { mutableStateOf(false) }
        if (showMediaInfoDialog && movieEntry != null) {
            MediaInfoDialog(movieEntry) { showMediaInfoDialog = false }
        }
        MainScaffold(Modifier.fillMaxSize(), title = mediaStorage.media.name, actions = {
            MediaPreferencesIconButton(mediaStorage.preferences, mediaStorage.media, sm)
        }) {
            val scrollState = rememberScrollState()
            ElevatedCard(Modifier.fillMaxSize().padding(2.dp)) {
                if (sizes.isWide) {
                    Row(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(0.5F).verticalScroll(scrollState)) {
                            StupidImageNameArea(mediaStorage, requiredMaxHeight = 535.dp)
                            PlaycontrolRow(nav, false, movieEntry, watched, sm) { showMediaInfoDialog = !showMediaInfoDialog }
                        }
                        VerticalDivider(Modifier.fillMaxHeight().padding(10.dp), thickness = 3.dp)
                        Column(Modifier.weight(0.5F).padding(0.dp, 8.dp).verticalScroll(rememberScrollState())) {
                            AboutAndRelations(mediaStorage, nav, sizes) {
                                settings["episode-list-index"] = 0
                                nav.pushMediaView(it, true)
                            }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
                        StupidImageNameArea(mediaStorage, requiredMaxHeight = 535.dp)
                        PlaycontrolRow(nav, true, movieEntry, watched, sm) { showMediaInfoDialog = !showMediaInfoDialog }
                        HorizontalDivider(Modifier.fillMaxWidth().padding(10.dp))
                        AboutAndRelations(mediaStorage, nav, sizes) {
                            settings["episode-list-index"] = 0
                            nav.pushMediaView(it, true)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun PlaycontrolRow(
        nav: Navigator,
        limitWidth: Boolean = true,
        movieEntry: MediaEntry?,
        watched: MediaWatched?,
        mainVm: MainDataViewModel,
        onClickMediaInfo: () -> Unit
    ) {
        val mod = if (limitWidth) Modifier.padding(6.dp).widthIn(0.dp, 560.dp)
        else Modifier.padding(6.dp)
        Column(mod.fillMaxWidth()) {
            Row(Modifier.padding(3.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({
                    if (movieEntry == null)
                        return@IconButton
                    nav.push(PlayerView(movieEntry.GUID, watched.getProgress()))
                }) { Icon(Icons.Filled.PlayArrow, "Play this movie") }
                IconButton({
                    onClickMediaInfo()
                }) { Icon(Icons.Filled.Info, "Media information") }

                if (watched != null) {
                    IconButton(onClick = {
                        movieEntry?.let {
                            RequestQueue.removeWatched(movieEntry)
                            mainVm.updateData(true).joinAndSyncProgress(movieEntry, mainVm)
                        }
                    }) { Icon(Icons.Default.VisibilityOff, "Set Unwatched") }
                } else {
                    IconButton(onClick = {
                        movieEntry?.let {
                            RequestQueue.updateWatched(
                                MediaWatched(movieEntry.GUID, login?.userID ?: "", currentUnixSeconds(), 0, 0F, 100F)
                            )
                            mainVm.updateData(true).joinAndSyncProgress(movieEntry, mainVm)
                        }
                    }) { Icon(Icons.Default.Visibility, "Set Watched") }
                }
                if (movieEntry != null)
                    MovieDownloadRow(movieEntry, Modifier.padding(3.dp))
                Spacer(Modifier.weight(1f))
                val sizeLabel = remember(movieEntry?.fileSize) { movieEntry?.fileSize?.readableSize() ?: "" }
                Text(sizeLabel, style = MaterialTheme.typography.bodyMedium)
            }
            if (watched != null) {
                WatchedIndicator(watched, Modifier.fillMaxWidth().padding(0.dp, 2.dp, 0.dp, 5.dp))
            }
        }
    }
}
