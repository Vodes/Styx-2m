package moe.styx.styx2m.views.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.russhwolf.settings.get
import kotlinx.coroutines.launch
import moe.styx.common.compose.components.misc.TvSelectableSurface
import moe.styx.common.compose.extensions.*
import moe.styx.common.compose.navigation.Screen
import moe.styx.common.compose.navigation.ScreenKey
import moe.styx.common.compose.navigation.rememberNavigatorScreenModel
import moe.styx.common.compose.navigation.screenModelScope
import moe.styx.common.compose.settings
import moe.styx.common.compose.threads.RequestQueue
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.viewmodels.ListPosViewModel
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.compose.viewmodels.MainDataViewModelStorage
import moe.styx.common.compose.viewmodels.MediaStorage
import moe.styx.common.data.Image
import moe.styx.common.data.Media
import moe.styx.common.data.MediaEntry
import moe.styx.common.data.MediaWatched
import moe.styx.common.extension.toBoolean
import moe.styx.common.extension.toDateString
import moe.styx.styx2m.misc.pushMediaView
import moe.styx.styx2m.player.PlayerView
import moe.styx.styx2m.views.tv.comp.*
import kotlin.math.roundToInt

private val EpisodeRowShape = RoundedCornerShape(14.dp)

class TvMediaDetailView(private val mediaID: String) : Screen {

    override val key: ScreenKey
        get() = mediaID

    @Composable
    override fun Content() {
        val nav = LocalGlobalNavigator.current
        val sm = nav.rememberNavigatorScreenModel("main-vm") { MainDataViewModel() }
        val episodeListPosModel = nav.rememberNavigatorScreenModel("tv-episode-pos-$mediaID") { ListPosViewModel() }
        val storage by sm.storageFlow.collectAsState()
        val mediaStorage = remember(storage.revision, mediaID) {
            storage.mediaById[mediaID.lowercase()]?.let { sm.getMediaStorageForID(mediaID, storage) }
        }

        if (mediaStorage == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            return
        }

        if (mediaStorage.media.isSeries.toBoolean()) {
            TvSeriesDetailContent(
                mediaStorage = mediaStorage,
                storage = storage,
                sm = sm,
                episodeListPosModel = episodeListPosModel
            )
        } else {
            TvMovieDetailContent(
                mediaStorage = mediaStorage,
                storage = storage,
                sm = sm
            )
        }
    }
}

