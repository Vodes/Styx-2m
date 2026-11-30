package moe.styx.styx2m.views.tv.comp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.russhwolf.settings.get
import io.kamel.image.KamelImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.search.MediaSearch
import moe.styx.common.compose.extensions.clickableNoIndicator
import moe.styx.common.compose.extensions.getPainter
import moe.styx.common.compose.extensions.readableSize
import moe.styx.common.compose.extensions.removeSomeHTMLTags
import moe.styx.common.compose.settings
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.viewmodels.ListPosViewModel
import moe.styx.common.compose.viewmodels.MainDataViewModelStorage
import moe.styx.common.data.Image
import moe.styx.common.data.Media
import moe.styx.common.data.MediaEntry
import moe.styx.common.extension.eqI
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.misc.handleDPadKeyEvents
import moe.styx.styx2m.misc.pushMediaView

private class TvBrowserFocusState {
    var focusedIndex: Int? = null
    var headerHasFocus: Boolean = false
    var initialListFocusHandled: Boolean = false
    var resetListTargetToStart: Boolean = false
    var previousMediaIds: List<String> = emptyList()
}

@Composable
fun TvMediaBrowser(
    mediaSearch: MediaSearch,
    storage: MainDataViewModelStorage,
    mediaList: List<Media>,
    listPosViewModel: ListPosViewModel,
    showUnseen: Boolean = false
) {
    val nav = LocalGlobalNavigator.current
    val scope = rememberCoroutineScope()
    val focusState = remember { TvBrowserFocusState() }
    val preferGerman = remember { settings["prefer-german-metadata", false] }
    val searchFocusRequester = remember { FocusRequester() }
    val controlsFocusRequester = remember { FocusRequester() }
    val mediaIds = remember(mediaList) { mediaList.map(Media::GUID) }
    val initialListItemIndex = remember(listPosViewModel.scrollIndex, listPosViewModel.scrollOffset, listPosViewModel.focusedKey) {
        if (
            listPosViewModel.scrollIndex > 0 ||
            listPosViewModel.scrollOffset > 0 ||
            listPosViewModel.focusedKey.isNotBlank()
        ) {
            listPosViewModel.scrollIndex + 1
        } else {
            0
        }
    }
    val listState = rememberLazyListState(initialListItemIndex, listPosViewModel.scrollOffset)
    val imageById = storage.imageById
    val entriesByMediaId = storage.entriesByMediaId
    val unseenCountByMediaId = remember(showUnseen, storage.entryList, storage.watchedList) {
        if (!showUnseen) {
            emptyMap()
        } else {
            val watchedByEntryId = storage.watchedByEntryId
            entriesByMediaId.mapValues { (_, entries) ->
                entries.count { (watchedByEntryId[it.GUID.lowercase()]?.maxProgress ?: 0F) < 85F }
            }
        }
    }
    val focusRequesters = remember(mediaIds) {
        List(mediaList.size) { FocusRequester() }
    }

    suspend fun ensureItemVisible(index: Int) {
        val listIndex = index + 1
        val visibleItems = listState.layoutInfo.visibleItemsInfo
        if (visibleItems.isEmpty()) {
            listState.scrollToItem(listIndex)
            return
        }

        val firstVisible = visibleItems.first().index
        val lastVisible = visibleItems.last().index
        if (listIndex < firstVisible) {
            listState.scrollToItem(listIndex)
        } else if (listIndex >= lastVisible) {
            listState.scrollToItem((listIndex - 1).coerceAtLeast(0))
        }
    }

    fun preferredFocusIndex(): Int? {
        return when {
            mediaList.isEmpty() -> null
            focusState.resetListTargetToStart -> 0
            listPosViewModel.focusedKey.isNotBlank() -> {
                mediaList.indexOfFirst { it.GUID eqI listPosViewModel.focusedKey }
                    .takeIf { it >= 0 }
            }

            focusState.focusedIndex != null && focusState.focusedIndex in mediaList.indices -> focusState.focusedIndex
            else -> listPosViewModel.scrollIndex.coerceIn(0, mediaList.lastIndex)
        }
    }

    LaunchedEffect(mediaIds) {
        val resultsChanged = focusState.previousMediaIds != mediaIds
        focusState.previousMediaIds = mediaIds

        if (resultsChanged && focusState.headerHasFocus) {
            focusState.focusedIndex = null
            focusState.resetListTargetToStart = true
            listPosViewModel.scrollIndex = 0
            listPosViewModel.scrollOffset = 0
            listPosViewModel.focusedKey = ""
            listState.scrollToItem(0)
        }

        if (mediaList.isEmpty()) {
            focusState.focusedIndex = null
            return@LaunchedEffect
        }

        val initialIndex = preferredFocusIndex() ?: 0
        if (!focusState.initialListFocusHandled && !focusState.headerHasFocus) {
            ensureItemVisible(initialIndex)
            delay(32)
            focusRequesters.getOrNull(initialIndex)?.requestFocus()
            focusState.initialListFocusHandled = true
        } else if (focusState.focusedIndex !in mediaList.indices) {
            focusState.focusedIndex = initialIndex
        }
    }

    fun moveFocus(fromIndex: Int, step: Int) {
        if (mediaList.isEmpty()) {
            return
        }

        val target = fromIndex + step
        if (target !in mediaList.indices) {
            return
        }

        scope.launch {
            ensureItemVisible(target)
            focusRequesters.getOrNull(target)?.requestFocus()
        }
    }

    fun focusListTarget() {
        preferredFocusIndex()?.let { target ->
            scope.launch {
                ensureItemVisible(target)
                focusRequesters.getOrNull(target)?.requestFocus()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Surface(
            Modifier.fillMaxSize().padding(10.dp, 8.dp, 10.dp, 10.dp),
            shape = AppShapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp),
            tonalElevation = 1.dp
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "tv-search-header", contentType = "header") {
                    TvMediaSearchHeader(
                        mediaSearch = mediaSearch,
                        searchFocusRequester = searchFocusRequester,
                        controlsFocusRequester = controlsFocusRequester,
                        onHeaderFocused = {
                            focusState.headerHasFocus = true
                        },
                        onMoveDownToList = {
                            if (mediaList.isNotEmpty()) {
                                focusListTarget()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (mediaList.isEmpty()) {
                    item(key = "tv-empty-state", contentType = "empty") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No media matched the current filters.", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    return@LazyColumn
                }

                itemsIndexed(
                    mediaList,
                    key = { _, media -> media.GUID },
                    contentType = { _, _ -> "media" }
                ) { index, media ->
                    val mediaId = media.GUID.lowercase()
                    val entries = entriesByMediaId[mediaId].orEmpty()
                    TvMediaListItem(
                        media = media,
                        image = imageById[media.thumbID?.lowercase()],
                        entries = entries,
                        preferGerman = preferGerman,
                        focusRequester = focusRequesters[index],
                        unseenCount = unseenCountByMediaId[mediaId] ?: 0,
                        onFocused = {
                            focusState.headerHasFocus = false
                            focusState.resetListTargetToStart = false
                            focusState.focusedIndex = index
                            listPosViewModel.scrollIndex = index
                            listPosViewModel.scrollOffset = 0
                            listPosViewModel.focusedKey = media.GUID
                        },
                        onMoveUp = if (index > 0) {
                            { moveFocus(index, -1) }
                        } else {
                            {
                                scope.launch {
                                    controlsFocusRequester.requestFocus()
                                }
                            }
                        },
                        onMoveDown = if (index < mediaList.lastIndex) {
                            { moveFocus(index, 1) }
                        } else {
                            null
                        },
                        onOpen = {
                            listPosViewModel.focusedKey = media.GUID
                            nav.pushMediaView(media)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TvMediaListItem(
    media: Media,
    image: Image?,
    entries: List<MediaEntry>,
    preferGerman: Boolean,
    focusRequester: FocusRequester,
    unseenCount: Int,
    onFocused: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onOpen: () -> Unit
) {
    var hasFocus by remember { mutableStateOf(false) }
    val synopsis = remember(media, preferGerman) {
        if (!media.synopsisDE.isNullOrBlank() && preferGerman) {
            media.synopsisDE
        } else {
            media.synopsisEN
        }?.removeSomeHTMLTags()
    }
    val genresLabel = remember(media.genres) {
        media.genres?.split(",")
            ?.asSequence()
            ?.map(String::trim)
            ?.filter(String::isNotEmpty)
            ?.take(3)
            ?.joinToString("  •  ")
            .orEmpty()
    }
    val interactionSource = remember { MutableInteractionSource() }
    val progressLabel = remember(media, entries, unseenCount) {
        if (media.isSeries.toBoolean()) {
            buildList {
                add("${entries.size} episodes")
                if (unseenCount > 0) {
                    add("$unseenCount unwatched")
                }
            }.joinToString("  •  ")
        } else {
            entries.firstOrNull()?.fileSize?.readableSize() ?: "Movie"
        }
    }

    Box(
        Modifier.fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged {
                hasFocus = it.isFocused
                if (it.isFocused) {
                    onFocused()
                }
            }
            .handleDPadKeyEvents(onUp = onMoveUp, onDown = onMoveDown, onEnter = onOpen)
            .focusable(interactionSource = interactionSource)
            .clickableNoIndicator { onOpen() }
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth()
                .border(
                    2.dp,
                    if (hasFocus) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                    AppShapes.large
                ),
            shape = AppShapes.large,
            tonalElevation = if (hasFocus) 4.dp else 1.dp,
            color = MaterialTheme.colorScheme.surfaceColorAtElevation(if (hasFocus) 4.dp else 1.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                TvMediaPoster(mediaName = media.name, image = image)

                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        media.name,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = if (hasFocus) FontWeight.SemiBold else FontWeight.Medium
                    )
                    if (genresLabel.isNotBlank()) {
                        Text(
                            genresLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        progressLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!synopsis.isNullOrBlank()) {
                        Text(
                            synopsis,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    Text(
                        "Press center to open details.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (hasFocus) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }

        if (unseenCount > 0) {
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                shape = AppShapes.large,
                color = MaterialTheme.colorScheme.secondary,
                tonalElevation = 3.dp
            ) {
                Text(
                    unseenCount.toString(),
                    modifier = Modifier.padding(10.dp, 5.dp),
                    color = MaterialTheme.colorScheme.onSecondary,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun TvMediaPoster(
    mediaName: String,
    image: Image?
) {
    val painter = image?.getPainter()
    Box(Modifier.width(96.dp).aspectRatio(0.71f)) {
        if (painter != null) {
            KamelImage(
                { painter },
                contentDescription = mediaName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().padding(2.dp).clip(AppShapes.medium),
                onLoading = {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                }
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    mediaName,
                    modifier = Modifier.padding(12.dp),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
