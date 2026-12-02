package moe.styx.styx2m.views.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dokar.sonner.Toast
import com.dokar.sonner.ToasterDefaults
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import moe.styx.common.compose.components.misc.distinctUserCount
import moe.styx.common.compose.extensions.requestFocusSafely
import moe.styx.common.compose.extensions.tvClickable
import moe.styx.common.compose.extensions.tvFocusGroup
import moe.styx.common.compose.extensions.tvTrapFocusEdges
import moe.styx.common.compose.http.login
import moe.styx.common.compose.navigation.LocalTabNavigator
import moe.styx.common.compose.navigation.ScreenModel
import moe.styx.common.compose.navigation.Tab
import moe.styx.common.compose.navigation.rememberNavigatorScreenModel
import moe.styx.common.compose.navigation.screenModelScope
import moe.styx.common.compose.threads.StyxGateway
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.utils.LocalToaster
import moe.styx.common.compose.utils.ServerStatus
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.styx2m.misc.pushMediaView
import moe.styx.styx2m.player.PlayerBackHandler
import moe.styx.styx2m.views.MobileOverviewModel
import moe.styx.styx2m.views.OverviewLoadingIndicator
import moe.styx.styx2m.views.SettingsView
import moe.styx.styx2m.views.tabs.Tabs
import moe.styx.styx2m.views.tv.comp.TvFocusColorTween

internal enum class TvNavDestination(
    val id: String,
    val label: String,
    val icon: ImageVector
) {
    Search("search", "Search", Icons.Default.Search),
    Favourites("favourites", "Favourites", Icons.Default.Star),
    Shows("shows", "Shows", Icons.Default.Tv),
    Movies("movies", "Movies", Icons.Default.Movie),
    Schedule("schedule", "Schedule", Icons.Default.CalendarMonth)
}

internal class TvShellStateViewModel : ScreenModel {
    var showSearch by mutableStateOf(false)
    var searchQuery by mutableStateOf("")
    var searchScope by mutableStateOf(TvSearchScope.All)
    var searchFocusedResultIndex: Int = 0
    var searchFocusInResults: Boolean = false
}

private val RailCollapsedWidth = 62.dp
private val RailExpandedWidth = 198.dp

@Composable
internal fun TvAppShell(
    sm: MainDataViewModel,
    overviewSm: MobileOverviewModel,
    currentTab: Tab
) {
    val nav = LocalGlobalNavigator.current
    val tabNavigator = LocalTabNavigator.current
    val toaster = LocalToaster.current
    val shellState = nav.rememberNavigatorScreenModel("tv-shell-vm") { TvShellStateViewModel() }
    val hasUpdate = overviewSm.versionState?.canUpdate() == true

    var showOnlineDialog by remember { mutableStateOf(false) }
    var railExpanded by remember { mutableStateOf(false) }
    var exitArmed by remember { mutableStateOf(false) }

    val railRequester = remember { FocusRequester() }
    val contentRequester = remember { FocusRequester() }
    val destRequesters = remember { TvNavDestination.entries.associateWith { FocusRequester() } }

    val activeDestination = remember(shellState.showSearch, currentTab.key) {
        when {
            shellState.showSearch -> TvNavDestination.Search
            currentTab.key == Tabs.favsTab.key -> TvNavDestination.Favourites
            currentTab.key == Tabs.moviesTab.key -> TvNavDestination.Movies
            currentTab.key == Tabs.scheduleTab.key -> TvNavDestination.Schedule
            else -> TvNavDestination.Shows
        }
    }
    val activeDestRequester = destRequesters.getValue(activeDestination)

    LaunchedEffect(exitArmed) {
        if (exitArmed) {
            delay(2500L)
            exitArmed = false
        }
    }

    fun selectDestination(dest: TvNavDestination) {
        exitArmed = false
        when (dest) {
            TvNavDestination.Search -> shellState.showSearch = true

            TvNavDestination.Favourites -> {
                shellState.showSearch = false
                tabNavigator.current = Tabs.favsTab
            }

            TvNavDestination.Shows -> {
                shellState.showSearch = false
                tabNavigator.current = Tabs.seriesTab
            }

            TvNavDestination.Movies -> {
                shellState.showSearch = false
                tabNavigator.current = Tabs.moviesTab
            }

            TvNavDestination.Schedule -> {
                shellState.showSearch = false
                tabNavigator.current = Tabs.scheduleTab
            }
        }
        contentRequester.requestFocusSafely()
    }

    // Back in content opens the navigation rail first; pressing Back in the rail requires a 2nd press to exit.
    PlayerBackHandler(enabled = !showOnlineDialog && (!railExpanded || !exitArmed)) {
        if (!railExpanded) {
            activeDestRequester.requestFocusSafely()
        } else {
            exitArmed = true
            toaster.show(
                Toast(
                    message = "Press Back again to exit",
                    duration = ToasterDefaults.DurationShort
                )
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        // Styx rounded M3 tonal content sheet with native focus restoration
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 82.dp, top = 10.dp, end = 10.dp, bottom = 10.dp)
                .tvFocusGroup(
                    focusRequester = contentRequester,
                    restoreFocus = true,
                    onExit = {
                        if (requestedFocusDirection == FocusDirection.Left) {
                            activeDestRequester.requestFocusSafely()
                        }
                    }
                ),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Box(Modifier.fillMaxSize()) {
                if (shellState.showSearch) {
                    TvSearchView(sm = sm, shellState = shellState)
                } else {
                    key(currentTab.key) {
                        currentTab.Content()
                    }
                }

                TvShellStatusStrip(
                    sm = sm,
                    isOffline = overviewSm.isOffline == true,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp)
                )
            }
        }

        if (railExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            )
        }

        TvFloatingRail(
            activeDestination = activeDestination,
            destRequesters = destRequesters,
            expanded = railExpanded,
            showRetryLogin = overviewSm.isLoggedIn == false,
            hasUpdate = hasUpdate,
            railRequester = railRequester,
            contentRequester = contentRequester,
            onExpandedChanged = { expanded ->
                railExpanded = expanded
                if (!expanded) exitArmed = false
            },
            onItemFocusChanged = { exitArmed = false },
            onSelectDestination = ::selectDestination,
            onRetryLogin = {
                overviewSm.screenModelScope.launch {
                    val loginJob = overviewSm.runLoginAndChecks()
                    loginJob.join()
                    if (login != null) {
                        sm.updateData(updateStores = true)
                    }
                }
            },
            onOpenOnline = {
                exitArmed = false
                showOnlineDialog = true
            },
            onOpenSettings = {
                exitArmed = false
                nav.push(SettingsView())
            }
        )
    }

    if (showOnlineDialog) {
        TvOnlineUsersDialog(
            sm = sm,
            onDismiss = {
                showOnlineDialog = false
                contentRequester.requestFocusSafely()
            },
            onOpenMedia = { media ->
                showOnlineDialog = false
                nav.pushMediaView(media)
            }
        )
    }
}

