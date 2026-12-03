package moe.styx.styx2m.views

import Styx2m.styx2m.BuildConfig
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.NoAccounts
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dokar.sonner.TextToastAction
import com.dokar.sonner.Toast
import com.dokar.sonner.ToasterDefaults
import com.russhwolf.settings.get
import com.russhwolf.settings.set
import kotlinx.coroutines.launch
import moe.styx.common.Platform
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.buttons.IconButtonWithTooltip
import moe.styx.common.compose.components.layout.MainScaffold
import moe.styx.common.compose.components.misc.OnlineUsersIcon
import moe.styx.common.compose.http.login
import moe.styx.common.compose.navigation.*
import moe.styx.common.compose.settings
import moe.styx.common.compose.utils.*
import moe.styx.common.compose.viewmodels.MainDataViewModel
import moe.styx.common.compose.viewmodels.OverviewViewModel
import moe.styx.styx2m.misc.pushMediaView
import moe.styx.styx2m.views.misc.LoginView
import moe.styx.styx2m.views.misc.OutdatedView
import moe.styx.styx2m.views.tabs.Tabs
import moe.styx.styx2m.views.tv.TvAppShell

internal val FloatingBottomNavContentPadding = 128.dp
private val FloatingBottomNavBottomPadding = 42.dp

class MainOverview : Screen {

    override val key: ScreenKey
        get() = "MainOverview"

