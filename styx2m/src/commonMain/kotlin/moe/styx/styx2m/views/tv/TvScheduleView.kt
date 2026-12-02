package moe.styx.styx2m.views.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.islandtime.DateTime
import io.islandtime.DayOfWeek
import io.islandtime.clock.now
import moe.styx.common.compose.components.schedule.ScheduleDisplayItem
import moe.styx.common.compose.components.schedule.groupedSchedule
import moe.styx.common.compose.extensions.TvLazyGrid
import moe.styx.common.compose.extensions.requestFocusSafely
import moe.styx.common.compose.extensions.secondaryTitle
import moe.styx.common.compose.extensions.tvClickable
import moe.styx.common.compose.navigation.rememberNavigatorScreenModel
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.data.ScheduleWeekday
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.misc.pushMediaView
import moe.styx.styx2m.views.tv.comp.*

private data class TvScheduleCardItem(
    val day: ScheduleWeekday,
    val display: ScheduleDisplayItem
)

private val ScheduleCardShape = RoundedCornerShape(18.dp)

private fun DayOfWeek.toScheduleWeekday(): ScheduleWeekday = when (this) {
    DayOfWeek.MONDAY -> ScheduleWeekday.MONDAY
    DayOfWeek.TUESDAY -> ScheduleWeekday.TUESDAY
    DayOfWeek.WEDNESDAY -> ScheduleWeekday.WEDNESDAY
    DayOfWeek.THURSDAY -> ScheduleWeekday.THURSDAY
    DayOfWeek.FRIDAY -> ScheduleWeekday.FRIDAY
    DayOfWeek.SATURDAY -> ScheduleWeekday.SATURDAY
    DayOfWeek.SUNDAY -> ScheduleWeekday.SUNDAY
}

private fun ScheduleWeekday.shortLabel(): String = when (this) {
    ScheduleWeekday.MONDAY -> "Mon"
    ScheduleWeekday.TUESDAY -> "Tue"
    ScheduleWeekday.WEDNESDAY -> "Wed"
    ScheduleWeekday.THURSDAY -> "Thu"
    ScheduleWeekday.FRIDAY -> "Fri"
    ScheduleWeekday.SATURDAY -> "Sat"
    ScheduleWeekday.SUNDAY -> "Sun"
}

