package moe.styx.styx2m.player.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.common.extension.containsAny
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.secondsDurationString
import moe.styx.styx2m.player.PlayerBackendCapabilities
import moe.styx.styx2m.player.PlayerTrack
import moe.styx.styx2m.player.PlayerTrackType
import moe.styx.styx2m.player.VideoAspectMode
import kotlin.math.abs

private val PlaybackSpeedOptions = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

fun PlayerTrack.displayTitle(): String {
    val lang = language?.takeIf { it.isNotBlank() }?.let(::formatLanguageLabel)
    val label = title?.trim()?.takeIf { it.isNotBlank() }
    return when {
        lang != null && label != null -> {
            if (label.contains(lang, ignoreCase = true)) label else "$lang · $label"
        }

        lang != null -> lang
        label != null -> label
        else -> "Track #$id"
    }
}

fun PlayerTrack.displayMetadata(): String? {
    val parts = buildList {
        codec?.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
        if (type == PlayerTrackType.AUDIO && channels != null && channels > 0) {
            add(
                when (channels) {
                    1 -> "Mono"
                    2 -> "2.0"
                    6 -> "5.1"
                    8 -> "7.1"
                    else -> "${channels}ch"
                }
            )
        }
        if (isForced) add("Forced")
        if (isDefault) add("Default")
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private fun formatLanguageLabel(raw: String): String {
    return when (raw.lowercase()) {
        "en", "eng" -> "English"
        "ja", "jpn" -> "Japanese"
        "de", "deu", "ger" -> "German"
        "fr", "fra", "fre" -> "French"
        "es", "spa" -> "Spanish"
        "it", "ita" -> "Italian"
        "pt", "por" -> "Portuguese"
        "ru", "rus" -> "Russian"
        "ko", "kor" -> "Korean"
        "zh", "zho", "chi" -> "Chinese"
        "und" -> "Unknown"
        else -> raw.replaceFirstChar { it.uppercase() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioSubtitlesModalSheet(
    audioTracks: List<PlayerTrack>,
    subtitleTracks: List<PlayerTrack>,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 540.dp,
        containerColor = darkScheme.surfaceContainerLow,
        contentColor = darkScheme.onSurface,
        shape = AppShapes.extraLarge,
        dragHandle = { CompactSheetDragHandle() }
    ) {
        AudioSubtitlesSheetContent(
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            onSelectAudio = {
                onSelectAudio(it)
                onDismiss()
            },
            onSelectSubtitle = {
                onSelectSubtitle(it)
                onDismiss()
            },
            onDismiss = onDismiss
        )
    }
}

@Composable
fun AudioSubtitlesSheetContent(
    audioTracks: List<PlayerTrack>,
    subtitleTracks: List<PlayerTrack>,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val subtitleDisabled = subtitleTracks.none { it.isSelected }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 8.dp)
    ) {
        SheetHeader(
            icon = Icons.Default.Subtitles,
            title = "Audio & Subtitles",
            onDismiss = onDismiss
        )
        HorizontalDivider(color = darkScheme.outlineVariant.copy(alpha = 0.35f))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useTwoColumns = maxWidth >= 460.dp && audioTracks.isNotEmpty()
            if (useTwoColumns) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 230.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        SectionHeading("Audio")
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(audioTracks, key = { "audio-${it.id}" }) { track ->
                                TrackSheetRow(
                                    title = track.displayTitle(),
                                    subtitle = track.displayMetadata(),
                                    selected = track.isSelected,
                                    onClick = { if (!track.isSelected) onSelectAudio(track.id) }
                                )
                            }
                        }
                    }

                    VerticalDivider(
                        modifier = Modifier.fillMaxHeight().padding(vertical = 6.dp),
                        color = darkScheme.outlineVariant.copy(alpha = 0.32f)
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        SectionHeading("Subtitles")
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            item(key = "sub-off") {
                                TrackSheetRow(
                                    title = "Off",
                                    subtitle = null,
                                    selected = subtitleDisabled,
                                    leadingIcon = Icons.Default.SubtitlesOff,
                                    onClick = { if (!subtitleDisabled) onSelectSubtitle(-1) }
                                )
                            }
                            items(subtitleTracks, key = { "sub-${it.id}" }) { track ->
                                TrackSheetRow(
                                    title = track.displayTitle(),
                                    subtitle = track.displayMetadata(),
                                    selected = track.isSelected,
                                    onClick = { if (!track.isSelected) onSelectSubtitle(track.id) }
                                )
                            }
                        }
                    }
                }
            } else {
                var selectedTab by remember { mutableIntStateOf(if (audioTracks.isEmpty()) 1 else 0) }
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (audioTracks.isNotEmpty()) {
                        SecondaryTabRow(
                            selectedTabIndex = selectedTab,
                            containerColor = Color.Transparent,
                            contentColor = darkScheme.primary
                        ) {
                            Tab(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                text = { Text("Audio (${audioTracks.size})", style = MaterialTheme.typography.labelMedium) }
                            )
                            Tab(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                text = { Text("Subtitles (${subtitleTracks.size})", style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 280.dp)
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (selectedTab == 0 && audioTracks.isNotEmpty()) {
                            items(audioTracks, key = { "audio-${it.id}" }) { track ->
                                TrackSheetRow(
                                    title = track.displayTitle(),
                                    subtitle = track.displayMetadata(),
                                    selected = track.isSelected,
                                    onClick = { if (!track.isSelected) onSelectAudio(track.id) }
                                )
                            }
                        } else {
                            item(key = "sub-off") {
                                TrackSheetRow(
                                    title = "Off",
                                    subtitle = null,
                                    selected = subtitleDisabled,
                                    leadingIcon = Icons.Default.SubtitlesOff,
                                    onClick = { if (!subtitleDisabled) onSelectSubtitle(-1) }
                                )
                            }
                            items(subtitleTracks, key = { "sub-${it.id}" }) { track ->
                                TrackSheetRow(
                                    title = track.displayTitle(),
                                    subtitle = track.displayMetadata(),
                                    selected = track.isSelected,
                                    onClick = { if (!track.isSelected) onSelectSubtitle(track.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = darkScheme.onSurfaceVariant
    )
}

@Composable
private fun TrackSheetRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    val containerColor = if (selected) {
        darkScheme.primary.copy(alpha = 0.14f)
    } else {
        Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(AppShapes.medium)
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (selected) darkScheme.primary else darkScheme.onSurfaceVariant
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) darkScheme.primary else darkScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = darkScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                modifier = Modifier.size(18.dp),
                tint = darkScheme.primary
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSettingsModalSheet(
    capabilities: PlayerBackendCapabilities,
    performanceOverlayEnabled: Boolean,
    playbackSpeed: Float,
    aspectMode: VideoAspectMode,
    subtitleDelayMs: Long,
    onPerformanceOverlayChange: (Boolean) -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onAspectModeChange: (VideoAspectMode) -> Unit,
    onSubtitleDelayChange: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 520.dp,
        containerColor = darkScheme.surfaceContainerLow,
        contentColor = darkScheme.onSurface,
        shape = AppShapes.extraLarge,
        dragHandle = { CompactSheetDragHandle() }
    ) {
        PlaybackSettingsSheetContent(
            capabilities = capabilities,
            performanceOverlayEnabled = performanceOverlayEnabled,
            playbackSpeed = playbackSpeed,
            aspectMode = aspectMode,
            subtitleDelayMs = subtitleDelayMs,
            onPerformanceOverlayChange = onPerformanceOverlayChange,
            onPlaybackSpeedChange = onPlaybackSpeedChange,
            onAspectModeChange = onAspectModeChange,
            onSubtitleDelayChange = onSubtitleDelayChange,
            onDismiss = onDismiss
        )
    }
}

@Composable
fun PlaybackSettingsSheetContent(
    capabilities: PlayerBackendCapabilities,
    performanceOverlayEnabled: Boolean,
    playbackSpeed: Float,
    aspectMode: VideoAspectMode,
    subtitleDelayMs: Long,
    onPerformanceOverlayChange: (Boolean) -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onAspectModeChange: (VideoAspectMode) -> Unit,
    onSubtitleDelayChange: (Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 10.dp)
    ) {
        SheetHeader(
            icon = Icons.Default.Tune,
            title = "Playback Settings",
            onDismiss = onDismiss
        )
        HorizontalDivider(color = darkScheme.outlineVariant.copy(alpha = 0.35f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (capabilities.supportsDiagnostics) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.medium)
                        .clickable { onPerformanceOverlayChange(!performanceOverlayEnabled) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Equalizer,
                        contentDescription = null,
                        tint = if (performanceOverlayEnabled) darkScheme.primary else darkScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Performance Overlay",
                            style = MaterialTheme.typography.bodyMedium,
                            color = darkScheme.onSurface
                        )
                        Text(
                            text = "Show playback & display stats with controls",
                            style = MaterialTheme.typography.labelSmall,
                            color = darkScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = performanceOverlayEnabled,
                        onCheckedChange = onPerformanceOverlayChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = darkScheme.onPrimary,
                            checkedTrackColor = darkScheme.primary
                        )
                    )
                }
            }

            if (capabilities.supportsPlaybackSpeed) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SettingRowTitle(icon = Icons.Default.Speed, title = "Playback Speed")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PlaybackSpeedOptions.forEach { option ->
                            val selected = abs(playbackSpeed - option) < 0.01f
                            val label = if (option == 1.0f) "1×" else "${option}×".replace(".0×", "×")
                            FilterChip(
                                selected = selected,
                                onClick = { onPlaybackSpeedChange(option) },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                colors = styxFilterChipColors()
                            )
                        }
                    }
                }
            }

            if (capabilities.supportsAspectMode) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SettingRowTitle(icon = Icons.Default.AspectRatio, title = "Video Scaling")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VideoAspectMode.entries.forEach { mode ->
                            FilterChip(
                                selected = aspectMode == mode,
                                onClick = { onAspectModeChange(mode) },
                                label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                                colors = styxFilterChipColors()
                            )
                        }
                    }
                }
            }

            if (capabilities.supportsSubtitleDelay) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SettingRowTitle(icon = Icons.Default.Subtitles, title = "Subtitle Sync")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = { onSubtitleDelayChange(subtitleDelayMs - 100L) },
                            modifier = Modifier.size(30.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = darkScheme.surfaceContainerHigh,
                                contentColor = darkScheme.onSurface
                            )
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Decrease subtitle delay", modifier = Modifier.size(16.dp))
                        }
                        Surface(
                            modifier = Modifier
                                .clip(AppShapes.medium)
                                .clickable { onSubtitleDelayChange(0L) },
                            color = darkScheme.surfaceContainerHigh,
                            shape = AppShapes.medium
                        ) {
                            val formatted = if (subtitleDelayMs >= 0) "+${subtitleDelayMs}ms" else "${subtitleDelayMs}ms"
                            Text(
                                text = formatted,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (subtitleDelayMs != 0L) darkScheme.primary else darkScheme.onSurface
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { onSubtitleDelayChange(subtitleDelayMs + 100L) },
                            modifier = Modifier.size(30.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = darkScheme.surfaceContainerHigh,
                                contentColor = darkScheme.onSurface
                            )
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Increase subtitle delay", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaptersModalSheet(
    chapters: List<Chapter>,
    currentPositionSeconds: Long,
    onSelectChapter: (Chapter) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 520.dp,
        containerColor = darkScheme.surfaceContainerLow,
        contentColor = darkScheme.onSurface,
        shape = AppShapes.extraLarge,
        dragHandle = { CompactSheetDragHandle() }
    ) {
        ChaptersSheetContent(
            chapters = chapters,
            currentPositionSeconds = currentPositionSeconds,
            onSelectChapter = {
                onSelectChapter(it)
                onDismiss()
            },
            onDismiss = onDismiss
        )
    }
}

