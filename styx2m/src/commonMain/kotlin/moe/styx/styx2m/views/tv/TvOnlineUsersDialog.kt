package moe.styx.styx2m.views.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import moe.styx.common.compose.components.misc.ResolvedPresenceEntry
import moe.styx.common.compose.components.misc.TvSelectableSurface
import moe.styx.common.compose.components.misc.deviceTypeIcon
import moe.styx.common.compose.components.misc.resolveWith
import moe.styx.common.compose.extensions.requestFocusSafely
import moe.styx.common.compose.threads.StyxGateway
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.data.Media
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.views.tv.comp.TvOverlayDialog

@Composable
internal fun TvOnlineUsersDialog(
    sm: MainDataViewModel,
    onDismiss: () -> Unit,
    onOpenMedia: (Media) -> Unit
) {
    val storage by sm.storageFlow.collectAsState()
    val onlineDevices by StyxGateway.onlineDevices.collectAsState()
    val isLoading = storage.revision == 0L && storage.mediaList.isEmpty()
    val resolvedUsers = remember(onlineDevices, storage) {
        onlineDevices.resolveWith(storage)
    }
    val firstFocusableIndex = remember(resolvedUsers) {
        resolvedUsers.indexOfFirst { it.media != null }
    }
    val firstRowRequester = remember { FocusRequester() }

    LaunchedEffect(firstFocusableIndex) {
        if (firstFocusableIndex >= 0) {
            delay(48)
            firstRowRequester.requestFocusSafely()
        }
    }

    TvOverlayDialog(
        title = "Online Users",
        subtitle = if (resolvedUsers.isEmpty()) "No one else is online right now." else "Select someone watching to open that title.",
        icon = Icons.Default.People,
        widthFraction = 0.50f,
        onDismiss = onDismiss
    ) {
        if (resolvedUsers.isEmpty()) {
            Text(
                text = "Nobody is currently active.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(
                    resolvedUsers,
                    key = { _, item -> item.presence.deviceId },
                    contentType = { _, _ -> "online-user" }
                ) { index, resolved ->
                    TvOnlineUserRow(
                        resolved = resolved,
                        isLoading = isLoading,
                        focusRequester = if (index == firstFocusableIndex) firstRowRequester else null,
                        onClick = {
                            resolved.media?.let(onOpenMedia)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TvOnlineUserRow(
    resolved: ResolvedPresenceEntry,
    isLoading: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val presence = resolved.presence
    val activity = presence.activity
    val media = resolved.media
    val entry = resolved.entry
    val displayName = resolved.displayName
    var isFocused by remember { mutableStateOf(false) }

    TvSelectableSurface(
        onActivate = onClick,
        enabled = media != null,
        shape = RoundedCornerShape(14.dp),
        focusRequester = focusRequester,
        onFocusedChanged = { isFocused = it },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = deviceTypeIcon(presence.deviceType),
                contentDescription = presence.deviceType.ifBlank { "Device" },
                modifier = Modifier.size(22.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (activity != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (activity.playing) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (activity.playing) "Playing" else "Paused",
                            modifier = Modifier.size(14.dp),
                            tint = if (isFocused) colors.onPrimaryContainer else colors.primary
                        )
                        val watchingText = when {
                            media != null && entry != null ->
                                if (media.isSeries.toBoolean()) "${media.name} · Ep ${entry.entryNumber}" else media.name

                            isLoading -> "Loading..."

                            else -> "Watching something"
                        }
                        Text(
                            text = watchingText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isFocused) {
                                colors.onPrimaryContainer.copy(alpha = 0.85f)
                            } else {
                                colors.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text(
                        text = "Browsing",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.65f)
                    )
                }
            }
            if (media != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isFocused) {
                        colors.onPrimaryContainer.copy(alpha = 0.16f)
                    } else {
                        colors.primary.copy(alpha = 0.14f)
                    }
                ) {
                    Text(
                        text = "Open",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isFocused) colors.onPrimaryContainer else colors.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}
