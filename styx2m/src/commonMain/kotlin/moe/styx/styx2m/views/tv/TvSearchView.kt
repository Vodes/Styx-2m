package moe.styx.styx2m.views.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import moe.styx.common.compose.extensions.TvLazyGrid
import moe.styx.common.compose.extensions.requestFocusSafely
import moe.styx.common.compose.extensions.tvClickable
import moe.styx.common.compose.extensions.tvFocusGroup
import moe.styx.common.compose.extensions.tvTrapFocusEdges
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.utils.SearchState
import moe.styx.common.compose.utils.SortType
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.compose.viewmodels.MainDataViewModelStorage
import moe.styx.common.data.Media
import moe.styx.common.data.MediaEntry
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.misc.pushMediaView
import moe.styx.styx2m.player.PlayerView
import moe.styx.styx2m.views.tv.comp.TvFocusColorTween
import moe.styx.styx2m.views.tv.comp.TvFocusScaleTween
import moe.styx.styx2m.views.tv.comp.TvM3Chip
import moe.styx.styx2m.views.tv.comp.TvPosterCard
import moe.styx.styx2m.views.tv.comp.entryToPlay
import moe.styx.styx2m.views.tv.comp.mediaProgressFraction
import moe.styx.styx2m.views.tv.comp.progressFor

internal enum class TvSearchScope(val label: String) {
    All("All"),
    Shows("Shows"),
    Movies("Movies")
}

private val SearchKeyRows = listOf(
    listOf("A", "B", "C", "D", "E", "F"),
    listOf("G", "H", "I", "J", "K", "L"),
    listOf("M", "N", "O", "P", "Q", "R"),
    listOf("S", "T", "U", "V", "W", "X"),
    listOf("Y", "Z", "0", "1", "2", "3"),
    listOf("4", "5", "6", "7", "8", "9")
)

private val KeyCapShape = RoundedCornerShape(10.dp)

private fun hardwareKeyToChar(key: Key): Char? = when (key) {
    Key.A -> 'a'
    Key.B -> 'b'
    Key.C -> 'c'
    Key.D -> 'd'
    Key.E -> 'e'
    Key.F -> 'f'
    Key.G -> 'g'
    Key.H -> 'h'
    Key.I -> 'i'
    Key.J -> 'j'
    Key.K -> 'k'
    Key.L -> 'l'
    Key.M -> 'm'
    Key.N -> 'n'
    Key.O -> 'o'
    Key.P -> 'p'
    Key.Q -> 'q'
    Key.R -> 'r'
    Key.S -> 's'
    Key.T -> 't'
    Key.U -> 'u'
    Key.V -> 'v'
    Key.W -> 'w'
    Key.X -> 'x'
    Key.Y -> 'y'
    Key.Z -> 'z'
    Key.Zero, Key.NumPad0 -> '0'
    Key.One, Key.NumPad1 -> '1'
    Key.Two, Key.NumPad2 -> '2'
    Key.Three, Key.NumPad3 -> '3'
    Key.Four, Key.NumPad4 -> '4'
    Key.Five, Key.NumPad5 -> '5'
    Key.Six, Key.NumPad6 -> '6'
    Key.Seven, Key.NumPad7 -> '7'
    Key.Eight, Key.NumPad8 -> '8'
    Key.Nine, Key.NumPad9 -> '9'
    Key.Spacebar -> ' '
    else -> null
}

