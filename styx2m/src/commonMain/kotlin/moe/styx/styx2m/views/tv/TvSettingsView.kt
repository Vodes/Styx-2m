package moe.styx.styx2m.views.tv

import Styx2m.styx2m.BuildConfig
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.styx.common.compose.AppContextImpl
import moe.styx.common.compose.components.misc.deviceTypeIcon
import moe.styx.common.compose.components.settings.MetadataSettings
import moe.styx.common.compose.components.settings.TrackingSettings
import moe.styx.common.compose.extensions.requestFocusSafely
import moe.styx.common.compose.extensions.tvClickable
import moe.styx.common.compose.extensions.tvFocusGroup
import moe.styx.common.compose.extensions.tvTrapFocusEdges
import moe.styx.common.compose.navigation.rememberNavigatorScreenModel
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.utils.fetchDeviceInfo
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.extension.toBoolean
import moe.styx.styx2m.player.PlayerBackHandler
import moe.styx.styx2m.views.MobileOverviewModel
import moe.styx.styx2m.views.settings.AppSettings
import moe.styx.styx2m.views.settings.AppUpdateControls
import moe.styx.styx2m.views.settings.AppearanceSettings
import moe.styx.styx2m.views.settings.MpvSettings
import moe.styx.styx2m.views.tv.comp.TvFocusColorTween

private enum class TvSettingsCategory(
    val label: String,
    val description: String,
    val icon: ImageVector
) {
    Update("App Update", "Check for and install the latest Styx release.", Icons.Default.SystemUpdate),
    Appearance("Appearance", "Theme, layout, and visual preferences.", Icons.Default.Palette),
    Metadata("Metadata", "Preferred titles, synopses, and episode ordering.", Icons.Default.Language),
    Tracking("Tracking", "AniList, MyAnimeList, and watch progress sync.", Icons.Default.Sync),
    App("App & Storage", "Servers, downloads, cache, and application behavior.", Icons.Default.Storage),
    Player("Player", "Playback engine, hardware decoding, and video post-processing.", Icons.Default.PlayCircleOutline),
    About("About", "Application version, device details, and library statistics.", Icons.Default.Info)
}

