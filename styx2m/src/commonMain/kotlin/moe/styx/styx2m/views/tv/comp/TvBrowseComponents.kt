package moe.styx.styx2m.views.tv.comp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.russhwolf.settings.get
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.styx.common.compose.components.search.MediaSearch
import moe.styx.common.compose.extensions.*
import moe.styx.common.compose.settings
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.utils.SearchState
import moe.styx.common.compose.viewmodels.ListPosViewModel
import moe.styx.common.compose.viewmodels.MainDataViewModelStorage
import moe.styx.common.data.Media
import moe.styx.common.extension.eqI
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.misc.pushMediaView
import moe.styx.styx2m.player.PlayerView

private const val TV_GRID_COLUMNS = 6

@Composable
fun TvMediaBrowser(
    title: String,
    mediaSearch: MediaSearch,
    searchState: SearchState,
    storage: MainDataViewModelStorage,
    mediaList: List<Media>,
    listPosViewModel: ListPosViewModel,
    showUnseen: Boolean = false
) {
    val nav = LocalGlobalNavigator.current
    val scope = rememberCoroutineScope()
    val preferGerman = remember { settings["prefer-german-metadata", false] }

    val activeFilterCount = searchState.selectedCategories.size + searchState.selectedGenres.size
    val hasResettable = activeFilterCount > 0 || searchState.search.isNotBlank()

    var showSortDialog by remember { mutableStateOf(false) }
    var showFiltersDialog by remember { mutableStateOf(false) }

    val sortChipFocus = remember { FocusRequester() }
    val filterChipFocus = remember { FocusRequester() }
    val gridRestoreRequester = remember { FocusRequester() }
    val lastItemRequester = remember { FocusRequester() }

    val listKey = remember(mediaList) {
        Triple(mediaList.size, mediaList.firstOrNull()?.GUID, mediaList.lastOrNull()?.GUID)
    }
    val initialRestoreIndex = remember(listKey) {
        listPosViewModel.focusedKey
            .takeIf { it.isNotBlank() }
            ?.let { key -> mediaList.indexOfFirst { it.GUID eqI key }.takeIf { it >= 0 } }
            ?: listPosViewModel.scrollIndex.coerceIn(0, (mediaList.size - 1).coerceAtLeast(0))
    }

    // Non-delegated state so D-pad focus changes only recompose TvFocusedMediaSpotlight, never the grid.
    val focusedIndexState = remember(listKey) { mutableIntStateOf(initialRestoreIndex) }
    val gridState = rememberLazyListState(
        initialFirstVisibleItemIndex = (initialRestoreIndex / TV_GRID_COLUMNS).coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = 0
    )

    LaunchedEffect(listKey) {
        if (mediaList.isEmpty()) {
            delay(32)
            sortChipFocus.requestFocusSafely()
            return@LaunchedEffect
        }
        val target = initialRestoreIndex.coerceIn(0, mediaList.lastIndex)
        val targetRow = target / TV_GRID_COLUMNS
        if (gridState.layoutInfo.visibleItemsInfo.none { it.index == targetRow }) {
            gridState.scrollToItem(targetRow)
            delay(24)
        } else {
            delay(32)
        }
        gridRestoreRequester.requestFocusSafely()
    }

    val imageById = storage.imageById
    val entriesByMediaId = storage.entriesByMediaId
    val unseenCountByMediaId = if (showUnseen) storage.unseenCountByMediaId else emptyMap()
    val lastRow = if (mediaList.isEmpty()) 0 else mediaList.lastIndex / TV_GRID_COLUMNS

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = mediaList.size.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .tvFocusGroup(
                        restoreFocus = false,
                        trapUp = true,
                        trapRight = true
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val sortArrow = if (searchState.sortDescending) "↓" else "↑"
                TvM3Chip(
                    text = "${searchState.sortType.displayName} $sortArrow",
                    icon = Icons.AutoMirrored.Filled.Sort,
                    focusRequester = sortChipFocus,
                    onClick = { showSortDialog = true }
                )

                if (mediaSearch.supportsFilters) {
                    TvM3Chip(
                        text = if (activeFilterCount > 0) "Filters ($activeFilterCount)" else "Filters",
                        icon = Icons.Default.FilterList,
                        selected = activeFilterCount > 0,
                        useSecondary = activeFilterCount > 0,
                        focusRequester = filterChipFocus,
                        onClick = { showFiltersDialog = true }
                    )
                }

                if (hasResettable) {
                    TvM3Chip(
                        text = "Reset",
                        icon = Icons.Default.Refresh,
                        onClick = {
                            mediaSearch.updateState { current ->
                                current.copy(
                                    search = "",
                                    selectedGenres = emptyList(),
                                    selectedCategories = emptyList()
                                )
                            }
                        }
                    )
                }

                TvClockText(modifier = Modifier.padding(start = 6.dp))
            }
        }

        if (mediaList.isNotEmpty()) {
            TvFocusedMediaSpotlight(
                mediaList = mediaList,
                focusedIndexState = focusedIndexState,
                storage = storage,
                showUnseen = showUnseen,
                preferGerman = preferGerman
            )
        }

        if (mediaList.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No titles match the current filters.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            TvLazyGrid(
                items = mediaList,
                columns = TV_GRID_COLUMNS,
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .focusRestorer(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
                horizontalSpacing = 12.dp,
                verticalSpacing = 14.dp,
                rowKey = { _, rowItems -> rowItems.first().GUID },
                contentType = "tv-poster-row"
            ) { index, media ->
                val mediaId = media.GUID.lowercase()
                val entries = entriesByMediaId[mediaId].orEmpty()
                val col = index % TV_GRID_COLUMNS
                val row = index / TV_GRID_COLUMNS
                val isRightEdge = col == TV_GRID_COLUMNS - 1 || index == mediaList.lastIndex
                val isLastRow = row == lastRow
                val isOrphanAboveRaggedRow = !isLastRow && (index + TV_GRID_COLUMNS > mediaList.lastIndex)

                val progress = remember(media.GUID, storage.revision) {
                    storage.mediaProgressFraction(media, entries)
                }

                val cardRequester = when {
                    index == initialRestoreIndex -> gridRestoreRequester
                    index == mediaList.lastIndex -> lastItemRequester
                    else -> null
                }

                TvPosterCard(
                    title = media.name,
                    image = media.thumbID?.lowercase()?.let(imageById::get),
                    unseenCount = unseenCountByMediaId[mediaId] ?: 0,
                    progress = progress,
                    focusRequester = cardRequester,
                    onFocused = {
                        focusedIndexState.intValue = index
                        listPosViewModel.scrollIndex = (index - col).coerceAtLeast(0)
                        listPosViewModel.scrollOffset = 0
                        listPosViewModel.focusedKey = media.GUID
                    },
                    onOpen = {
                        listPosViewModel.focusedKey = media.GUID
                        nav.pushMediaView(media)
                    },
                    onQuickPlay = {
                        if (nav.current is PlayerView) return@TvPosterCard
                        val entry = storage.entryToPlay(media, entries) ?: return@TvPosterCard
                        listPosViewModel.focusedKey = media.GUID
                        nav.push(PlayerView(entry.GUID, storage.progressFor(entry)))
                    },
                    modifier = Modifier.focusProperties {
                        if (isRightEdge) right = FocusRequester.Cancel
                        if (isLastRow) down = FocusRequester.Cancel
                        if (isOrphanAboveRaggedRow) down = lastItemRequester
                    }
                )
            }
        }
    }

    if (showSortDialog) {
        TvSortSelectionDialog(
            state = searchState,
            onDismiss = {
                showSortDialog = false
                scope.launch {
                    delay(24)
                    sortChipFocus.requestFocusSafely()
                }
            },
            onSelectSort = { sortType ->
                mediaSearch.updateState { current -> current.copy(sortType = sortType) }
                showSortDialog = false
                scope.launch {
                    delay(24)
                    sortChipFocus.requestFocusSafely()
                }
            },
            onToggleDirection = {
                mediaSearch.updateState { current -> current.copy(sortDescending = !current.sortDescending) }
            }
        )
    }

    if (showFiltersDialog) {
        TvFilterSelectionDialog(
            state = searchState,
            availableCategories = mediaSearch.categories,
            availableGenres = mediaSearch.genres,
            onDismiss = {
                showFiltersDialog = false
                scope.launch {
                    delay(24)
                    filterChipFocus.requestFocusSafely()
                }
            },
            onToggleCategory = { category ->
                mediaSearch.updateState { current ->
                    val next = current.selectedCategories.toMutableList()
                    if (next.any { it.GUID eqI category.GUID }) {
                        next.removeAll { it.GUID eqI category.GUID }
                    } else {
                        next.add(category)
                    }
                    current.copy(selectedCategories = next)
                }
            },
            onToggleGenre = { genre ->
                mediaSearch.updateState { current ->
                    val next = current.selectedGenres.toMutableList()
                    val existing = next.indexOfFirst { it eqI genre }
                    if (existing >= 0) next.removeAt(existing) else next.add(genre)
                    current.copy(selectedGenres = next)
                }
            },
            onClearAll = {
                mediaSearch.updateState { current ->
                    current.copy(selectedCategories = emptyList(), selectedGenres = emptyList())
                }
            }
        )
    }
}