@Composable
internal fun TvSearchView(
    sm: MainDataViewModel,
    shellState: TvShellStateViewModel
) {
    val nav = LocalGlobalNavigator.current
    val storage by sm.storageFlow.collectAsState()

    val query = shellState.searchQuery
    val selectedScope = shellState.searchScope

    fun setQuery(next: String) {
        shellState.searchQuery = next
    }

    fun setScope(next: TvSearchScope) {
        shellState.searchScope = next
    }

    val scopedMedia = remember(storage.revision, selectedScope) {
        when (selectedScope) {
            TvSearchScope.All -> storage.mediaList
            TvSearchScope.Shows -> storage.mediaList.filter { it.isSeries.toBoolean() }
            TvSearchScope.Movies -> storage.mediaList.filter { !it.isSeries.toBoolean() }
        }
    }

    val defaultResults = remember(scopedMedia) {
        SearchState(
            search = "",
            sortType = SortType.ADDED,
            sortDescending = true
        ).filterMedia(scopedMedia, minSearchLength = 1)
    }

    var lastQuery by remember { mutableStateOf(query) }
    val results by produceState(
        initialValue = if (query.isBlank()) defaultResults else emptyList(),
        scopedMedia,
        query
    ) {
        if (query.isBlank()) {
            lastQuery = query
            value = defaultResults
            return@produceState
        }
        val shouldDebounce = query != lastQuery
        lastQuery = query
        if (shouldDebounce) {
            delay(120L)
        }
        value = withContext(Dispatchers.Default) {
            SearchState(
                search = query,
                sortType = SortType.ADDED,
                sortDescending = true
            ).filterMedia(scopedMedia, minSearchLength = 1)
        }
    }

    val gridState = rememberLazyListState()
    val keyARequester = remember { FocusRequester() }
    val restoreRequester = remember { FocusRequester() }
    var pendingRestoreIndex by remember {
        mutableStateOf(if (shellState.searchFocusInResults) shellState.searchFocusedResultIndex else null)
    }

    LaunchedEffect(Unit) {
        if (!shellState.searchFocusInResults) {
            keyARequester.requestFocusSafely()
        }
    }

    LaunchedEffect(pendingRestoreIndex, results.isNotEmpty()) {
        val target = pendingRestoreIndex ?: return@LaunchedEffect
        if (results.isEmpty()) return@LaunchedEffect
        val clamped = target.coerceIn(0, results.lastIndex)
        if (clamped != target) {
            pendingRestoreIndex = clamped
            return@LaunchedEffect
        }
        val targetRow = clamped / 4
        if (gridState.layoutInfo.visibleItemsInfo.none { it.index == targetRow }) {
            gridState.scrollToItem(targetRow)
            delay(16L)
        }
        restoreRequester.requestFocusSafely()
        pendingRestoreIndex = null
    }

    var lastScrollResetKey by remember { mutableStateOf(query to selectedScope) }
    LaunchedEffect(query, selectedScope) {
        val key = query to selectedScope
        if (key != lastScrollResetKey) {
            lastScrollResetKey = key
            if (results.isNotEmpty()) {
                gridState.scrollToItem(0)
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown ||
                    event.isCtrlPressed ||
                    event.isAltPressed ||
                    event.isMetaPressed
                ) {
                    return@onPreviewKeyEvent false
                }
                when (event.key) {
                    Key.Backspace, Key.Delete -> {
                        if (query.isNotEmpty()) {
                            setQuery(query.dropLast(1))
                        }
                        true
                    }

                    else -> {
                        val ch = hardwareKeyToChar(event.key) ?: return@onPreviewKeyEvent false
                        setQuery(query + ch)
                        true
                    }
                }
            }
            .padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        TvSearchKeyboardPane(
            query = query,
            selectedScope = selectedScope,
            resultCount = results.size,
            keyARequester = keyARequester,
            onSetQuery = ::setQuery,
            onSetScope = ::setScope,
            onKeyboardFocused = { shellState.searchFocusInResults = false }
        )

        TvSearchResultsPane(
            query = query,
            results = results,
            storage = storage,
            gridState = gridState,
            pendingRestoreIndex = pendingRestoreIndex,
            restoreRequester = restoreRequester,
            onResultFocused = { index ->
                shellState.searchFocusInResults = true
                shellState.searchFocusedResultIndex = index
            },
            onOpenMedia = { media -> nav.pushMediaView(media) },
            onQuickPlay = { media, entries ->
                if (nav.current is PlayerView) return@TvSearchResultsPane
                val entry = storage.entryToPlay(media, entries)
                if (entry != null) {
                    nav.push(PlayerView(entry.GUID, storage.progressFor(entry)))
                } else {
                    nav.pushMediaView(media)
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun TvSearchKeyboardPane(
    query: String,
    selectedScope: TvSearchScope,
    resultCount: Int,
    keyARequester: FocusRequester,
    onSetQuery: (String) -> Unit,
    onSetScope: (TvSearchScope) -> Unit,
    onKeyboardFocused: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = modifier
            .width(292.dp)
            .fillMaxHeight()
            .tvFocusGroup(
                restoreFocus = true,
                fallback = keyARequester,
                trapUp = true,
                trapDown = true
            ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Search",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            color = colors.surfaceContainerHigh
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (query.isNotEmpty()) "$query|" else "Type to search...",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (query.isNotEmpty()) FontWeight.Medium else FontWeight.Normal,
                    color = if (query.isNotEmpty()) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$resultCount hits",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TvSearchScope.entries.forEach { searchScope ->
                TvM3Chip(
                    text = searchScope.label,
                    selected = selectedScope == searchScope,
                    onFocused = onKeyboardFocused,
                    onClick = { onSetScope(searchScope) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TvSearchKeyCap(
                label = "Space",
                onFocused = onKeyboardFocused,
                onClick = { onSetQuery("$query ") },
                modifier = Modifier.weight(1.4f)
            )
            TvSearchKeyCap(
                icon = Icons.AutoMirrored.Filled.Backspace,
                contentDescription = "Backspace",
                onFocused = onKeyboardFocused,
                onClick = { if (query.isNotEmpty()) onSetQuery(query.dropLast(1)) },
                modifier = Modifier.weight(1f)
            )
            TvSearchKeyCap(
                label = "Clear",
                onFocused = onKeyboardFocused,
                onClick = { onSetQuery("") },
                modifier = Modifier.weight(1f)
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            SearchKeyRows.forEachIndexed { rowIdx, row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    row.forEachIndexed { colIdx, ch ->
                        TvSearchKeyCap(
                            label = ch,
                            focusRequester = if (rowIdx == 0 && colIdx == 0) keyARequester else null,
                            onFocused = onKeyboardFocused,
                            onClick = { onSetQuery(query + ch.lowercase()) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Text(
            text = "Hardware keyboard input also works directly.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun TvSearchResultsPane(
    query: String,
    results: List<Media>,
    storage: MainDataViewModelStorage,
    gridState: LazyListState,
    pendingRestoreIndex: Int?,
    restoreRequester: FocusRequester,
    onResultFocused: (Int) -> Unit,
    onOpenMedia: (Media) -> Unit,
    onQuickPlay: (Media, List<MediaEntry>) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val lastResultRequester = remember { FocusRequester() }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (query.isNotBlank()) "Matches for \"${query.trim()}\"" else "Recently Added",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Press Right for results",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }

        if (results.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "No matching titles",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        } else {
            val lastRow = results.lastIndex / 4
            TvLazyGrid(
                items = results,
                columns = 4,
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .focusRestorer(),
                contentPadding = PaddingValues(4.dp),
                horizontalSpacing = 12.dp,
                verticalSpacing = 14.dp,
                rowKey = { _, rowItems -> rowItems.first().GUID },
                contentType = "search-poster-row"
            ) { index, media ->
                val mediaId = media.GUID.lowercase()
                val image = media.thumbID?.let { storage.imageById[it.lowercase()] }
                val entries = storage.entriesByMediaId[mediaId].orEmpty()
                val unseenCount = storage.unseenCountByMediaId[mediaId] ?: 0
                val progress = remember(mediaId, storage.revision) {
                    storage.mediaProgressFraction(media, entries)
                }

                val row = index / 4
                val isRightEdge = index % 4 == 3 || index == results.lastIndex
                val isTopRow = row == 0
                val isBottomRow = row == lastRow
                val isOrphanAboveLastRow = row == lastRow - 1 && index + 4 > results.lastIndex

                TvPosterCard(
                    title = media.name,
                    image = image,
                    unseenCount = unseenCount,
                    progress = progress,
                    focusRequester = if (index == pendingRestoreIndex) restoreRequester else null,
                    onFocused = { onResultFocused(index) },
                    onOpen = { onOpenMedia(media) },
                    onQuickPlay = { onQuickPlay(media, entries) },
                    modifier = Modifier
                        .then(if (index == results.lastIndex) Modifier.focusRequester(lastResultRequester) else Modifier)
                        .focusProperties {
                            if (isRightEdge) right = FocusRequester.Cancel
                            if (isTopRow) up = FocusRequester.Cancel
                            when {
                                isBottomRow -> down = FocusRequester.Cancel
                                isOrphanAboveLastRow -> down = lastResultRequester
                            }
                        }
                )
            }
        }
    }
}

@Composable
private fun TvSearchKeyCap(
    label: String? = null,
    icon: ImageVector? = null,
    contentDescription: String? = label,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    val bgState = animateColorAsState(
        targetValue = if (isFocused) colors.primaryContainer else colors.surfaceContainerHigh,
        animationSpec = TvFocusColorTween,
        label = "tvKeyCapBg"
    )
    val fg = if (isFocused) colors.onPrimaryContainer else colors.onSurface
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1f,
        animationSpec = TvFocusScaleTween,
        label = "tvKeyCapScale"
    )

    Box(
        modifier = modifier
            .height(35.dp)
            .tvClickable(
                focusRequester = focusRequester,
                onFocusedChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused()
                },
                onClick = onClick
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(KeyCapShape)
            .drawBehind { drawRect(bgState.value) }
            .then(if (isFocused) Modifier.border(1.5.dp, colors.primary, KeyCapShape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(16.dp)
            )
        } else if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
}