@Composable
private fun TvSeriesDetailContent(
    mediaStorage: MediaStorage,
    storage: MainDataViewModelStorage,
    sm: MainDataViewModel,
    episodeListPosModel: ListPosViewModel
) {
    val nav = LocalGlobalNavigator.current
    val colors = MaterialTheme.colorScheme
    val media = mediaStorage.media

    val preferGerman = remember { settings["prefer-german-metadata", false] }
    val synopsis = remember(media, preferGerman) { media.localizedSynopsis(preferGerman) }
    val subtitle = remember(media) { media.secondaryTitle() }
    val genres = remember(media) { media.genreList(limit = 3) }
    val isFav = remember(storage.revision, media.GUID) {
        storage.favouriteByMediaId.containsKey(media.GUID.lowercase())
    }
    val unseenCount = remember(storage.revision, media.GUID) {
        storage.unseenCountByMediaId[media.GUID.lowercase()] ?: 0
    }
    val targetEntry = remember(mediaStorage, storage.revision) { storage.entryToPlay(mediaStorage) }
    val playLabel = remember(media, targetEntry, storage.revision) {
        playLabelFor(media, targetEntry, targetEntry?.let(storage::findWatchedEntry))
    }

    var sortAscending by remember(media.GUID) {
        mutableStateOf(mediaStorage.preferences?.sortEpisodesAscendingly ?: settings["episode-asc", false])
    }
    val sortedEntries = remember(mediaStorage.entries, sortAscending) {
        if (sortAscending) {
            mediaStorage.entries.sortedBy { it.entryNumber.toDoubleOrNull() ?: 0.0 }
        } else {
            mediaStorage.entries.sortedByDescending { it.entryNumber.toDoubleOrNull() ?: 0.0 }
        }
    }

    var showWatchedDialog by remember { mutableStateOf(false) }
    var showSynopsisDialog by remember { mutableStateOf(false) }

    val primaryPlayRequester = remember { FocusRequester() }
    val fullSynopsisRequester = remember { FocusRequester() }
    val restoreEpisodeRequester = remember { FocusRequester() }
    val firstEpisodeRequester = remember { FocusRequester() }
    val hasFullSynopsis = !synopsis.isNullOrBlank() && synopsis.length > 220

    // Held as a State object so stepping through episodes only recomposes TvFocusedEpisodeFooter.
    val focusedEntryIdState = remember(media.GUID) {
        mutableStateOf(
            episodeListPosModel.focusedKey.takeIf { it.isNotBlank() }
                ?: sortedEntries.firstOrNull()?.GUID
        )
    }

    val restoreEntryId = remember(episodeListPosModel.restoreFocus, episodeListPosModel.focusedKey) {
        episodeListPosModel.focusedKey.takeIf { episodeListPosModel.restoreFocus && it.isNotBlank() }
    }
    val initialRestoreIndex = remember(sortedEntries, restoreEntryId) {
        restoreEntryId?.let { id ->
            sortedEntries.indexOfFirst { it.GUID.equals(id, ignoreCase = true) }.takeIf { it >= 0 }
        }
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialRestoreIndex ?: episodeListPosModel.scrollIndex.coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = if (initialRestoreIndex != null) 0 else episodeListPosModel.scrollOffset.coerceAtLeast(0)
    )

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { inProgress ->
            if (!inProgress && !episodeListPosModel.restoreFocus) {
                episodeListPosModel.scrollIndex = listState.firstVisibleItemIndex
                episodeListPosModel.scrollOffset = listState.firstVisibleItemScrollOffset
            }
        }
    }

    var initialFocusDone by remember(media.GUID) { mutableStateOf(false) }
    LaunchedEffect(restoreEntryId, sortedEntries) {
        if (restoreEntryId != null) {
            val targetIdx = sortedEntries.indexOfFirst { it.GUID.equals(restoreEntryId, ignoreCase = true) }
            if (targetIdx >= 0) {
                listState.scrollToItem(targetIdx)
                restoreEpisodeRequester.requestFocusSafely()
            } else {
                episodeListPosModel.restoreFocus = false
                primaryPlayRequester.requestFocusSafely()
            }
            initialFocusDone = true
        } else if (!initialFocusDone) {
            primaryPlayRequester.requestFocusSafely()
            initialFocusDone = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surfaceContainerLowest)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Left sticky pane
            Column(
                modifier = Modifier
                    .weight(0.37f)
                    .fillMaxHeight()
                    .tvFocusGroup(
                        restoreFocus = true,
                        fallback = primaryPlayRequester,
                        trapUp = true,
                        trapDown = true,
                        trapLeft = true
                    )
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvBackHint()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    TvPosterArtwork(
                        title = media.name,
                        image = mediaStorage.image,
                        modifier = Modifier
                            .width(102.dp)
                            .aspectRatio(0.71f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = media.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        val metaText = buildString {
                            append("${mediaStorage.entries.size} episodes")
                            if (unseenCount > 0) {
                                append(" · $unseenCount unwatched")
                            }
                        }
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary
                        )
                    }
                }

                if (genres.isNotEmpty()) {
                    TvGenrePills(genres = genres, modifier = Modifier.fillMaxWidth())
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvM3ActionButton(
                        icon = Icons.Default.PlayArrow,
                        label = playLabel,
                        primary = true,
                        enabled = targetEntry != null,
                        focusRequester = primaryPlayRequester,
                        onClick = {
                            val entry = targetEntry ?: return@TvM3ActionButton
                            episodeListPosModel.focusedKey = entry.GUID
                            episodeListPosModel.restoreFocus = true
                            nav.push(PlayerView(entry.GUID, storage.progressFor(entry)))
                        }
                    )
                    TvM3ActionButton(
                        icon = if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = if (isFav) "Remove from favourites" else "Add to favourites",
                        secondaryTonal = isFav,
                        onClick = { sm.toggleFavourite(media, isFav) }
                    )
                    TvM3ActionButton(
                        icon = Icons.Default.DoneAll,
                        contentDescription = "Watched options",
                        onClick = { showWatchedDialog = true }
                    )
                }

                if (!synopsis.isNullOrBlank()) {
                    Text(
                        text = synopsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface.copy(alpha = 0.82f),
                        lineHeight = 17.sp,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (hasFullSynopsis) {
                        TvM3Chip(
                            text = "Full synopsis",
                            icon = Icons.Default.Description,
                            focusRequester = fullSynopsisRequester,
                            modifier = Modifier.focusProperties { up = primaryPlayRequester },
                            onClick = { showSynopsisDialog = true }
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                if (mediaStorage.prequel != null || mediaStorage.sequel != null) {
                    val aboveRelatedRequester = if (hasFullSynopsis) fullSynopsisRequester else primaryPlayRequester
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        mediaStorage.prequel?.let { prequel ->
                            TvRelatedMediaCard(
                                relationLabel = "PREQUEL",
                                media = prequel,
                                image = mediaStorage.prequelImage,
                                modifier = Modifier.focusProperties { up = aboveRelatedRequester },
                                onClick = { nav.pushMediaView(prequel) }
                            )
                        }
                        mediaStorage.sequel?.let { sequel ->
                            TvRelatedMediaCard(
                                relationLabel = "SEQUEL",
                                media = sequel,
                                image = mediaStorage.sequelImage,
                                modifier = if (mediaStorage.prequel == null) {
                                    Modifier.focusProperties { up = aboveRelatedRequester }
                                } else {
                                    Modifier
                                },
                                onClick = { nav.pushMediaView(sequel) }
                            )
                        }
                    }
                }
            }

            // Right pane: M3 tonal sheet with episodes
            Surface(
                modifier = Modifier
                    .weight(0.63f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(24.dp),
                color = colors.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Episodes",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface
                            )
                            Surface(
                                shape = CircleShape,
                                color = colors.surfaceContainerHigh
                            ) {
                                Text(
                                    text = sortedEntries.size.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }

                        TvM3Chip(
                            text = if (sortAscending) "Oldest ↑" else "Newest ↓",
                            icon = Icons.AutoMirrored.Filled.Sort,
                            modifier = Modifier.focusProperties {
                                left = primaryPlayRequester
                                up = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                            },
                            onClick = { sortAscending = !sortAscending }
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        TvSteadyBringIntoView {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .focusProperties {
                                        onExit = {
                                            when (requestedFocusDirection) {
                                                FocusDirection.Left -> primaryPlayRequester.requestFocusSafely()
                                                FocusDirection.Right, FocusDirection.Down -> cancelFocusChange()
                                                else -> Unit
                                            }
                                        }
                                    }
                                    .focusRestorer(fallback = firstEpisodeRequester),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                itemsIndexed(
                                    items = sortedEntries,
                                    key = { _, it -> it.GUID },
                                    contentType = { _, _ -> "tv-episode" }
                                ) { index, entry ->
                                    val watched = storage.findWatchedEntry(entry)
                                    val thumbImage = entry.thumbID
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { storage.imageById[it.lowercase()] }
                                    val isWatched = watched != null && watched.maxProgress >= 85F
                                    val isRestoreTarget = restoreEntryId != null &&
                                            entry.GUID.equals(restoreEntryId, ignoreCase = true)
                                    val rowRequester = when {
                                        isRestoreTarget -> restoreEpisodeRequester
                                        index == 0 -> firstEpisodeRequester
                                        else -> null
                                    }

                                    TvEpisodeRow(
                                        entry = entry,
                                        watched = watched,
                                        thumbImage = thumbImage,
                                        preferGerman = preferGerman,
                                        focusRequester = rowRequester,
                                        onFocused = {
                                            focusedEntryIdState.value = entry.GUID
                                            episodeListPosModel.focusedKey = entry.GUID
                                            if (isRestoreTarget) {
                                                episodeListPosModel.restoreFocus = false
                                            }
                                        },
                                        onPlay = {
                                            episodeListPosModel.focusedKey = entry.GUID
                                            episodeListPosModel.restoreFocus = true
                                            nav.push(PlayerView(entry.GUID, storage.progressFor(entry)))
                                        },
                                        onToggleWatched = { sm.toggleEntryWatched(entry, isWatched) }
                                    )
                                }
                            }
                        }
                    }

                    TvFocusedEpisodeFooter(
                        sortedEntries = sortedEntries,
                        focusedEntryIdState = focusedEntryIdState,
                        preferGerman = preferGerman
                    )
                }
            }
        }
    }

    if (showWatchedDialog) {
        TvSeriesWatchedDialog(
            mediaName = media.name,
            entries = mediaStorage.entries,
            sm = sm,
            onDismiss = { showWatchedDialog = false }
        )
    }

    if (showSynopsisDialog && !synopsis.isNullOrBlank()) {
        TvOverlayDialog(
            title = media.name,
            subtitle = "Synopsis",
            icon = Icons.Default.Description,
            widthFraction = 0.60f,
            onDismiss = { showSynopsisDialog = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = synopsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                    lineHeight = 21.sp
                )
            }
        }
    }
}

