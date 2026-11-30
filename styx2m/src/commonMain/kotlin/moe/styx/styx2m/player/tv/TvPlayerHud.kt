package moe.styx.styx2m.player.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.StateFlow
import moe.styx.common.compose.components.darkScheme
import moe.styx.styx2m.components.player.PlayerPerformanceOverlay
import moe.styx.styx2m.components.player.bottomPlayerScrimBrush
import moe.styx.styx2m.components.player.topPlayerScrimBrush
import moe.styx.styx2m.misc.Chapter
import moe.styx.styx2m.player.PlayerDiagnostics

internal data class TvHudActionSpec(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val isPrimary: Boolean = false,
    val highlighted: Boolean = false,
    val loading: Boolean = false,
    val animateIcon: Boolean = false,
    val focusRequester: FocusRequester = FocusRequester(),
    val onClick: () -> Unit = {}
)

internal data class TvPlayerHudState(
    val title: String,
    val subtitle: String?,
    val statusLine: String,
    val currentClock: String,
    val progressSeconds: Long,
    val durationSeconds: Long,
    val cacheEndSeconds: Long,
    val previewPositionSeconds: Long?,
    val chapters: List<Chapter>,
    val showPerformanceOverlay: Boolean,
    val diagnostics: PlayerDiagnostics?,
    val showChaptersStrip: Boolean,
    val controlsVisible: Boolean = true,
    val lastFocusedId: String? = null,
    val previewFocusedId: String? = null,
    val previewFocusedChapterIndex: Int? = null
)