@Composable
internal fun TvScheduleView() {
    val nav = LocalGlobalNavigator.current
    val sm = nav.rememberNavigatorScreenModel("main-vm") { MainDataViewModel() }
    val storage by sm.storageFlow.collectAsState()
    val colors = MaterialTheme.colorScheme

    val grouped = remember(storage.revision) {
        storage.groupedSchedule()
    }
    val itemsByDay = remember(grouped) { grouped.toMap() }
    val totalCount = remember(grouped) { grouped.sumOf { it.second.size } }
    val today = remember { DateTime.now().dayOfWeek.toScheduleWeekday() }

    var userSelectedDay by remember { mutableStateOf(false) }
    var selectedDay by remember {
        mutableStateOf(if (!itemsByDay[today].isNullOrEmpty()) today else null)
    }

    LaunchedEffect(grouped) {
        if (!userSelectedDay) {
            selectedDay = if (!itemsByDay[today].isNullOrEmpty()) today else null
        }
    }

    val filterDays = remember { listOf<ScheduleWeekday?>(null) + ScheduleWeekday.entries }
    val visibleItems = remember(grouped, selectedDay) {
        if (selectedDay == null) {
            grouped.flatMap { (day, items) -> items.map { TvScheduleCardItem(day, it) } }
        } else {
            itemsByDay[selectedDay].orEmpty().map { TvScheduleCardItem(selectedDay!!, it) }
        }
    }

    val chipRowState = rememberLazyListState()
    val activeChipRequester = remember { FocusRequester() }
    val firstCardRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        if (visibleItems.isNotEmpty()) {
            firstCardRequester.requestFocusSafely()
        } else {
            activeChipRequester.requestFocusSafely()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Schedule",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.secondary)
                    )
                    Text(
                        text = "~ Estimated time",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
                Text(
                    text = "·",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                TvClockText()
            }
        }

        LazyRow(
            state = chipRowState,
            modifier = Modifier
                .focusProperties {
                    onEnter = { activeChipRequester.requestFocusSafely() }
                }
                .focusRestorer(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            items(filterDays, key = { day -> day?.name ?: "ALL" }) { day ->
                val count = if (day == null) totalCount else (itemsByDay[day]?.size ?: 0)
                val label = when {
                    day == null && count > 0 -> "All · $count"

                    day == null -> "All"

                    else -> {
                        val base = if (day == today) "${day.shortLabel()} (Today)" else day.shortLabel()
                        if (count > 0) "$base · $count" else base
                    }
                }

                TvM3Chip(
                    text = label,
                    selected = selectedDay == day,
                    focusRequester = if (selectedDay == day) activeChipRequester else null,
                    onClick = {
                        userSelectedDay = true
                        selectedDay = day
                    }
                )
            }
        }

        if (visibleItems.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = if (selectedDay == null) {
                            "No scheduled shows available"
                        } else {
                            "No shows scheduled for ${selectedDay!!.shortLabel()}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        } else {
            key(selectedDay) {
                val listState = rememberLazyListState()
                val lastRowStart = visibleItems.size - if (visibleItems.size % 2 == 0) 2 else 1

                TvLazyGrid(
                    items = visibleItems,
                    columns = 2,
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRestorer(),
                    contentPadding = PaddingValues(2.dp),
                    horizontalSpacing = 12.dp,
                    verticalSpacing = 12.dp,
                    rowKey = { _, rowItems ->
                        val first = rowItems.first()
                        "${first.day.name}-${first.display.media.GUID}"
                    },
                    contentType = "schedule-card-row"
                ) { index, cardItem ->
                    val item = cardItem.display
                    val mediaId = item.media.GUID.lowercase()
                    val currentCount = storage.entriesByMediaId[mediaId]?.size ?: 0
                    val isFavourite = mediaId in storage.favouriteByMediaId
                    val isRightEdge = index % 2 == 1 || index == visibleItems.lastIndex
                    val isLastRow = index >= lastRowStart

                    TvScheduleCard(
                        day = cardItem.day,
                        item = item,
                        showDayPrefix = selectedDay == null,
                        currentEpisodeCount = currentCount,
                        isFavourite = isFavourite,
                        focusRequester = if (index == 0) firstCardRequester else null,
                        modifier = Modifier.focusProperties {
                            if (isRightEdge) right = FocusRequester.Cancel
                            if (isLastRow) down = FocusRequester.Cancel
                        },
                        onOpen = { nav.pushMediaView(item.media, false) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TvScheduleCard(
    day: ScheduleWeekday,
    item: ScheduleDisplayItem,
    showDayPrefix: Boolean,
    currentEpisodeCount: Int,
    isFavourite: Boolean,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    val isEstimated = item.schedule.isEstimated.toBoolean()
    val finalCount = item.schedule.finalEpisodeCount
    val epBadgeText = when {
        finalCount > 0 && currentEpisodeCount > 0 -> "$currentEpisodeCount / $finalCount eps"
        finalCount > 0 -> "$finalCount eps planned"
        else -> "$currentEpisodeCount eps"
    }
    val timeText = buildString {
        if (showDayPrefix) {
            append(day.shortLabel())
            append(" · ")
        }
        if (isEstimated) {
            append("~")
            append(item.formattedTime)
            append(" Est.")
        } else {
            append(item.formattedTime)
        }
    }
    val subtitle = remember(item.media) { item.media.secondaryTitle() }

    val cardBgState = animateColorAsState(
        targetValue = if (isFocused) colors.primaryContainer.copy(alpha = 0.22f) else colors.surfaceContainer,
        animationSpec = TvFocusColorTween,
        label = "tvScheduleCardBg"
    )
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused) 1.015f else 1f,
        animationSpec = TvFocusScaleTween,
        label = "tvScheduleCardScale"
    )

    val timePillBg = when {
        isEstimated -> colors.secondaryContainer
        isFocused -> colors.primaryContainer
        else -> colors.tertiaryContainer
    }
    val timePillFg = when {
        isEstimated -> colors.onSecondaryContainer
        isFocused -> colors.onPrimaryContainer
        else -> colors.onTertiaryContainer
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .tvClickable(
                focusRequester = focusRequester,
                onFocusedChanged = { isFocused = it },
                onClick = onOpen
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(ScheduleCardShape)
            .drawBehind { drawRect(cardBgState.value) }
            .then(if (isFocused) Modifier.border(2.dp, colors.primary, ScheduleCardShape) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvPosterArtwork(
                title = item.media.name,
                image = item.image,
                modifier = Modifier
                    .width(64.dp)
                    .height(90.dp),
                shape = RoundedCornerShape(10.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = timePillBg
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isEstimated) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = "Estimated",
                                    tint = timePillFg,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = timeText,
                                style = TextStyle(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = timePillFg,
                                    fontFeatureSettings = "tnum"
                                ),
                                maxLines = 1
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceContainerHigh
                    ) {
                        Text(
                            text = epBadgeText,
                            style = TextStyle(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.onSurfaceVariant,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    if (isFavourite) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Favourite",
                            tint = colors.secondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Text(
                    text = item.media.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isFocused) Color.White else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