@Composable
private fun TvBackHint(large: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(if (large) 16.dp else 15.dp)
        )
        Text(
            text = "Back",
            style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun TvGenrePills(
    genres: List<String>,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
    ) {
        genres.forEach { genre ->
            Surface(
                shape = CircleShape,
                color = colors.tertiaryContainer.copy(alpha = 0.72f)
            ) {
                Text(
                    text = genre,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onTertiaryContainer,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun TvFocusedEpisodeFooter(
    sortedEntries: List<MediaEntry>,
    focusedEntryIdState: State<String?>,
    preferGerman: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val focusedEntryId = focusedEntryIdState.value
    val focusedEpisode = remember(sortedEntries, focusedEntryId) {
        sortedEntries.firstOrNull { it.GUID.equals(focusedEntryId, ignoreCase = true) }
            ?: sortedEntries.firstOrNull()
    }
    val focusedEpisodeSynopsis = remember(focusedEpisode, preferGerman) {
        focusedEpisode?.localizedSynopsis(preferGerman)
    }

    if (!focusedEpisodeSynopsis.isNullOrBlank() && focusedEpisode != null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceContainer
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Episode ${focusedEpisode.entryNumber} Synopsis",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary
                    )
                    Text(
                        text = "OK Play  ·  Hold OK Toggle watched",
                        fontSize = 10.sp,
                        color = colors.onSurfaceVariant
                    )
                }
                Text(
                    text = focusedEpisodeSynopsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    } else {
        Text(
            text = "OK Play  ·  Hold OK Toggle watched",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun TvSeriesWatchedDialog(
    mediaName: String,
    entries: List<MediaEntry>,
    sm: MainDataViewModel,
    onDismiss: () -> Unit
) {
    val markAllRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { markAllRequester.requestFocusSafely() }

    fun applyWatchedState(markWatched: Boolean) {
        val job = if (markWatched) {
            RequestQueue.addMultipleWatched(entries)
        } else {
            RequestQueue.removeMultipleWatched(entries)
        }
        sm.screenModelScope.launch {
            job.join()
            sm.updateData(true).join()
        }
        onDismiss()
    }

    TvOverlayDialog(
        title = "Watched Status",
        subtitle = mediaName,
        icon = Icons.Default.DoneAll,
        widthFraction = 0.46f,
        onDismiss = onDismiss
    ) {
        TvWatchedDialogOption(
            icon = Icons.Default.CheckCircle,
            label = "Mark all as watched",
            focusRequester = markAllRequester,
            onClick = { applyWatchedState(true) }
        )
        TvWatchedDialogOption(
            icon = Icons.Default.RadioButtonUnchecked,
            label = "Mark all as unwatched",
            onClick = { applyWatchedState(false) }
        )
    }
}

@Composable
private fun TvWatchedDialogOption(
    icon: ImageVector,
    label: String,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    TvSelectableSurface(
        onActivate = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        focusRequester = focusRequester
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun TvEpisodeRow(
    entry: MediaEntry,
    watched: MediaWatched?,
    thumbImage: Image?,
    preferGerman: Boolean,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit,
    onPlay: () -> Unit,
    onToggleWatched: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    val isWatched = watched != null && watched.maxProgress >= 85F
    val isInProgress = watched != null && watched.progressPercent > 0f && !isWatched
    val progressFraction = if (isInProgress) (watched.progressPercent / 100f).coerceIn(0f, 1f) else 0f
    val progressSummary = remember(watched) { watched?.progressSummaryLabel() }
    val epTitle = remember(entry, preferGerman) {
        entry.localizedName(preferGerman) ?: "Episode ${entry.entryNumber}"
    }
    val dateString = remember(entry.timestamp) { entry.timestamp.toDateString() }
    val sizeString = remember(entry.fileSize) { entry.fileSize.readableSize() }

    val bgState = animateColorAsState(
        targetValue = if (isFocused) colors.primaryContainer.copy(alpha = 0.24f) else colors.surfaceContainer,
        animationSpec = TvFocusColorTween,
        label = "tvEpisodeRowBg"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .tvClickable(
                focusRequester = focusRequester,
                onFocusedChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused()
                },
                onLongClick = onToggleWatched,
                onPlayPause = onPlay,
                onClick = onPlay
            )
            .clip(EpisodeRowShape)
            .drawBehind { drawRect(bgState.value) }
            .then(if (isFocused) Modifier.border(2.dp, colors.primary, EpisodeRowShape) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (thumbImage != null) {
                Box(
                    modifier = Modifier
                        .width(74.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                ) {
                    TvPosterArtwork(
                        title = entry.entryNumber,
                        image = thumbImage,
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(8.dp)
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(3.dp),
                        shape = RoundedCornerShape(5.dp),
                        color = Color.Black.copy(alpha = 0.75f)
                    ) {
                        Text(
                            text = entry.entryNumber,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isFocused) colors.primary else Color.White,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (isFocused) colors.primaryContainer else colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    if (isFocused) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Text(
                            text = entry.entryNumber,
                            style = TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isWatched) colors.onSurfaceVariant else colors.onSurface,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = if (thumbImage != null) "${entry.entryNumber} · $epTitle" else epTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                    color = when {
                        isFocused -> Color.White
                        isWatched -> colors.onSurface.copy(alpha = 0.72f)
                        else -> colors.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (isFocused) Modifier.basicMarquee(repeatDelayMillis = 350) else Modifier
                )

                Text(
                    text = buildString {
                        append(dateString)
                        append("  ·  ")
                        append(sizeString)
                        if (!progressSummary.isNullOrBlank()) {
                            append("  ·  ")
                            append(progressSummary)
                        }
                    },
                    style = TextStyle(
                        fontSize = 11.sp,
                        color = if (isFocused) colors.primary else colors.onSurfaceVariant,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isInProgress) {
                    TvM3ProgressBar(
                        progress = progressFraction,
                        height = 3.5.dp,
                        modifier = Modifier.fillMaxWidth(0.56f)
                    )
                }
            }

            when {
                isWatched -> {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Watched",
                        tint = colors.primary.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }

                isInProgress -> {
                    val pct = watched.progressPercent.roundToInt().coerceIn(1, 99)
                    Surface(
                        shape = CircleShape,
                        color = colors.tertiaryContainer
                    ) {
                        Text(
                            text = "$pct%",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvMovieDetailContent(
    mediaStorage: MediaStorage,
    storage: MainDataViewModelStorage,
    sm: MainDataViewModel
) {
    val nav = LocalGlobalNavigator.current
    val colors = MaterialTheme.colorScheme
    val media = mediaStorage.media
    val movieEntry = mediaStorage.entries.firstOrNull()
    val watched = movieEntry?.let { storage.findWatchedEntry(it) }
    val isWatched = watched != null && watched.maxProgress >= 85F
    val isInProgress = watched != null && watched.progressPercent > 0f && !isWatched
    val isFav = remember(storage.revision, media.GUID) {
        storage.favouriteByMediaId.containsKey(media.GUID.lowercase())
    }
    val preferGerman = remember { settings["prefer-german-metadata", false] }
    val synopsis = remember(media, preferGerman) { media.localizedSynopsis(preferGerman) }
    val subtitle = remember(media) { media.secondaryTitle() }
    val genres = remember(media) { media.genreList(limit = 4) }
    val playLabel = remember(media, movieEntry, watched) {
        playLabelFor(media, movieEntry, watched)
    }

    val primaryPlayRequester = remember { FocusRequester() }
    LaunchedEffect(media.GUID) {
        primaryPlayRequester.requestFocusSafely()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surfaceContainerLowest)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TvBackHint(large = true)

                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvPosterArtwork(
                        title = media.name,
                        image = mediaStorage.image,
                        modifier = Modifier
                            .width(220.dp)
                            .aspectRatio(0.71f),
                        shape = RoundedCornerShape(18.dp)
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = media.name,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val meta = buildString {
                                append("Movie")
                                if (movieEntry != null) {
                                    append("  ·  ")
                                    append(movieEntry.fileSize.readableSize())
                                }
                            }
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary
                            )
                            if (genres.isNotEmpty()) {
                                TvGenrePills(genres = genres)
                            }
                        }

                        if (isInProgress) {
                            val pct = watched.progressPercent.roundToInt().coerceIn(1, 99)
                            val summary = watched.progressSummaryLabel()
                            val progressText = when {
                                summary == null -> "$pct%"
                                summary.endsWith("%") -> summary
                                else -> "$summary  ·  $pct%"
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    TvM3ProgressBar(
                                        progress = (watched.progressPercent / 100f).coerceIn(0f, 1f),
                                        height = 4.dp,
                                        modifier = Modifier.width(190.dp)
                                    )
                                    Text(
                                        text = progressText,
                                        style = TextStyle(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.primary,
                                            fontFeatureSettings = "tnum"
                                        )
                                    )
                                }
                            }
                        }

                        if (!synopsis.isNullOrBlank()) {
                            Text(
                                text = synopsis,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface.copy(alpha = 0.85f),
                                lineHeight = 20.sp,
                                maxLines = if (mediaStorage.prequel != null || mediaStorage.sequel != null) 4 else 6,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(Modifier.height(2.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TvM3ActionButton(
                                icon = Icons.Default.PlayArrow,
                                label = playLabel,
                                primary = true,
                                enabled = movieEntry != null,
                                focusRequester = primaryPlayRequester,
                                onClick = {
                                    val entry = movieEntry ?: return@TvM3ActionButton
                                    nav.push(PlayerView(entry.GUID, storage.progressFor(entry)))
                                }
                            )
                            if (isInProgress) {
                                TvM3ActionButton(
                                    icon = Icons.Default.Replay,
                                    label = "Start Over",
                                    onClick = { nav.push(PlayerView(movieEntry.GUID, 0L)) }
                                )
                            }
                            TvM3ActionButton(
                                icon = if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = if (isFav) "Remove from favourites" else "Add to favourites",
                                secondaryTonal = isFav,
                                onClick = { sm.toggleFavourite(media, isFav) }
                            )
                            if (movieEntry != null) {
                                TvM3ActionButton(
                                    icon = Icons.Default.Check,
                                    contentDescription = if (isWatched) "Mark as unwatched" else "Mark as watched",
                                    secondaryTonal = isWatched,
                                    onClick = { sm.toggleEntryWatched(movieEntry, isWatched) }
                                )
                            }
                        }

                        if (mediaStorage.prequel != null || mediaStorage.sequel != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                mediaStorage.prequel?.let { prequel ->
                                    TvRelatedMediaCard(
                                        relationLabel = "PREQUEL",
                                        media = prequel,
                                        image = mediaStorage.prequelImage,
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusProperties { up = primaryPlayRequester },
                                        onClick = { nav.pushMediaView(prequel) }
                                    )
                                }
                                mediaStorage.sequel?.let { sequel ->
                                    TvRelatedMediaCard(
                                        relationLabel = "SEQUEL",
                                        media = sequel,
                                        image = mediaStorage.sequelImage,
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusProperties { up = primaryPlayRequester },
                                        onClick = { nav.pushMediaView(sequel) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvRelatedMediaCard(
    relationLabel: String,
    media: Media,
    image: Image?,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var isFocused by remember { mutableStateOf(false) }

    TvSelectableSurface(
        onActivate = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        focusRequester = focusRequester,
        onFocusedChanged = { isFocused = it }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TvPosterArtwork(
                title = media.name,
                image = image,
                modifier = Modifier
                    .width(28.dp)
                    .height(38.dp),
                shape = RoundedCornerShape(6.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = relationLabel,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isFocused) colors.onPrimaryContainer.copy(alpha = 0.80f) else colors.secondary,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = media.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isFocused) colors.onPrimaryContainer else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (isFocused) colors.onPrimaryContainer else colors.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun playLabelFor(media: Media, entry: MediaEntry?, watched: MediaWatched?): String {
    if (entry == null) return "Open"
    val inProgress = watched != null && watched.progress > 0L && watched.maxProgress < 85F
    return if (!media.isSeries.toBoolean()) {
        if (inProgress) "Resume Movie" else "Play Movie"
    } else {
        if (inProgress) "Resume Ep ${entry.entryNumber}" else "Play Ep ${entry.entryNumber}"
    }
}
