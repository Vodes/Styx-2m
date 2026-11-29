package moe.styx.styx2m.player.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.styx2m.player.PlayerBackendCapabilities
import moe.styx.styx2m.player.VideoAspectMode
import kotlin.math.abs

private val TvPlaybackSpeeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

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
        val currentIdx = TvPlaybackSpeeds.indexOfFirst { abs(it - playbackSpeed) < 0.01f }.takeIf { it >= 0 } ?: 2
        val nextIdx = (currentIdx + delta).coerceIn(0, TvPlaybackSpeeds.lastIndex)
        onPlaybackSpeedChange(TvPlaybackSpeeds[nextIdx])
    }

    fun stepAspect(delta: Int) {
        val entries = VideoAspectMode.entries
        val nextIdx = (entries.indexOf(aspectMode) + delta + entries.size) % entries.size
        onAspectModeChange(entries[nextIdx])
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyUp && (it.key == Key.Back || it.key == Key.Escape)) {
                    onDismiss()
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.50f),
            shape = AppShapes.extraLarge,
            color = darkScheme.surfaceContainerLow,
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, tint = darkScheme.primary, modifier = Modifier.size(20.dp))
                        Text("Playback Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = darkScheme.onSurface)
                    }
                    TvPlayerCompactButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Close settings",
                        onClick = onDismiss
                    )
                }

                HorizontalDivider(color = darkScheme.outlineVariant.copy(alpha = 0.4f))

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

                        "speed" -> {
                            val label = if (abs(playbackSpeed - 1.0f) < 0.01f) "1× (Normal)" else "${playbackSpeed}×".replace(".0×", "×")
                            TvSettingRow(
                                icon = Icons.Default.Speed,
                                label = "Playback Speed",
                                valueText = label,
                                highlighted = abs(playbackSpeed - 1.0f) > 0.01f,
                                focusRequester = focusRequesters[index],
                                onMoveUp = moveUp,
                                onMoveDown = moveDown,
                                onLeft = { stepSpeed(-1) },
                                onRight = { stepSpeed(1) },
                                onClick = { stepSpeed(1) }
                            )
                        }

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

                        "subdelay" -> {
                            val formatted = if (subtitleDelayMs >= 0L) "+${subtitleDelayMs}ms" else "${subtitleDelayMs}ms"
                            TvSettingRow(
                                icon = Icons.Default.Subtitles,
                                label = "Subtitle Sync",
                                valueText = formatted,
                                highlighted = subtitleDelayMs != 0L,
                                focusRequester = focusRequesters[index],
                                onMoveUp = moveUp,
                                onMoveDown = moveDown,
                                onLeft = { onSubtitleDelayChange(subtitleDelayMs - 100L) },
                                onRight = { onSubtitleDelayChange(subtitleDelayMs + 100L) },
                                onClick = { onSubtitleDelayChange(0L) }
                            )
                        }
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
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (isFocused || highlighted) darkScheme.primary else darkScheme.onSurfaceVariant
            )
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = darkScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (isFocused || highlighted) darkScheme.primary else darkScheme.onSurfaceVariant
            )
        }
    }
}