@Composable
fun ChaptersSheetContent(
    chapters: List<Chapter>,
    currentPositionSeconds: Long,
    onSelectChapter: (Chapter) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sorted = remember(chapters) {
        chapters.filter { !it.time.isNaN() && !it.time.isInfinite() && it.time >= 0f }.sortedBy { it.time }
    }
    val activeIndex = remember(sorted, currentPositionSeconds) {
        sorted.indexOfLast { it.time <= currentPositionSeconds + 0.5f }.coerceAtLeast(0)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 8.dp)
    ) {
        SheetHeader(
            icon = Icons.AutoMirrored.Filled.FormatListBulleted,
            title = "Chapters",
            onDismiss = onDismiss
        )
        HorizontalDivider(color = darkScheme.outlineVariant.copy(alpha = 0.35f))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 110.dp, max = 240.dp)
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(sorted) { index, chapter ->
                val isActive = index == activeIndex
                val isSpecial = chapter.title.containsAny("op", "opening", "intro", "ed", "ending", "credits", "outro")
                val rowBg = if (isActive) darkScheme.primary.copy(alpha = 0.14f) else Color.Transparent

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .clip(AppShapes.medium)
                        .background(rowBg)
                        .clickable { onSelectChapter(chapter) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = chapter.time.toLong().secondsDurationString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) darkScheme.primary else darkScheme.onSurfaceVariant
                    )
                    Text(
                        text = chapter.title.ifBlank { "Chapter ${index + 1}" },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isActive) darkScheme.primary else darkScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isSpecial) {
                        Surface(
                            color = darkScheme.secondary.copy(alpha = 0.22f),
                            shape = AppShapes.small
                        ) {
                            Text(
                                text = "OP/ED",
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = darkScheme.secondary
                            )
                        }
                    }
                    if (isActive) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Current chapter",
                            modifier = Modifier.size(16.dp),
                            tint = darkScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactSheetDragHandle() {
    BottomSheetDefaults.DragHandle(
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
        width = 32.dp,
        height = 3.dp,
        color = darkScheme.outlineVariant.copy(alpha = 0.65f)
    )
}

@Composable
private fun SheetHeader(
    icon: ImageVector,
    title: String,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = darkScheme.primary,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = darkScheme.onSurface
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close",
                tint = darkScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SettingRowTitle(
    icon: ImageVector,
    title: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = darkScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = darkScheme.onSurface
        )
    }
}

@Composable
private fun styxFilterChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = darkScheme.surfaceContainerHigh,
    labelColor = darkScheme.onSurface,
    selectedContainerColor = darkScheme.primary.copy(alpha = 0.22f),
    selectedLabelColor = darkScheme.primary
)