@Composable
internal fun TvPlayerHud(
    state: TvPlayerHudState,
    topToolActions: List<TvHudActionSpec>,
    transportActions: List<TvHudActionSpec>,
    seekBarFocusRequester: FocusRequester = remember { FocusRequester() },
    defaultTopToolFocus: FocusRequester? = topToolActions.lastOrNull { it.enabled }?.focusRequester,
    primaryControlFocus: FocusRequester? = transportActions.firstOrNull { it.isPrimary }?.focusRequester,
    onFocusedIdChanged: (String) -> Unit = {},
    onInteraction: () -> Unit = {},
    onSeekBackward: () -> Unit = {},
    onSeekForward: () -> Unit = {},
    onConfirmSeek: () -> Unit = {},
    onOpenChapters: (() -> Unit)? = null,
    onSelectChapter: (Chapter) -> Unit = {},
    onCloseChapters: () -> Unit = {},
    diagnosticsFlow: StateFlow<PlayerDiagnostics?>? = null
) {
    fun retainVisual(id: String): Boolean {
        return state.previewFocusedId == id || (!state.controlsVisible && state.lastFocusedId == id)
    }

    fun focusNeighbor(items: List<TvHudActionSpec>, currentIndex: Int, direction: Int): (() -> Unit)? {
        var idx = currentIndex + direction
        while (idx in items.indices) {
            val candidate = items[idx]
            if (candidate.enabled) {
                return { runCatching { candidate.focusRequester.requestFocus() } }
            }
            idx += direction
        }
        return null
    }

    Box(Modifier.fillMaxSize()) {
        // Top gradient scrim
        Box(
            Modifier
                .fillMaxWidth()
                .height(114.dp)
                .align(Alignment.TopCenter)
                .background(topPlayerScrimBrush)
        )

        // Bottom gradient scrim
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (state.showChaptersStrip) 186.dp else 166.dp)
                .align(Alignment.BottomCenter)
                .background(bottomPlayerScrimBrush)
        )

        // Top header: title on left, floating Styx tool pill on top-right
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = CircleShape,
                color = darkScheme.surfaceContainerLow.copy(alpha = 0.62f),
                border = BorderStroke(1.dp, darkScheme.outlineVariant.copy(alpha = 0.25f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        tint = darkScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!state.subtitle.isNullOrBlank()) {
                    Text(
                        text = state.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (topToolActions.isNotEmpty()) {
                Surface(
                    shape = CircleShape,
                    color = darkScheme.surfaceContainerLow.copy(alpha = 0.64f),
                    border = BorderStroke(1.dp, darkScheme.outlineVariant.copy(alpha = 0.26f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        topToolActions.forEachIndexed { index, spec ->
                            TvHudActionButton(
                                icon = spec.icon,
                                label = spec.label,
                                enabled = spec.enabled,
                                isPrimary = spec.isPrimary,
                                highlighted = spec.highlighted,
                                loading = spec.loading,
                                animateIcon = spec.animateIcon,
                                retainFocusVisual = retainVisual(spec.id),
                                focusRequester = spec.focusRequester,
                                onMoveDown = { runCatching { seekBarFocusRequester.requestFocus() } },
                                onMoveLeft = focusNeighbor(topToolActions, index, -1),
                                onMoveRight = focusNeighbor(topToolActions, index, 1),
                                onFocused = {
                                    onFocusedIdChanged(spec.id)
                                    onInteraction()
                                },
                                onClick = spec.onClick
                            )
                        }
                    }
                }
            }
        }

        // Performance Overlay (auto-hides with HUD)
        if (state.showPerformanceOverlay) {
            TvPerformanceOverlaySlot(
                diagnosticsFlow = diagnosticsFlow,
                staticDiagnostics = state.diagnostics,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 28.dp, end = 28.dp, top = 76.dp)
            )
        }

        // Bottom area: either Chapters strip (D-pad Down) or lean seekbar + transport + clock
        if (state.showChaptersStrip && state.chapters.isNotEmpty()) {
            TvChaptersStrip(
                chapters = state.chapters,
                currentPositionSeconds = state.progressSeconds,
                onSelectChapter = onSelectChapter,
                onMoveUp = onCloseChapters,
                onFocused = onInteraction,
                previewFocusedIndex = state.previewFocusedChapterIndex,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 28.dp, vertical = 20.dp)
            )
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 28.dp, end = 28.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvPlayerSeekBar(
                    progress = state.progressSeconds,
                    cacheEnd = state.cacheEndSeconds,
                    duration = state.durationSeconds,
                    chapters = state.chapters,
                    previewPosition = state.previewPositionSeconds,
                    focusRequester = seekBarFocusRequester,
                    retainFocusVisual = retainVisual("seekbar"),
                    onMoveUp = defaultTopToolFocus?.let { target ->
                        { runCatching { target.requestFocus() } }
                    },
                    onMoveDown = { primaryControlFocus?.let { runCatching { it.requestFocus() } } },
                    onFocused = {
                        onFocusedIdChanged("seekbar")
                        onInteraction()
                    },
                    onFocusLost = {},
                    onSeekBackward = onSeekBackward,
                    onSeekForward = onSeekForward,
                    onConfirmSeek = onConfirmSeek
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    transportActions.forEachIndexed { index, spec ->
                        TvHudActionButton(
                            icon = spec.icon,
                            label = spec.label,
                            enabled = spec.enabled,
                            isPrimary = spec.isPrimary,
                            highlighted = spec.highlighted,
                            loading = spec.loading,
                            animateIcon = spec.animateIcon,
                            retainFocusVisual = retainVisual(spec.id),
                            focusRequester = spec.focusRequester,
                            onMoveUp = { runCatching { seekBarFocusRequester.requestFocus() } },
                            onMoveDown = onOpenChapters,
                            onMoveLeft = focusNeighbor(transportActions, index, -1),
                            onMoveRight = focusNeighbor(transportActions, index, 1),
                            onFocused = {
                                onFocusedIdChanged(spec.id)
                                onInteraction()
                            },
                            onClick = spec.onClick
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (state.statusLine.isNotBlank()) {
                            Text(
                                text = state.statusLine,
                                style = TextStyle(
                                    fontSize = 12.sp,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontFeatureSettings = "tnum"
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (state.currentClock.isNotBlank()) {
                            Text(
                                text = state.currentClock,
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }
                }

                if (state.chapters.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Chapters available below",
                            tint = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvPerformanceOverlaySlot(
    diagnosticsFlow: StateFlow<PlayerDiagnostics?>?,
    staticDiagnostics: PlayerDiagnostics?,
    modifier: Modifier = Modifier
) {
    val liveDiagnostics = diagnosticsFlow?.collectAsState()?.value ?: staticDiagnostics
    PlayerPerformanceOverlay(
        diagnostics = liveDiagnostics,
        modifier = modifier
    )
}
