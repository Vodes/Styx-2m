package moe.styx.styx2m.player.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import moe.styx.common.compose.components.darkScheme
import moe.styx.styx2m.player.*
import kotlin.math.abs

@Composable
internal fun TvPlaybackSettingsOverlay(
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
    var showShaderPicker by remember { mutableStateOf(false) }
    var returnFocusKey by remember { mutableStateOf<String?>(null) }

    if (showShaderPicker) {
        TvShaderPickerOverlay(
            processingState = processingState,
            onSelect = { preset ->
                onShaderPresetChange(preset)
                showShaderPicker = false
            },
            onBack = { showShaderPicker = false }
        )
        return
    }

    val rows = remember(capabilities) {
        buildList {
            if (capabilities.supportsDiagnostics) add("stats")
            if (capabilities.supportsPlaybackSpeed) add("speed")
            if (capabilities.supportsAspectMode) add("aspect")
            if (capabilities.supportsSubtitleDelay) add("subdelay")
            if (capabilities.supportsDeband) add("deband")
            if (capabilities.supportsShaders) add("shader")
        }
    }
    val focusRequesters = remember(rows.size) { List(rows.size) { FocusRequester() } }

    LaunchedEffect(rows.size, showShaderPicker) {
        delay(48)
        val targetIndex = returnFocusKey?.let(rows::indexOf)?.takeIf { it >= 0 } ?: 0
        returnFocusKey = null
        focusRequesters.getOrNull(targetIndex)?.let { runCatching { it.requestFocus() } }
    }

    fun stepSpeed(delta: Int) {
        val currentIdx = PlaybackSpeedOptions.indexOfFirst { abs(it - playbackSpeed) < 0.01f }.takeIf { it >= 0 } ?: 2
        val nextIdx = (currentIdx + delta).coerceIn(0, PlaybackSpeedOptions.lastIndex)
        onPlaybackSpeedChange(PlaybackSpeedOptions[nextIdx])
    }

    fun openShaderPicker() {
        returnFocusKey = "shader"
        showShaderPicker = true
    }

    TvModalOverlayScaffold(
        icon = Icons.Default.Tune,
        title = "Playback Settings",
        closeContentDescription = "Close settings",
        onDismiss = onDismiss,
        surfaceModifier = Modifier.fillMaxWidth(0.52f),
        contentSpacing = 8.dp
    ) {
        rows.forEachIndexed { index, key ->
            val (moveUp, moveDown) = focusRequesters.focusNavFor(index)

            when (key) {
                "stats" -> TvSettingRow(
                    icon = Icons.Default.Equalizer,
                    label = "Performance Overlay",
                    valueText = if (performanceOverlayEnabled) "On" else "Off",
                    highlighted = performanceOverlayEnabled,
                    focusRequester = focusRequesters[index],
                    onMoveUp = moveUp,
                    onMoveDown = moveDown,
                    onLeft = { onPerformanceOverlayChange(!performanceOverlayEnabled) },
                    onRight = { onPerformanceOverlayChange(!performanceOverlayEnabled) },
                    onClick = { onPerformanceOverlayChange(!performanceOverlayEnabled) }
                )

                "speed" -> TvSettingRow(
                    icon = Icons.Default.Speed,
                    label = "Playback Speed",
                    valueText = formatPlaybackSpeed(playbackSpeed, includeNormalLabel = true),
                    highlighted = abs(playbackSpeed - 1.0f) > 0.01f,
                    focusRequester = focusRequesters[index],
                    onMoveUp = moveUp,
                    onMoveDown = moveDown,
                    onLeft = { stepSpeed(-1) },
                    onRight = { stepSpeed(1) },
                    onClick = { stepSpeed(1) }
                )

                "aspect" -> TvSettingRow(
                    icon = Icons.Default.AspectRatio,
                    label = "Video Scaling",
                    valueText = aspectMode.label,
                    highlighted = aspectMode != VideoAspectMode.FIT,
                    focusRequester = focusRequesters[index],
                    onMoveUp = moveUp,
                    onMoveDown = moveDown,
                    onLeft = { onAspectModeChange(VideoAspectMode.entries.stepped(aspectMode, -1)) },
                    onRight = { onAspectModeChange(VideoAspectMode.entries.stepped(aspectMode, 1)) },
                    onClick = { onAspectModeChange(VideoAspectMode.entries.stepped(aspectMode, 1)) }
                )

                "subdelay" -> TvSettingRow(
                    icon = Icons.Default.Subtitles,
                    label = "Subtitle Sync",
                    valueText = formatSubtitleDelay(subtitleDelayMs),
                    highlighted = subtitleDelayMs != 0L,
                    focusRequester = focusRequesters[index],
                    onMoveUp = moveUp,
                    onMoveDown = moveDown,
                    onLeft = { onSubtitleDelayChange(subtitleDelayMs - SUBTITLE_DELAY_STEP_MS) },
                    onRight = { onSubtitleDelayChange(subtitleDelayMs + SUBTITLE_DELAY_STEP_MS) },
                    onClick = { onSubtitleDelayChange(0L) }
                )

                "deband" -> TvSettingRow(
                    icon = Icons.Default.Gradient,
                    label = "Deband",
                    valueText = formatTvDebandValue(processingState),
                    highlighted = processingState.debandActive,
                    focusRequester = focusRequesters[index],
                    onMoveUp = moveUp,
                    onMoveDown = moveDown,
                    onLeft = { onDebandModeChange(DebandMode.entries.stepped(processingState.debandMode, -1)) },
                    onRight = { onDebandModeChange(DebandMode.entries.stepped(processingState.debandMode, 1)) },
                    onClick = { onDebandModeChange(DebandMode.entries.stepped(processingState.debandMode, 1)) }
                )

                "shader" -> TvSettingRow(
                    icon = Icons.Default.AutoFixHigh,
                    label = "Shader",
                    valueText = processingState.formatShaderValue(compact = true),
                    highlighted = processingState.shaderActive,
                    focusRequester = focusRequesters[index],
                    onMoveUp = moveUp,
                    onMoveDown = moveDown,
                    onLeft = ::openShaderPicker,
                    onRight = ::openShaderPicker,
                    onClick = ::openShaderPicker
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

        Text(
            text = "Left / Right to adjust · OK to toggle/open · Back to close",
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = darkScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TvShaderPickerOverlay(
    processingState: VideoProcessingState,
    onSelect: (ShaderPreset) -> Unit,
    onBack: () -> Unit
) {
    val presets = ShaderPreset.entries
    val focusRequesters = remember { List(presets.size) { FocusRequester() } }
    val selectedIndex = presets.indexOf(processingState.shaderPreset).coerceAtLeast(0)

    PlayerBackHandler(enabled = true, onBack = onBack)

    LaunchedEffect(Unit) {
        delay(48)
        runCatching { focusRequesters[selectedIndex].requestFocus() }
    }

    TvModalOverlayScaffold(
        icon = Icons.Default.AutoFixHigh,
        title = "Upscaling Shader",
        closeContentDescription = "Back to playback settings",
        onDismiss = onBack,
        surfaceModifier = Modifier.fillMaxWidth(0.54f),
        contentSpacing = 6.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEachIndexed { index, preset ->
                val isSelected = processingState.shaderPreset == preset
                val (moveUp, moveDown) = focusRequesters.focusNavFor(index)

                TvPlayerActionSurface(
                    modifier = Modifier.fillMaxWidth(),
                    highlighted = isSelected,
                    focusRequester = focusRequesters[index],
                    onUp = moveUp,
                    onDown = moveDown,
                    onLeft = onBack,
                    onClick = { onSelect(preset) }
                ) { isFocused ->
                    val titleColor = when {
                        isFocused -> darkScheme.onPrimaryContainer
                        isSelected -> darkScheme.primary
                        else -> darkScheme.onSurface
                    }
                    val subtitleColor = if (isFocused) {
                        darkScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    } else {
                        darkScheme.onSurfaceVariant
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isFocused || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = titleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = preset.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = subtitleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                modifier = Modifier.size(18.dp),
                                tint = if (isFocused) darkScheme.onPrimaryContainer else darkScheme.primary
                            )
                        }
                    }
                }
            }
        }
        Text(
            text = "OK to apply · Left / Back to return",
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = darkScheme.onSurfaceVariant
        )
    }
}

private fun <T> List<T>.stepped(current: T, delta: Int): T = this[(indexOf(current) + delta + size) % size]

private fun List<FocusRequester>.focusNavFor(index: Int): Pair<(() -> Unit)?, (() -> Unit)?> {
    val up: (() -> Unit)? = if (index > 0) {
        { runCatching { this[index - 1].requestFocus() } }
    } else null
    val down: (() -> Unit)? = if (index < lastIndex) {
        { runCatching { this[index + 1].requestFocus() } }
    } else null
    return up to down
}

private fun formatTvDebandValue(state: VideoProcessingState): String = when {
    state.isDolbyVision && state.debandMode != DebandMode.OFF -> "${state.debandMode.label} (DV)"
    state.debandMode == DebandMode.AUTO -> if (state.debandActive) "Auto (On)" else "Auto (Off)"
    else -> state.debandMode.label
}

@Composable
private fun TvSettingRow(
    icon: ImageVector,
    label: String,
    valueText: String,
    highlighted: Boolean,
    focusRequester: FocusRequester,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    onClick: () -> Unit
) {
    TvPlayerActionSurface(
        modifier = Modifier.fillMaxWidth(),
        highlighted = highlighted,
        focusRequester = focusRequester,
        onUp = onMoveUp,
        onDown = onMoveDown,
        onLeft = onLeft,
        onRight = onRight,
        onClick = onClick
    ) { isFocused ->
        val accentColor = when {
            isFocused -> darkScheme.onPrimaryContainer
            highlighted -> darkScheme.primary
            else -> darkScheme.onSurfaceVariant
        }
        val labelColor = if (isFocused) darkScheme.onPrimaryContainer else darkScheme.onSurface
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = accentColor
            )
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal,
                color = labelColor
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = accentColor
            )
        }
    }
}
