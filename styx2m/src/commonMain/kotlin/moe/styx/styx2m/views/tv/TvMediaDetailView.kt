package moe.styx.styx2m.views.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.styx.common.compose.viewmodels.ListPosViewModel
import com.russhwolf.settings.get
import kotlinx.coroutines.launch
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.anime.EpisodeList
import moe.styx.common.compose.components.anime.MediaGenreListing
import moe.styx.common.compose.components.anime.MediaRelations
import moe.styx.common.compose.components.anime.StupidImageNameArea
import moe.styx.common.compose.components.buttons.FavouriteIconButton
import moe.styx.common.compose.components.layout.MainScaffold
import moe.styx.common.compose.extensions.removeSomeHTMLTags
import moe.styx.common.compose.navigation.Screen
import moe.styx.common.compose.navigation.ScreenKey
import moe.styx.common.compose.navigation.rememberNavigatorScreenModel
import moe.styx.common.compose.navigation.screenModelScope
import moe.styx.common.compose.settings
import moe.styx.common.compose.threads.RequestQueue
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.compose.viewmodels.MainDataViewModelStorage
import moe.styx.common.compose.viewmodels.MediaStorage
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.misc.pushMediaView
import moe.styx.styx2m.player.PlayerView
import moe.styx.styx2m.views.tv.comp.entryToPlay
import moe.styx.styx2m.views.tv.comp.playLabel
import moe.styx.styx2m.views.tv.comp.progressFor

class TvMediaDetailView(private val mediaID: String) : Screen {

    override val key: ScreenKey
        get() = mediaID

