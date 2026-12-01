package moe.styx.styx2m.views.tv.comp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import moe.styx.common.compose.components.misc.TvSelectableSurface
import moe.styx.common.compose.extensions.TvSteadyBringIntoView
import moe.styx.common.compose.extensions.requestFocusSafely
import moe.styx.common.compose.extensions.tvFocusGroup
import moe.styx.common.compose.utils.SearchState
import moe.styx.common.compose.utils.SortType
import moe.styx.common.data.Category

@Composable
internal fun TvSortSelectionDialog(
    state: SearchState,
    onDismiss: () -> Unit,
    onSelectSort: (SortType) -> Unit,
    onToggleDirection: () -> Unit
) {
    val initialRequester = remember { FocusRequester() }
    val initialIndex = remember(state.sortType) {
        SortType.entries.indexOf(state.sortType).coerceAtLeast(0)
    }

    LaunchedEffect(initialIndex) {
        delay(48)
        initialRequester.requestFocusSafely()
    }

    TvOverlayDialog(
        title = "Sort By",
        subtitle = "Order titles or flip ascending / descending.",
        icon = Icons.AutoMirrored.Filled.Sort,
        widthFraction = 0.44f,
        onDismiss = onDismiss
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(SortType.entries, key = { _, t -> t.name }, contentType = { _, _ -> "sort-row" }) { index, sortType ->
                TvSelectionRow(
                    text = sortType.displayName,
                    selected = state.sortType == sortType,
                    focusRequester = if (index == initialIndex) initialRequester else null,
                    onClick = { onSelectSort(sortType) }
                )
            }
            item(key = "sort-divider", contentType = "divider") {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
            item(key = "sort-order", contentType = "sort-row") {
                TvSelectionRow(
                    text = "Order",
                    selected = false,
                    trailingLabel = if (state.sortDescending) "Descending ↓" else "Ascending ↑",
                    focusRequester = null,
                    onClick = onToggleDirection
                )
            }
        }
    }
}

private data class TvFilterOption(
    val key: String,
    val label: String,
    val selected: Boolean
)

