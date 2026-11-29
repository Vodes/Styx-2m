package moe.styx.styx2m.player.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.styx2m.player.MediaPlayer
import moe.styx.styx2m.player.PlayerTrack
import moe.styx.styx2m.player.touch.displayMetadata
import moe.styx.styx2m.player.touch.displayTitle

@Composable
internal fun TvTrackSelectionOverlay(
    audioTracks: List<PlayerTrack>,
    subtitleTracks: List<PlayerTrack>,
    mediaPlayer: MediaPlayer,
    onDismiss: () -> Unit
) {
    val audioFocusRequesters = remember(audioTracks.size) { List(audioTracks.size) { FocusRequester() } }
    val subFocusRequesters = remember(subtitleTracks.size) { List(subtitleTracks.size + 1) { FocusRequester() } }
    val subtitleDisabled = subtitleTracks.none { it.isSelected }

    LaunchedEffect(audioTracks.size, subtitleTracks.size) {
        delay(56)
        val selectedAudioIdx = audioTracks.indexOfFirst { it.isSelected }
        val target = when {
            selectedAudioIdx >= 0 -> audioFocusRequesters.getOrNull(selectedAudioIdx)
            audioFocusRequesters.isNotEmpty() -> audioFocusRequesters.first()
            subtitleDisabled -> subFocusRequesters.firstOrNull()
            else -> {
                val selectedSubIdx = subtitleTracks.indexOfFirst { it.isSelected }.coerceAtLeast(0)
                subFocusRequesters.getOrNull(selectedSubIdx + 1) ?: subFocusRequesters.firstOrNull()
            }
        }
        target?.let { runCatching { it.requestFocus() } }
    }

    Box(
        Modifier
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
            modifier = Modifier
                .fillMaxWidth(0.68f)
                .heightIn(min = 220.dp, max = 420.dp),
            shape = AppShapes.extraLarge,
            color = darkScheme.surfaceContainerLow,
            tonalElevation = 4.dp
        ) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Subtitles, contentDescription = null, tint = darkScheme.primary, modifier = Modifier.size(20.dp))
                        Text("Audio & Subtitles", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = darkScheme.onSurface)
                    }
                    TvPlayerCompactButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Close tracks",
                        onClick = onDismiss
                    )
                }

                HorizontalDivider(color = darkScheme.outlineVariant.copy(alpha = 0.4f))

                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (audioTracks.isNotEmpty()) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Audio", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = darkScheme.onSurfaceVariant)
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                itemsIndexed(audioTracks) { index, track ->
                                    TvTrackOptionRow(
                                        focusRequester = audioFocusRequesters[index],
                                        label = track.displayTitle(),
                                        metadata = track.displayMetadata(),
                                        selected = track.isSelected,
                                        onMoveUp = if (index > 0) {
                                            { runCatching { audioFocusRequesters[index - 1].requestFocus() } }
                                        } else null,
                                        onMoveDown = if (index < audioTracks.lastIndex) {
                                            { runCatching { audioFocusRequesters[index + 1].requestFocus() } }
                                        } else null,
                                        onMoveRight = {
                                            val targetIdx = index.coerceIn(0, subFocusRequesters.lastIndex)
                                            runCatching { subFocusRequesters[targetIdx].requestFocus() }
                                        },
                                        onSelect = {
                                            if (!track.isSelected) {
                                                mediaPlayer.setAudioTrack(track.id)
                                                onDismiss()
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        VerticalDivider(
                            modifier = Modifier.fillMaxHeight(0.85f),
                            color = darkScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Subtitles", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = darkScheme.onSurfaceVariant)
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item(key = "tv-sub-off") {
                                TvTrackOptionRow(
                                    focusRequester = subFocusRequesters[0],
                                    label = "Off",
                                    metadata = null,
                                    selected = subtitleDisabled,
                                    leadingIcon = Icons.Default.SubtitlesOff,
                                    onMoveDown = if (subtitleTracks.isNotEmpty()) {
                                        { runCatching { subFocusRequesters[1].requestFocus() } }
                                    } else null,
                                    onMoveLeft = if (audioFocusRequesters.isNotEmpty()) {
                                        { runCatching { audioFocusRequesters[0].requestFocus() } }
                                    } else null,
                                    onSelect = {
                                        if (!subtitleDisabled) {
                                            mediaPlayer.setSubtitleTrack(-1)
                                            onDismiss()
                                        }
                                    }
                                )
                            }
                            itemsIndexed(subtitleTracks) { index, track ->
                                val reqIdx = index + 1
                                TvTrackOptionRow(
                                    focusRequester = subFocusRequesters[reqIdx],
                                    label = track.displayTitle(),
                                    metadata = track.displayMetadata(),
                                    selected = track.isSelected,
                                    onMoveUp = { runCatching { subFocusRequesters[reqIdx - 1].requestFocus() } },
                                    onMoveDown = if (reqIdx < subFocusRequesters.lastIndex) {
                                        { runCatching { subFocusRequesters[reqIdx + 1].requestFocus() } }
                                    } else null,
                                    onMoveLeft = if (audioFocusRequesters.isNotEmpty()) {
                                        {
                                            val targetIdx = reqIdx.coerceIn(0, audioFocusRequesters.lastIndex)
                                            runCatching { audioFocusRequesters[targetIdx].requestFocus() }
                                        }
                                    } else null,
                                    onSelect = {
                                        if (!track.isSelected) {
                                            mediaPlayer.setSubtitleTrack(track.id)
                                            onDismiss()
                                        }
                                    }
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
private fun TvTrackOptionRow(
    focusRequester: FocusRequester,
    label: String,
    metadata: String?,
    selected: Boolean,
    leadingIcon: ImageVector? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)? = null,
    onMoveRight: (() -> Unit)? = null,
    onSelect: () -> Unit
) {
    TvPlayerActionSurface(
        modifier = Modifier.fillMaxWidth(),
        highlighted = selected,
        focusRequester = focusRequester,
        onUp = onMoveUp,
        onDown = onMoveDown,
        onLeft = onMoveLeft,
        onRight = onMoveRight,
        onClick = onSelect
    ) { _ ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(18.dp), tint = darkScheme.onSurfaceVariant)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) darkScheme.primary else darkScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!metadata.isNullOrBlank()) {
                    Text(
                        metadata,
                        style = MaterialTheme.typography.labelSmall,
                        color = darkScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (selected) {
                Icon(
                    Icons.Default.Done,
                    contentDescription = "Selected",
                    modifier = Modifier.size(18.dp),
                    tint = darkScheme.primary
                )
            }
        }
    }
}
