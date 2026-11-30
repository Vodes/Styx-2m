package moe.styx.styx2m.views

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.buttons.IconButtonWithTooltip
import moe.styx.common.compose.components.layout.MainScaffold
import moe.styx.common.compose.components.misc.ExpandableSettings
import moe.styx.common.compose.components.settings.MetadataSettings
import moe.styx.common.compose.components.settings.TrackingSettings
import moe.styx.common.compose.navigation.Screen
import moe.styx.common.compose.navigation.ScreenModel
import moe.styx.common.compose.navigation.rememberNavigatorScreenModel
import moe.styx.common.compose.navigation.rememberScreenModel
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.utils.LocalIsTv
import moe.styx.common.compose.utils.LocalLayoutSize
import moe.styx.styx2m.views.settings.AppSettings
import moe.styx.styx2m.views.settings.AppUpdateControls
import moe.styx.styx2m.views.settings.AppearanceSettings
import moe.styx.styx2m.views.settings.MpvSettings

class SettingsView : Screen {

    @Composable
    override fun Content() {
        val sizes = LocalLayoutSize.current
        val nav = LocalGlobalNavigator.current
        val isTv = LocalIsTv.current
        val vm = if (!isTv) {
            if (sizes.isWide)
                rememberScreenModel("wide-settings-vm") { SettingsViewModel() }
            else
                rememberScreenModel("settings-vm") { SettingsViewModel() }
        } else null

        MainScaffold(title = "Settings", actions = {
            IconButtonWithTooltip(Icons.Default.Info, "View info about this app") {
                nav.push(AboutView())
            }
        }) {
            if (isTv) {
                TvSettingsContent()
                return@MainScaffold
            }

            Row {
                Column(Modifier.padding(8.dp).weight(1f).verticalScroll(rememberScrollState(), true)) {
                    ExpandableSettings(
                        "Appearance Settings",
                        vm!!.isExpanded(SettingsSection.Appearance),
                        { vm.toggle(SettingsSection.Appearance) }) {
                        AppearanceSettings()
                    }
                    ExpandableSettings(
                        "Metadata Settings",
                        vm.isExpanded(SettingsSection.Metadata),
                        { vm.toggle(SettingsSection.Metadata) }) {
                        MetadataSettings()
                    }
                    ExpandableSettings(
                        "Tracking Settings",
                        vm.isExpanded(SettingsSection.Tracking),
                        { vm.toggle(SettingsSection.Tracking) }) {
                        TrackingSettings()
                    }
                    ExpandableSettings(
                        "App Settings",
                        vm.isExpanded(SettingsSection.App),
                        { vm.toggle(SettingsSection.App) }) {
                        AppSettings()
                    }
                    if (!sizes.isWide) {
                        ExpandableSettings(
                            "Player Settings",
                            vm.isExpanded(SettingsSection.Player),
                            { vm.toggle(SettingsSection.Player) },
                            false
                        ) {
                            MpvSettings()
                        }
                    }
                }
                if (sizes.isWide) {
                    VerticalDivider(Modifier.fillMaxHeight().padding(3.dp, 8.dp), thickness = 2.dp)
                    Column(Modifier.padding(8.dp).weight(1f).verticalScroll(rememberScrollState(), true)) {
                        MpvSettings()
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSettingsContent() {
    val nav = LocalGlobalNavigator.current
    val overviewSm = nav.rememberNavigatorScreenModel("overview-vm") { MobileOverviewModel() }
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (overviewSm.versionState?.canUpdate() == true) {
            item(key = "app-update", contentType = "settings-section") {
                TvSettingsSection("App Update") {
                    AppUpdateControls(
                        overviewSm.versionState!!.availableUpdate,
                        Modifier.fillMaxWidth()
                    )
                }
            }
        }
        item(key = "appearance", contentType = "settings-section") { TvSettingsSection("Appearance Settings") { AppearanceSettings() } }
        item(key = "metadata", contentType = "settings-section") { TvSettingsSection("Metadata Settings") { MetadataSettings() } }
        item(key = "tracking", contentType = "settings-section") { TvSettingsSection("Tracking Settings") { TrackingSettings() } }
        item(key = "app", contentType = "settings-section") { TvSettingsSection("App Settings") { AppSettings() } }
        item(key = "player", contentType = "settings-section") { TvSettingsSection("Player Settings") { MpvSettings() } }
    }
}

@Composable
private fun TvSettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AppShapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp),
        tonalElevation = 1.dp
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

enum class SettingsSection {
    Appearance,
    Metadata,
    Tracking,
    App,
    Player
}

class SettingsViewModel : ScreenModel {
    var expandedSection by mutableStateOf<SettingsSection?>(SettingsSection.Appearance)
        private set

    fun isExpanded(section: SettingsSection): Boolean = expandedSection == section

    fun toggle(section: SettingsSection) {
        expandedSection = if (expandedSection == section) null else section
    }
}
