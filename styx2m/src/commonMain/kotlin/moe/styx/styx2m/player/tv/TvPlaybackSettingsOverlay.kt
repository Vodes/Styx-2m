package moe.styx.styx2m.player.tv

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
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
    onPerformanceOverlayChange: (Boolean) -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onAspectModeChange: (VideoAspectMode) -> Unit,
    onSubtitleDelayChange: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val rows = remember(capabilities) {
        buildList {
            if (capabilities.supportsDiagnostics) add("stats")
            if (capabilities.supportsPlaybackSpeed) add("speed")
            if (capabilities.supportsAspectMode) add("aspect")
            if (capabilities.supportsSubtitleDelay) add("subdelay")
        }
    }
    val focusRequesters = remember(rows.size) { List(rows.size) { FocusRequester() } }

    LaunchedEffect(rows.size) {
        delay(48)
        focusRequesters.firstOrNull()?.let { runCatching { it.requestFocus() } }
    }

    fun stepSpeed(delta: Int) {
        val currentIdx = PlaybackSpeedOptions.indexOfFirst { abs(it - playbackSpeed) < 0.01f }.takeIf { it >= 0 } ?: 2
        val nextIdx = (currentIdx + delta).coerceIn(0, PlaybackSpeedOptions.lastIndex)
        onPlaybackSpeedChange(PlaybackSpeedOptions[nextIdx])
    }

    fun stepAspect(delta: Int) {
        val entries = VideoAspectMode.entries
        val nextIdx = (entries.indexOf(aspectMode) + delta + entries.size) % entries.size
        onAspectModeChange(entries[nextIdx])
    }

    TvModalOverlayScaffold(
        icon = Icons.Default.Tune,
        title = "Playback Settings",
        closeContentDescription = "Close settings",
        onDismiss = onDismiss,
        surfaceModifier = Modifier.fillMaxWidth(0.50f),
        contentSpacing = 8.dp
    ) {
        rows.forEachIndexed { index, key ->
            val moveUp: (() -> Unit)? = if (index > 0) {
                { runCatching { focusRequesters[index - 1].requestFocus() } }
            } else null
            val moveDown: (() -> Unit)? = if (index < rows.lastIndex) {
                { runCatching { focusRequesters[index + 1].requestFocus() } }
            } else null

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
                    onLeft = { stepAspect(-1) },
                    onRight = { stepAspect(1) },
                    onClick = { stepAspect(1) }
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
            }
        }

        Text(
            text = "Left / Right to adjust · OK to toggle/reset · Back to close",
            modifier = Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = darkScheme.onSurfaceVariant
        )
    }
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
        val iconTint = when {
            isFocused -> darkScheme.onPrimaryContainer
            highlighted -> darkScheme.primary
            else -> darkScheme.onSurfaceVariant
        }
        val labelColor = if (isFocused) darkScheme.onPrimaryContainer else darkScheme.onSurface
        val valueColor = when {
            isFocused -> darkScheme.onPrimaryContainer
            highlighted -> darkScheme.primary
            else -> darkScheme.onSurfaceVariant
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = iconTint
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
                color = valueColor
            )
        }
    }
}
