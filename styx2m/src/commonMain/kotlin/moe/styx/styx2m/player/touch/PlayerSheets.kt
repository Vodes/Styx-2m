package moe.styx.styx2m.player.touch

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.styx2m.components.player.SpecialChapterBadge
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.misc.secondsDurationString
import moe.styx.styx2m.player.*
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StyxPlayerModalSheet(
    maxWidth: Dp,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = maxWidth,
        containerColor = darkScheme.surfaceContainerLow,
        contentColor = darkScheme.onSurface,
        shape = AppShapes.extraLarge,
        dragHandle = { CompactSheetDragHandle() }
    ) {
        HidePlayerSheetSystemBars()
        content()
    }
}

@Composable
fun AudioSubtitlesModalSheet(
    audioTracks: List<PlayerTrack>,
    subtitleTracks: List<PlayerTrack>,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    StyxPlayerModalSheet(maxWidth = 540.dp, onDismiss = onDismiss) {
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
                            audioTrackItems(audioTracks, onSelectAudio)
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
                            subtitleTrackItems(subtitleTracks, subtitleDisabled, onSelectSubtitle)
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
                            audioTrackItems(audioTracks, onSelectAudio)
                        } else {
                            subtitleTrackItems(subtitleTracks, subtitleDisabled, onSelectSubtitle)
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.audioTrackItems(
    audioTracks: List<PlayerTrack>,
    onSelectAudio: (Int) -> Unit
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

private fun LazyListScope.subtitleTrackItems(
    subtitleTracks: List<PlayerTrack>,
    subtitleDisabled: Boolean,
    onSelectSubtitle: (Int) -> Unit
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

@Composable
fun PlaybackSettingsModalSheet(
    capabilities: PlayerBackendCapabilities,
    performanceOverlayEnabled: Boolean,
    playbackSpeed: Float,
    aspectMode: VideoAspectMode,
    subtitleDelayMs: Long,
    processingState: VideoProcessingState,
    onPerformanceOverlayChange: (Boolean) -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onAspectModeChange: (VideoAspectMode) -> Unit,
    onSubtitleDelayChange: (Long) -> Unit,
    onDebandModeChange: (DebandMode) -> Unit,
    onShaderPresetChange: (ShaderPreset) -> Unit,
    onDismiss: () -> Unit
) {
    StyxPlayerModalSheet(maxWidth = 520.dp, onDismiss = onDismiss) {
        PlaybackSettingsSheetContent(
            capabilities = capabilities,
            performanceOverlayEnabled = performanceOverlayEnabled,
            playbackSpeed = playbackSpeed,
            aspectMode = aspectMode,
            subtitleDelayMs = subtitleDelayMs,
            processingState = processingState,
            onPerformanceOverlayChange = onPerformanceOverlayChange,
            onPlaybackSpeedChange = onPlaybackSpeedChange,
            onAspectModeChange = onAspectModeChange,
            onSubtitleDelayChange = onSubtitleDelayChange,
            onDebandModeChange = onDebandModeChange,
            onShaderPresetChange = onShaderPresetChange,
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
    processingState: VideoProcessingState,
    onPerformanceOverlayChange: (Boolean) -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onAspectModeChange: (VideoAspectMode) -> Unit,
    onSubtitleDelayChange: (Long) -> Unit,
    onDebandModeChange: (DebandMode) -> Unit,
    onShaderPresetChange: (ShaderPreset) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showShaderPicker by remember { mutableStateOf(false) }

    PlayerBackHandler(enabled = showShaderPicker) {
        showShaderPicker = false
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 10.dp)
    ) {
        SheetHeader(
            icon = if (showShaderPicker) Icons.Default.AutoFixHigh else Icons.Default.Tune,
            title = if (showShaderPicker) "Upscaling Shader" else "Playback Settings",
            onBack = if (showShaderPicker) {
                { showShaderPicker = false }
            } else {
                null
            },
            onDismiss = onDismiss
        )
        HorizontalDivider(color = darkScheme.outlineVariant.copy(alpha = 0.35f))

        if (showShaderPicker) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 300.dp)
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(ShaderPreset.entries, key = { it.id }) { preset ->
                    TrackSheetRow(
                        title = preset.label,
                        subtitle = preset.description,
                        selected = processingState.shaderPreset == preset,
                        onClick = {
                            onShaderPresetChange(preset)
                            showShaderPicker = false
                        }
                    )
                }
            }
            return
        }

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
                            FilterChip(
                                selected = selected,
                                onClick = { onPlaybackSpeedChange(option) },
                                label = { Text(formatPlaybackSpeed(option), style = MaterialTheme.typography.labelMedium) },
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
                            onClick = { onSubtitleDelayChange(subtitleDelayMs - SUBTITLE_DELAY_STEP_MS) },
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
                            Text(
                                text = formatSubtitleDelay(subtitleDelayMs),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (subtitleDelayMs != 0L) darkScheme.primary else darkScheme.onSurface
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { onSubtitleDelayChange(subtitleDelayMs + SUBTITLE_DELAY_STEP_MS) },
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

            if (capabilities.supportsDeband) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SettingRowTitle(icon = Icons.Default.Gradient, title = "Deband")
                        val statusHint = formatDebandHint(processingState)
                        if (statusHint != null) {
                            Text(
                                text = statusHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (processingState.debandActive) darkScheme.primary else darkScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DebandMode.entries.forEach { mode ->
                            FilterChip(
                                selected = processingState.debandMode == mode,
                                onClick = { onDebandModeChange(mode) },
                                label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                                colors = styxFilterChipColors()
                            )
                        }
                    }
                }
            }

            if (capabilities.supportsShaders) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.medium)
                        .clickable { showShaderPicker = true }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingRowTitle(icon = Icons.Default.AutoFixHigh, title = "Shader")
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = processingState.formatShaderValue(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (processingState.shaderActive) darkScheme.primary else darkScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = darkScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (processingState.isDolbyVision && (capabilities.supportsDeband || capabilities.supportsShaders)) {
                Text(
                    text = DOLBY_VISION_BYPASS_NOTICE,
                    style = MaterialTheme.typography.labelSmall,
                    color = darkScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun ChaptersModalSheet(
    chapters: List<Chapter>,
    currentPositionSeconds: Long,
    onSelectChapter: (Chapter) -> Unit,
    onDismiss: () -> Unit
) {
    StyxPlayerModalSheet(maxWidth = 520.dp, onDismiss = onDismiss) {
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
    val sorted = remember(chapters) { chapters.normalizedSorted() }
    val activeIndex = remember(sorted, currentPositionSeconds) {
        sorted.activeChapterIndexAt(currentPositionSeconds)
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
            itemsIndexed(sorted, key = { index, chapter -> "$index-${chapter.time}" }) { index, chapter ->
                val isActive = index == activeIndex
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
                    if (chapter.title.isIntroOrOutroChapter()) {
                        SpecialChapterBadge()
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
    onBack: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (onBack != null) 6.dp else 14.dp, end = 6.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = darkScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = darkScheme.primary,
                modifier = Modifier.size(19.dp)
            )
        }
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

private fun formatDebandHint(state: VideoProcessingState): String? = when {
    state.isDolbyVision && state.debandMode != DebandMode.OFF -> "Skipped (DV)"
    state.debandMode != DebandMode.AUTO -> null
    state.debandActive -> "Active (8-bit)"
    state.effectiveBitDepth != null -> "Off (${state.effectiveBitDepth}-bit)"
    else -> "Off (no MediaInfo)"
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