    @Composable
    override fun Content() {
        val nav = LocalGlobalNavigator.current
        val sm = nav.rememberNavigatorScreenModel("main-vm") { MainDataViewModel() }
        val episodeListPosModel = nav.rememberNavigatorScreenModel("tv-episode-pos-$mediaID") { ListPosViewModel() }
        val storage by sm.storageFlow.collectAsState()
        val mediaStorage = remember(storage) { sm.getMediaStorageForID(mediaID, storage) }

        MainScaffold(
            title = mediaStorage.media.name,
            actions = {
                FavouriteIconButton(mediaStorage.media, sm, storage)
            }
        ) {
            if (mediaStorage.media.isSeries.toBoolean()) {
                val showSelection = remember { mutableStateOf(false) }
                val restoreEntryId = remember(episodeListPosModel.restoreFocus, episodeListPosModel.focusedKey) {
                    episodeListPosModel.focusedKey.takeIf { episodeListPosModel.restoreFocus && it.isNotBlank() }
                }
                val initialEpisodeIndex = remember(mediaStorage.entries, restoreEntryId) {
                    restoreEntryId?.let { targetId ->
                        mediaStorage.entries.indexOfFirst { it.GUID.equals(targetId, true) }.takeIf { it != null && it >= 0 }
                    } ?: 0
                }
                val episodeListResetKey = remember(mediaStorage.entries) {
                    "${mediaStorage.entries.firstOrNull()?.GUID.orEmpty()}-${mediaStorage.entries.size}"
                }

                Surface(
                    Modifier.fillMaxSize().padding(12.dp),
                    shape = AppShapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp),
                    tonalElevation = 1.dp
                ) {
                    key(episodeListResetKey) {
                        val listState = rememberLazyListState(
                            initialFirstVisibleItemIndex = if (restoreEntryId != null) {
                                initialEpisodeIndex + 1
                            } else {
                                episodeListPosModel.scrollIndex
                            },
                            initialFirstVisibleItemScrollOffset = if (restoreEntryId != null) {
                                0
                            } else {
                                episodeListPosModel.scrollOffset
                            }
                        )
                        LaunchedEffect(listState) {
                            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                                .collect { (index, offset) ->
                                    if (!episodeListPosModel.restoreFocus) {
                                        episodeListPosModel.scrollIndex = index
                                        episodeListPosModel.scrollOffset = offset
                                    }
                                }
                        }
                        EpisodeList(
                            storage,
                            mediaStorage,
                            showSelection,
                            null,
                            listState,
                            canShowMediaInfo = false,
                            focusedEntryId = restoreEntryId,
                            onEntryFocused = { entry, index ->
                                episodeListPosModel.focusedKey = entry.GUID
                                if (restoreEntryId != null && entry.GUID.equals(restoreEntryId, true)) {
                                    episodeListPosModel.restoreFocus = false
                                }
                            },
                            onPlay = { entry ->
                                episodeListPosModel.focusedKey = entry.GUID
                                episodeListPosModel.restoreFocus = true
                                nav.push(PlayerView(entry.GUID, storage.progressFor(entry)))
                                ""
                            }
                        ) {
                            TvDetailSidebar(
                                mediaStorage = mediaStorage,
                                storage = storage,
                                sm = sm,
                                modifier = Modifier.fillMaxWidth(),
                                scrollable = false,
                                footerText = "Continue down for episodes."
                            )
                            HorizontalDivider(Modifier.fillMaxWidth().padding(18.dp, 0.dp, 18.dp, 8.dp))
                        }
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Surface(
                        Modifier.fillMaxWidth().weight(1f),
                        shape = AppShapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp),
                        tonalElevation = 1.dp
                    ) {
                        TvDetailSidebar(
                            mediaStorage = mediaStorage,
                            storage = storage,
                            sm = sm,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun TvDetailSidebar(
        mediaStorage: MediaStorage,
        storage: MainDataViewModelStorage,
        sm: MainDataViewModel,
        modifier: Modifier = Modifier,
        scrollable: Boolean = true,
        footerText: String? = null
    ) {
        val nav = LocalGlobalNavigator.current
        val scrollState = rememberScrollState()
        val preferGerman = settings["prefer-german-metadata", false]
        val synopsis = remember(mediaStorage, preferGerman) {
            if (!mediaStorage.media.synopsisDE.isNullOrBlank() && preferGerman) {
                mediaStorage.media.synopsisDE
            } else {
                mediaStorage.media.synopsisEN
            }?.removeSomeHTMLTags()
        }
        val playLabel = remember(mediaStorage, storage.watchedList) { storage.playLabel(mediaStorage) }

        Column(
            modifier
                .then(if (scrollable) Modifier.verticalScroll(scrollState) else Modifier)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StupidImageNameArea(
                mediaStorage,
                modifier = Modifier.fillMaxWidth(),
                dynamicMaxWidth = 1600.dp,
                requiredMinHeight = 320.dp,
                requiredMaxHeight = 520.dp,
                requiredMaxWidth = 360.dp,
                enforceConstraints = true,
                showMappingIcons = false
            ) {
                Text("About", Modifier.padding(6.dp, 2.dp), style = MaterialTheme.typography.titleLarge)
                MediaGenreListing(mediaStorage.media)
                if (!synopsis.isNullOrBlank()) {
                    Text(
                        synopsis,
                        modifier = Modifier.padding(6.dp),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }

            TvPrimaryActionButton(playLabel) {
                val entry = storage.entryToPlay(mediaStorage) ?: return@TvPrimaryActionButton
                nav.push(PlayerView(entry.GUID, storage.progressFor(entry)))
            }

            TvSecondaryActionButton("Mark As Watched") {
                val job = RequestQueue.addMultipleWatched(mediaStorage.entries)
                sm.screenModelScope.launch {
                    job.join()
                    sm.updateData(true).join()
                }
            }

            TvOutlinedActionButton("Mark As Unwatched") {
                val job = RequestQueue.removeMultipleWatched(mediaStorage.entries)
                sm.screenModelScope.launch {
                    job.join()
                    sm.updateData(true).join()
                }
            }

            if (mediaStorage.prequel != null || mediaStorage.sequel != null) {
                Surface(
                    shape = AppShapes.large,
                    color = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
                    tonalElevation = 1.dp
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(
                            "Related",
                            modifier = Modifier.padding(0.dp, 0.dp, 0.dp, 8.dp),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        MediaRelations(mediaStorage) { nav.pushMediaView(it) }
                    }
                }
            }

            if (!footerText.isNullOrBlank()) {
                Text(
                    footerText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    @Composable
    private fun TvPrimaryActionButton(text: String, onClick: () -> Unit) {
        var isFocused by remember { mutableStateOf(false) }

        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused }
                .border(
                    2.dp,
                    if (isFocused) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                    AppShapes.large
                )
                .heightIn(min = 48.dp),
            shape = AppShapes.large,
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, focusedElevation = 0.dp, pressedElevation = 0.dp)
        ) {
            Text(text, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun TvSecondaryActionButton(text: String, onClick: () -> Unit) {
        var isFocused by remember { mutableStateOf(false) }

        FilledTonalButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused }
                .border(
                    2.dp,
                    if (isFocused) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                    AppShapes.large
                )
                .heightIn(min = 48.dp),
            shape = AppShapes.large,
            elevation = ButtonDefaults.filledTonalButtonElevation(defaultElevation = 0.dp, focusedElevation = 0.dp, pressedElevation = 0.dp)
        ) {
            Text(text, fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium)
        }
    }

    @Composable
    private fun TvOutlinedActionButton(text: String, onClick: () -> Unit) {
        var isFocused by remember { mutableStateOf(false) }

        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused }
                .border(
                    2.dp,
                    if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    AppShapes.large
                )
                .heightIn(min = 48.dp),
            shape = AppShapes.large,
            border = ButtonDefaults.outlinedButtonBorder(enabled = true)
        ) {
            Text(text, fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium)
        }
    }
}