@Composable
private fun TvShellStatusStrip(
    sm: MainDataViewModel,
    isOffline: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OverviewLoadingIndicator(sm = sm, minWidth = 36.dp, maxWidth = 84.dp)
        if (isOffline) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Default.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = ServerStatus.getLastKnownText(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun TvFloatingRail(
    activeDestination: TvNavDestination,
    destRequesters: Map<TvNavDestination, FocusRequester>,
    expanded: Boolean,
    showRetryLogin: Boolean,
    hasUpdate: Boolean,
    railRequester: FocusRequester,
    contentRequester: FocusRequester,
    onExpandedChanged: (Boolean) -> Unit,
    onItemFocusChanged: () -> Unit,
    onSelectDestination: (TvNavDestination) -> Unit,
    onRetryLogin: () -> Unit,
    onOpenOnline: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val railWidthState = animateDpAsState(
        targetValue = if (expanded) RailExpandedWidth else RailCollapsedWidth,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "tvRailWidth"
    )
    val labelAlphaProvider = remember(railWidthState) {
        {
            ((railWidthState.value.value - 82f) / (RailExpandedWidth.value - 82f)).coerceIn(0f, 1f)
        }
    }

    Surface(
        modifier = Modifier
            .padding(start = 10.dp, top = 10.dp, bottom = 10.dp)
            .fillMaxHeight()
            .layout { measurable, constraints ->
                val targetWidthPx = railWidthState.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                val placeable = measurable.measure(
                    constraints.copy(minWidth = targetWidthPx, maxWidth = targetWidthPx)
                )
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            },
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        shadowElevation = if (expanded) 12.dp else 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .onFocusChanged { onExpandedChanged(it.hasFocus) }
                .tvFocusGroup(
                    focusRequester = railRequester,
                    restoreFocus = false,
                    trapUp = true,
                    trapDown = true,
                    trapLeft = true,
                    onEnter = {
                        destRequesters[activeDestination]?.requestFocusSafely()
                    },
                    onExit = {
                        if (requestedFocusDirection == FocusDirection.Right) {
                            contentRequester.requestFocusSafely()
                        }
                    }
                )
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.Start
        ) {
            TvRailBrandHeader(labelAlpha = labelAlphaProvider)

            Spacer(Modifier.height(14.dp))

            TvNavDestination.entries.forEach { dest ->
                TvFloatingRailItem(
                    icon = dest.icon,
                    label = dest.label,
                    expanded = expanded,
                    labelAlpha = labelAlphaProvider,
                    selected = dest == activeDestination,
                    focusRequester = destRequesters.getValue(dest),
                    onFocused = onItemFocusChanged,
                    onClick = { onSelectDestination(dest) }
                )
                Spacer(Modifier.height(5.dp))
            }

            Spacer(Modifier.weight(1f))

            if (showRetryLogin) {
                TvFloatingRailItem(
                    icon = Icons.Default.NoAccounts,
                    label = "Retry Login",
                    expanded = expanded,
                    labelAlpha = labelAlphaProvider,
                    selected = false,
                    onFocused = onItemFocusChanged,
                    onClick = onRetryLogin
                )
                Spacer(Modifier.height(4.dp))
            }

            TvOnlineRailItem(
                expanded = expanded,
                labelAlpha = labelAlphaProvider,
                onFocused = onItemFocusChanged,
                onClick = onOpenOnline
            )
            Spacer(Modifier.height(4.dp))

            TvFloatingRailItem(
                icon = Icons.Default.Settings,
                label = "Settings",
                expanded = expanded,
                labelAlpha = labelAlphaProvider,
                selected = false,
                showUpdateDot = hasUpdate,
                onFocused = onItemFocusChanged,
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun TvRailBrandHeader(labelAlpha: () -> Float) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(46.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "S",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = "Styx",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .graphicsLayer { alpha = labelAlpha() }
            )
        }
    }
}

@Composable
private fun TvOnlineRailItem(
    expanded: Boolean,
    labelAlpha: () -> Float,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    val onlineCountFlow = remember {
        StyxGateway.onlineDevices
            .map { users -> users.distinctUserCount() }
            .distinctUntilChanged()
    }
    val onlineCount by onlineCountFlow.collectAsState(0)

    TvFloatingRailItem(
        icon = Icons.Default.People,
        label = "Online",
        expanded = expanded,
        labelAlpha = labelAlpha,
        selected = false,
        badgeText = onlineCount.takeIf { it > 0 }?.toString(),
        onFocused = onFocused,
        onClick = onClick
    )
}

@Composable
private fun TvFloatingRailItem(
    icon: ImageVector,
    label: String,
    expanded: Boolean,
    labelAlpha: () -> Float,
    selected: Boolean,
    badgeText: String? = null,
    showUpdateDot: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    val bgColorState = animateColorAsState(
        targetValue = when {
            isFocused -> colors.primaryContainer
            selected -> colors.primary.copy(alpha = 0.22f)
            else -> Color.Transparent
        },
        animationSpec = TvFocusColorTween,
        label = "tvRailItemBg"
    )
    val contentColor = when {
        isFocused -> colors.onPrimaryContainer
        selected -> colors.primary
        else -> colors.onSurfaceVariant
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .tvClickable(
                focusRequester = focusRequester,
                onFocusedChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused()
                },
                onClick = onClick
            )
            .clip(CircleShape)
            .drawBehind { drawRect(bgColorState.value) }
            .then(if (isFocused) Modifier.border(2.dp, colors.primary, CircleShape) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(46.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = contentColor,
                        modifier = Modifier.size(19.dp)
                    )
                    if (!expanded && badgeText != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 9.dp, y = (-7).dp)
                                .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                                .clip(CircleShape)
                                .background(colors.secondary)
                                .border(1.5.dp, colors.surfaceContainerLow, CircleShape)
                                .padding(horizontal = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = badgeText,
                                style = TextStyle(
                                    fontSize = 9.sp,
                                    lineHeight = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSecondary,
                                    textAlign = TextAlign.Center,
                                    fontFeatureSettings = "tnum",
                                    lineHeightStyle = LineHeightStyle(
                                        alignment = LineHeightStyle.Alignment.Center,
                                        trim = LineHeightStyle.Trim.Both
                                    )
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    } else if (!expanded && showUpdateDot) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 5.dp, y = (-4).dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(colors.secondary)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp)
                    .graphicsLayer { alpha = labelAlpha() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isFocused || selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f)
                )
                if (badgeText != null) {
                    Surface(
                        shape = CircleShape,
                        color = if (isFocused) colors.onPrimaryContainer.copy(alpha = 0.16f) else colors.secondaryContainer
                    ) {
                        Text(
                            text = badgeText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isFocused) colors.onPrimaryContainer else colors.onSecondaryContainer,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                        )
                    }
                } else if (showUpdateDot) {
                    Surface(
                        shape = CircleShape,
                        color = if (isFocused) colors.onPrimaryContainer.copy(alpha = 0.16f) else colors.secondary
                    ) {
                        Text(
                            text = "New",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isFocused) colors.onPrimaryContainer else colors.onSecondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}