@Composable
private fun TvFocusedMediaSpotlight(
    mediaList: List<Media>,
    focusedIndexState: State<Int>,
    storage: MainDataViewModelStorage,
    showUnseen: Boolean,
    preferGerman: Boolean
) {
    val media = mediaList.getOrNull(focusedIndexState.value) ?: return
    val mediaId = media.GUID.lowercase()
    val entries = storage.entriesByMediaId[mediaId].orEmpty()
    val unseenCount = if (showUnseen) storage.unseenCountByMediaId[mediaId] ?: 0 else 0
    val synopsis = remember(media.GUID, preferGerman) { media.localizedSynopsis(preferGerman) }
    val genresLabel = remember(media.GUID) { media.genreList(limit = 4).joinToString(" · ") }
    val metaLabel = remember(media.GUID, entries.size, unseenCount) {
        if (media.isSeries.toBoolean()) {
            buildList {
                add("${entries.size} episodes")
                if (unseenCount > 0) add("$unseenCount unwatched")
            }.joinToString(" · ")
        } else {
            entries.firstOrNull()?.fileSize?.readableSize()?.let { "Movie · $it" } ?: "Movie"
        }
    }
    val nextBadge = remember(media.GUID, storage.revision) {
        storage.nextActionBadge(media, entries)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = media.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = metaLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
                if (genresLabel.isNotBlank()) {
                    Text(
                        text = genresLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!synopsis.isNullOrBlank()) {
                    Text(
                        text = synopsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = nextBadge,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = "OK Details  ·  Hold OK Play",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