@Composable
internal fun TvFilterSelectionDialog(
    state: SearchState,
    availableCategories: List<Category>,
    availableGenres: List<String>,
    onDismiss: () -> Unit,
    onToggleCategory: (Category) -> Unit,
    onToggleGenre: (String) -> Unit,
    onClearAll: (() -> Unit)? = null
) {
    val sortedCategories = remember(availableCategories) {
        availableCategories.sortedByDescending { it.sort }
    }
    val sortedGenres = remember(availableGenres) {
        availableGenres.sortedBy { it.lowercase() }
    }
    val selectedCategoryIds = remember(state.selectedCategories) {
        state.selectedCategories.map { it.GUID.lowercase() }.toSet()
    }
    val selectedGenres = remember(state.selectedGenres) {
        state.selectedGenres.map { it.lowercase() }.toSet()
    }
    val categoryOptions = remember(sortedCategories, selectedCategoryIds) {
        sortedCategories.map { category ->
            TvFilterOption(
                key = "cat-${category.GUID}",
                label = category.name,
                selected = category.GUID.lowercase() in selectedCategoryIds
            )
        }
    }
    val genreOptions = remember(sortedGenres, selectedGenres) {
        sortedGenres.map { genre ->
            TvFilterOption(
                key = "genre-$genre",
                label = genre,
                selected = genre.lowercase() in selectedGenres
            )
        }
    }

    val hasCategories = categoryOptions.isNotEmpty()
    val hasGenres = genreOptions.isNotEmpty()
    val hasBothColumns = hasCategories && hasGenres
    val activeCategoryCount = remember(categoryOptions) { categoryOptions.count { it.selected } }
    val activeGenreCount = remember(genreOptions) { genreOptions.count { it.selected } }
    val totalActiveCount = activeCategoryCount + activeGenreCount

    val categoriesGroupRequester = remember { FocusRequester() }
    val genresGroupRequester = remember { FocusRequester() }
    val firstCategoryRequester = remember { FocusRequester() }
    val firstGenreRequester = remember { FocusRequester() }

    LaunchedEffect(hasCategories, hasGenres) {
        delay(48)
        when {
            hasCategories -> firstCategoryRequester.requestFocusSafely()
            hasGenres -> firstGenreRequester.requestFocusSafely()
        }
    }

    TvOverlayDialog(
        title = "Filters",
        subtitle = "Toggle categories and genres. Press Back when done.",
        icon = Icons.Default.FilterList,
        widthFraction = if (hasBothColumns) 0.68f else 0.50f,
        onDismiss = onDismiss,
        headerActions = if (totalActiveCount > 0 && onClearAll != null) {
            {
                TvM3Chip(
                    text = "Clear ($totalActiveCount)",
                    icon = Icons.Default.ClearAll,
                    selected = true,
                    useSecondary = true,
                    onClick = {
                        onClearAll()
                        when {
                            hasCategories -> categoriesGroupRequester.requestFocusSafely()
                            hasGenres -> genresGroupRequester.requestFocusSafely()
                        }
                    }
                )
            }
        } else {
            null
        }
    ) {
        if (!hasCategories && !hasGenres) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No categories or genres available.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            TvSteadyBringIntoView {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(324.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (hasCategories) {
                        TvFilterColumn(
                            title = "Categories",
                            selectedCount = activeCategoryCount,
                            options = categoryOptions,
                            groupRequester = categoriesGroupRequester,
                            firstItemRequester = firstCategoryRequester,
                            trapLeft = true,
                            trapRight = !hasGenres,
                            onToggle = { index ->
                                sortedCategories.getOrNull(index)?.let(onToggleCategory)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }

                    if (hasBothColumns) {
                        VerticalDivider(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(vertical = 4.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                    }

                    if (hasGenres) {
                        TvFilterColumn(
                            title = "Genres",
                            selectedCount = activeGenreCount,
                            options = genreOptions,
                            groupRequester = genresGroupRequester,
                            firstItemRequester = firstGenreRequester,
                            trapLeft = !hasCategories,
                            trapRight = true,
                            onToggle = { index ->
                                sortedGenres.getOrNull(index)?.let(onToggleGenre)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvFilterColumn(
    title: String,
    selectedCount: Int,
    options: List<TvFilterOption>,
    groupRequester: FocusRequester,
    firstItemRequester: FocusRequester,
    trapLeft: Boolean,
    trapRight: Boolean,
    onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary
            )
            if (selectedCount > 0) {
                Surface(
                    shape = CircleShape,
                    color = colors.secondaryContainer
                ) {
                    Text(
                        text = selectedCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .tvFocusGroup(
                    focusRequester = groupRequester,
                    restoreFocus = false,
                    trapLeft = trapLeft,
                    trapRight = trapRight,
                    trapDown = true
                ),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(
                items = options,
                key = { _, option -> option.key },
                contentType = { _, _ -> "filter-row" }
            ) { index, option ->
                TvSelectionRow(
                    text = option.label,
                    selected = option.selected,
                    focusRequester = if (index == 0) firstItemRequester else null,
                    onClick = { onToggle(index) }
                )
            }
        }
    }
}

@Composable
internal fun TvSelectionRow(
    text: String,
    selected: Boolean,
    trailingLabel: String? = null,
    focusRequester: FocusRequester?,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    TvSelectableSurface(
        onActivate = onClick,
        shape = RoundedCornerShape(14.dp),
        focusRequester = focusRequester,
        onFocusedChanged = { isFocused = it },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected || isFocused) FontWeight.SemiBold else FontWeight.Medium
            )
            when {
                trailingLabel != null -> {
                    Text(
                        text = trailingLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isFocused) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary
                    )
                }

                selected -> {
                    Surface(
                        shape = CircleShape,
                        color = if (isFocused) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            modifier = Modifier.padding(4.dp).size(14.dp),
                            tint = if (isFocused) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }
    }
}