    @Composable
    override fun Content() {
        val toaster = LocalToaster.current
        val nav = LocalGlobalNavigator.current

        val overviewSm = nav.rememberNavigatorScreenModel("overview-vm") { MobileOverviewModel() }

        LaunchedEffectWhenCurrentScreen(overviewSm.versionState, overviewSm.isLoggedIn, ServerStatus.lastKnown) {
            if (overviewSm.versionState?.shouldForceUpdate() == true) {
                nav.replaceAll(OutdatedView())
            } else if (overviewSm.isLoggedIn == false && ServerStatus.lastKnown == ServerStatus.UNAUTHORIZED) {
                nav.replaceAll(LoginView())
            }
        }

        LaunchedEffect(overviewSm.versionState) {
            val ver = overviewSm.versionState?.latestPreRelease?.toString()
            if (!ver.isNullOrBlank() && overviewSm.versionState?.shouldShowToast() == true) {
                toaster.show(
                    Toast(
                        "New Pre-Release version available: $ver",
                        action = TextToastAction("Download") {
                            nav.push(OutdatedView(ver))
                        },
                        duration = ToasterDefaults.DurationLong
                    )
                )
                overviewSm.versionState!!.toastShown = true
            }
        }

        val sm = nav.rememberNavigatorScreenModel("main-vm") { MainDataViewModel() }

        val sizes = LocalLayoutSize.current
        val isTv = LocalIsTv.current
        val useRail = isTv || sizes.isWide
        val useFloatingBottomNav = !useRail && Platform.current == Platform.IOS
        val defaultTab = remember(isTv) { if (settings["favs-startup", isTv]) Tabs.favsTab else Tabs.seriesTab }
        LaunchedEffect(Unit) {
            settings["episode-list-index"] = 0
        }
        TabNavigator(defaultTab) { tabNavigator ->
            if (isTv) {
                TvAppShell(
                    sm = sm,
                    overviewSm = overviewSm,
                    currentTab = tabNavigator.current
                )
                return@TabNavigator
            }
            MainScaffold(
                Modifier.fillMaxSize(),
                title = BuildConfig.APP_NAME,
                addPopButton = false,
                addAnimatedTitleBackground = useRail,
                titleClickable = {
                    nav.push(AboutView())
                },
                actions = {
                    OverviewLoadingIndicator(
                        sm = sm,
                        minWidth = if (isTv) 26.dp else 20.dp,
                        maxWidth = if (isTv) 60.dp else 40.dp
                    )
                    if (overviewSm.isOffline == true) {
                        IconButtonWithTooltip(Icons.Filled.CloudOff, ServerStatus.getLastKnownText()) {}
                    }

                    if (overviewSm.isLoggedIn == false) {
                        IconButtonWithTooltip(
                            Icons.Filled.NoAccounts,
                            "You are not logged in!\nClick to retry."
                        ) {
                            overviewSm.screenModelScope.launch {
                                val loginJob = overviewSm.runLoginAndChecks()
                                loginJob.join()
                                if (login != null) {
                                    sm.updateData(updateStores = true)
                                }
                            }
                        }
                    }
                    OnlineUsersIcon(sm) { nav.pushMediaView(it) }
                    if (!useRail)
                        IconButtonWithTooltip(Icons.Filled.Settings, "Settings") {
                            nav.push(
                                SettingsView()
                            )
                        }
                },
                bottomBarContent = if (!useRail && !useFloatingBottomNav) {
                    {
                        BottomNavBar()
                    }
                } else null
            ) {
                Box(Modifier.fillMaxSize()) {
                    if (useRail) {
                        Row(
                            Modifier.fillMaxSize().then(if (isTv) Modifier.padding(0.dp, 0.dp, 10.dp, 10.dp) else Modifier),
                            verticalAlignment = Alignment.Top
                        ) {
                            SideNavRail(nav, isTv || sizes.isLandScape)
                            CurrentTab()
                        }
                    } else {
                        CurrentTab()
                    }

                    if (useFloatingBottomNav) {
                        Box(Modifier.align(Alignment.BottomCenter)) {
                            BottomNavBar()
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun BottomNavBar() {
        if (Platform.current == Platform.IOS) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 18.dp,
                        top = 10.dp,
                        end = 18.dp,
                        bottom = FloatingBottomNavBottomPadding
                    ),
                contentAlignment = Alignment.Center
            ) {
                NavigationBar(
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .shadow(8.dp, AppShapes.extraLarge)
                        .clip(AppShapes.extraLarge),
                    tonalElevation = 8.dp,
                    containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
                    windowInsets = WindowInsets(0, 0, 0, 0)
                ) {
                    TabNavItem(Tabs.seriesTab)
                    TabNavItem(Tabs.moviesTab)
                    TabNavItem(Tabs.favsTab)
                    TabNavItem(Tabs.scheduleTab)
                }
            }
            return
        }

        NavigationBar(tonalElevation = 10.dp) {
            TabNavItem(Tabs.seriesTab)
            TabNavItem(Tabs.moviesTab)
            TabNavItem(Tabs.favsTab)
            TabNavItem(Tabs.scheduleTab)
        }
    }
}

@Composable
fun SideNavRail(parentNav: Navigator, isLandscape: Boolean) {
    NavigationRail(
        Modifier.fillMaxHeight().padding(7.dp, 6.dp, 3.dp, 8.dp).shadow(2.dp, AppShapes.large)
            .clip(AppShapes.large),
        containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
    ) {
        RailNavItem(Tabs.seriesTab)
        RailNavItem(Tabs.moviesTab)
        RailNavItem(Tabs.favsTab)
        RailNavItem(Tabs.scheduleTab)
        if (isLandscape)
            Spacer(Modifier.weight(1f))
        else
            Spacer(Modifier.height(50.dp))
        NavigationRailItem(
            selected = false,
            onClick = { parentNav.push(SettingsView()) },
            icon = { Icon(Icons.Filled.Settings, "Settings") },
            label = { Text("Settings") },
            alwaysShowLabel = true,
        )
    }
}

@Composable
fun RowScope.TabNavItem(tab: Tab) {
    val tabNavigator = LocalTabNavigator.current

    NavigationBarItem(
        selected = tabNavigator.current.key == tab.key,
        onClick = { tabNavigator.current = tab },
        icon = { Icon(painter = tab.options.icon!!, contentDescription = tab.options.title) },
        label = { Text(tab.options.title) },
        alwaysShowLabel = false,
        colors = NavigationBarItemDefaults.colors(
            unselectedIconColor = MaterialTheme.colorScheme.onSurface,
            unselectedTextColor = MaterialTheme.colorScheme.onSurface,
            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
fun RailNavItem(tab: Tab) {
    val tabNavigator = LocalTabNavigator.current

    NavigationRailItem(
        selected = tabNavigator.current.key == tab.key,
        onClick = { tabNavigator.current = tab },
        icon = { Icon(painter = tab.options.icon!!, contentDescription = tab.options.title) },
        label = { Text(tab.options.title, modifier = Modifier.padding(3.dp, 1.dp)) },
        alwaysShowLabel = true,
        colors = NavigationRailItemDefaults.colors(
            unselectedIconColor = MaterialTheme.colorScheme.onSurface,
            unselectedTextColor = MaterialTheme.colorScheme.onSurface,
            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
internal fun OverviewLoadingIndicator(sm: MainDataViewModel, minWidth: Dp, maxWidth: Dp) {
    val isLoading by sm.isLoadingStateFlow.collectAsState()
    if (isLoading) {
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                trackColor = MaterialTheme.colorScheme.surfaceColorAtElevation(18.dp),
                gapSize = 0.dp,
                modifier = Modifier.requiredWidthIn(minWidth, maxWidth)
            )
        }
    }
}

class MobileOverviewModel : OverviewViewModel()