@Composable
internal fun TvSettingsView() {
    val nav = LocalGlobalNavigator.current
    val overviewSm = nav.rememberNavigatorScreenModel("overview-vm") { MobileOverviewModel() }
    val mainSm = nav.rememberNavigatorScreenModel("main-vm") { MainDataViewModel() }
    val colors = MaterialTheme.colorScheme

    val canUpdate = overviewSm.versionState?.canUpdate() == true
    val categories = remember(canUpdate) {
        buildList {
            if (canUpdate) add(TvSettingsCategory.Update)
            add(TvSettingsCategory.Appearance)
            add(TvSettingsCategory.Metadata)
            add(TvSettingsCategory.Tracking)
            add(TvSettingsCategory.App)
            add(TvSettingsCategory.Player)
            add(TvSettingsCategory.About)
        }
    }

    var activeCategory by remember(canUpdate) {
        mutableStateOf(if (canUpdate) TvSettingsCategory.Update else TvSettingsCategory.Appearance)
    }
    var hasRightPaneFocus by remember { mutableStateOf(false) }
    val railRequester = remember { FocusRequester() }
    val categoryRequesters = remember { TvSettingsCategory.entries.associateWith { FocusRequester() } }
    val rightPaneRequester = remember { FocusRequester() }
    val rightScrollState = rememberScrollState()

    fun focusActiveCategory() {
        categoryRequesters[activeCategory]?.requestFocusSafely()
    }

    PlayerBackHandler(enabled = hasRightPaneFocus) {
        focusActiveCategory()
    }

    LaunchedEffect(Unit) {
        focusActiveCategory()
    }

    LaunchedEffect(activeCategory) {
        rightScrollState.scrollTo(0)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surfaceContainerLowest)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Left floating M3 category rail
            Surface(
                modifier = Modifier
                    .width(236.dp)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(24.dp),
                color = colors.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .tvFocusGroup(
                            focusRequester = railRequester,
                            restoreFocus = false,
                            trapUp = true,
                            trapDown = true,
                            trapLeft = true,
                            onEnter = {
                                categoryRequesters[activeCategory]?.requestFocusSafely()
                            },
                            onExit = {
                                if (requestedFocusDirection == FocusDirection.Right) {
                                    rightPaneRequester.requestFocusSafely()
                                }
                            }
                        )
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                    }

                    Spacer(Modifier.height(4.dp))

                    categories.forEach { category ->
                        val requester = categoryRequesters.getValue(category)
                        TvSettingsRailItem(
                            category = category,
                            active = activeCategory == category,
                            showNewBadge = category == TvSettingsCategory.Update,
                            focusRequester = requester,
                            onFocused = { activeCategory = category },
                            onClick = {
                                activeCategory = category
                                rightPaneRequester.requestFocusSafely()
                            }
                        )
                    }
                }
            }

            // Right M3 tonal detail sheet
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onFocusChanged { hasRightPaneFocus = it.hasFocus }
                    .tvFocusGroup(
                        focusRequester = rightPaneRequester,
                        restoreFocus = false,
                        trapUp = true,
                        trapDown = true,
                        trapRight = true,
                        onExit = {
                            if (requestedFocusDirection == FocusDirection.Left) {
                                categoryRequesters[activeCategory]?.requestFocusSafely()
                            }
                        }
                    ),
                shape = RoundedCornerShape(24.dp),
                color = colors.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = activeCategory.label,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Text(
                        text = activeCategory.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))

                    key(activeCategory) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rightScrollState),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            when (activeCategory) {
                                TvSettingsCategory.Update -> {
                                    overviewSm.versionState?.availableUpdate?.let { update ->
                                        AppUpdateControls(update, Modifier.fillMaxWidth())
                                    }
                                }

                                TvSettingsCategory.Appearance -> AppearanceSettings()

                                TvSettingsCategory.Metadata -> MetadataSettings()

                                TvSettingsCategory.Tracking -> TrackingSettings()

                                TvSettingsCategory.App -> AppSettings()

                                TvSettingsCategory.Player -> MpvSettings()

                                TvSettingsCategory.About -> TvAboutPane(mainSm)
                            }
                        }
                    }

                    Text(
                        text = "OK to toggle or choose  ·  Left / Back to return to categories",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun TvSettingsRailItem(
    category: TvSettingsCategory,
    active: Boolean,
    showNewBadge: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    val bgState = animateColorAsState(
        targetValue = when {
            isFocused -> colors.primaryContainer
            active -> colors.tertiaryContainer
            else -> Color.Transparent
        },
        animationSpec = TvFocusColorTween,
        label = "tvSettingsRailBg"
    )
    val iconTint = when {
        isFocused -> colors.onPrimaryContainer
        active -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val textColor = when {
        isFocused -> colors.onPrimaryContainer
        active -> colors.onTertiaryContainer
        else -> colors.onSurfaceVariant
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .tvClickable(
                focusRequester = focusRequester,
                onFocusedChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused()
                },
                onClick = onClick
            )
            .clip(CircleShape)
            .drawBehind { drawRect(bgState.value) }
            .then(if (isFocused) Modifier.border(2.dp, colors.primary, CircleShape) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = category.label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isFocused || active) FontWeight.SemiBold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (showNewBadge) {
                Surface(
                    shape = CircleShape,
                    color = colors.secondary
                ) {
                    Text(
                        text = "New",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSecondary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TvAboutPane(mainSm: MainDataViewModel) {
    val storage by mainSm.storageFlow.collectAsState()
    val colors = MaterialTheme.colorScheme
    val config = remember { AppContextImpl.appConfig() }
    val deviceInfo = remember { fetchDeviceInfo() }

    val (uniqueShows, movies) = remember(storage.revision) {
        var shows = 0
        var movieCount = 0
        for (media in storage.mediaList) {
            if (media.isSeries.toBoolean()) {
                if (media.prequel.isNullOrBlank()) shows++
            } else {
                movieCount++
            }
        }
        shows to movieCount
    }
    val episodes = (storage.entryList.size - movies).coerceAtLeast(0)
    val osString = remember(deviceInfo) {
        deviceInfo.osVersion?.takeIf { it.isNotBlank() }?.let { "${deviceInfo.os} ($it)" } ?: deviceInfo.os
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TvAboutInfoCard(
            title = BuildConfig.APP_NAME,
            subtitle = "Version ${config.appVersion}",
            icon = Icons.Default.BuildCircle,
            badgeText = "TV"
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TvAboutStatTile(
                label = "Shows",
                value = uniqueShows.toString(),
                icon = Icons.Default.LiveTv,
                modifier = Modifier.weight(1f)
            )
            TvAboutStatTile(
                label = "Episodes",
                value = episodes.toString(),
                icon = Icons.Default.VideoLibrary,
                modifier = Modifier.weight(1f)
            )
            TvAboutStatTile(
                label = "Movies",
                value = movies.toString(),
                icon = Icons.Default.Movie,
                modifier = Modifier.weight(1f)
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .focusable(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceColorAtElevation(8.dp),
            shadowElevation = 2.dp,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.42f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Device & System",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary
                )
                TvAboutDetailLine(
                    icon = deviceTypeIcon(deviceInfo.type),
                    label = "OS",
                    value = osString
                )
                if (!deviceInfo.model.isNullOrBlank()) {
                    TvAboutDetailLine(
                        icon = Icons.Default.Style,
                        label = "Model",
                        value = deviceInfo.model!!
                    )
                }
                if (!deviceInfo.cpu.isNullOrBlank()) {
                    TvAboutDetailLine(
                        icon = Icons.Default.Memory,
                        label = "CPU",
                        value = deviceInfo.cpu!!
                    )
                }
                if (!deviceInfo.gpu.isNullOrBlank()) {
                    TvAboutDetailLine(
                        icon = Icons.Default.Brush,
                        label = "GPU",
                        value = deviceInfo.gpu!!
                    )
                }
                if (!deviceInfo.jvm.isNullOrBlank()) {
                    val jvmValue = deviceInfo.jvmVersion
                        ?.takeIf { it.isNotBlank() && !deviceInfo.jvm!!.contains(it) }
                        ?.let { "${deviceInfo.jvm} ($it)" }
                        ?: deviceInfo.jvm!!
                    TvAboutDetailLine(
                        icon = Icons.Default.Coffee,
                        label = "JVM",
                        value = jvmValue
                    )
                }
            }
        }
    }
}

@Composable
private fun TvAboutInfoCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    badgeText: String
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .focusable(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceColorAtElevation(8.dp),
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Surface(
                shape = CircleShape,
                color = colors.tertiaryContainer
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun TvAboutStatTile(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceColorAtElevation(8.dp),
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.secondary,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TvAboutDetailLine(
    icon: ImageVector,
    label: String,
    value: String
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.width(56.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
