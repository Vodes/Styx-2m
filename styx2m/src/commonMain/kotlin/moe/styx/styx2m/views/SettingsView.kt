package moe.styx.styx2m.views

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import moe.styx.common.compose.components.buttons.IconButtonWithTooltip
import moe.styx.common.compose.components.layout.MainScaffold
import moe.styx.common.compose.components.misc.ExpandableSettings
import moe.styx.common.compose.components.settings.MetadataSettings
import moe.styx.common.compose.components.settings.TrackingSettings
import moe.styx.common.compose.navigation.Screen
import moe.styx.common.compose.navigation.ScreenModel
import moe.styx.common.compose.navigation.rememberScreenModel
import moe.styx.common.compose.utils.LocalGlobalNavigator
import moe.styx.common.compose.utils.LocalIsTv
import moe.styx.common.compose.utils.LocalLayoutSize
import moe.styx.styx2m.views.settings.AppSettings
import moe.styx.styx2m.views.settings.AppearanceSettings
import moe.styx.styx2m.views.settings.MpvSettings
import moe.styx.styx2m.views.tv.TvSettingsView

class SettingsView : Screen {

    @Composable
    override fun Content() {
        val isTv = LocalIsTv.current
        if (isTv) {
            TvSettingsView()
            return
        }

        val sizes = LocalLayoutSize.current
        val nav = LocalGlobalNavigator.current
        val vm = if (sizes.isWide)
            rememberScreenModel("wide-settings-vm") { SettingsViewModel() }
        else
            rememberScreenModel("settings-vm") { SettingsViewModel() }

        MainScaffold(title = "Settings", actions = {
            IconButtonWithTooltip(Icons.Default.Info, "View info about this app") {
                nav.push(AboutView())
            }
        }) {
            Row {
                Column(Modifier.padding(8.dp).weight(1f).verticalScroll(rememberScrollState(), true)) {
                    ExpandableSettings(
                        "Appearance Settings",
                        vm.isExpanded(SettingsSection.Appearance),
                        { vm.toggle(SettingsSection.Appearance) }
                    ) {
                        AppearanceSettings()
                    }
                    ExpandableSettings(
                        "Metadata Settings",
                        vm.isExpanded(SettingsSection.Metadata),
                        { vm.toggle(SettingsSection.Metadata) }
                    ) {
                        MetadataSettings()
                    }
                    ExpandableSettings(
                        "Tracking Settings",
                        vm.isExpanded(SettingsSection.Tracking),
                        { vm.toggle(SettingsSection.Tracking) }
                    ) {
                        TrackingSettings()
                    }
                    ExpandableSettings(
                        "App Settings",
                        vm.isExpanded(SettingsSection.App),
                        { vm.toggle(SettingsSection.App) }
                    ) {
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
