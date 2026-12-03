package moe.styx.styx2m.views.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.russhwolf.settings.get
import com.russhwolf.settings.set
import moe.styx.common.Platform
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.misc.Toggles
import moe.styx.common.compose.components.misc.Toggles.settingsContainer
import moe.styx.common.compose.settings
import moe.styx.common.compose.utils.*
import moe.styx.styx2m.player.DebandMode
import moe.styx.styx2m.player.GlRenderResolutionMode
import moe.styx.styx2m.player.ShaderPreset

private val debandDescription = """
        Removes color banding on GPU output (switches off mediacodec plane while active; bypassed on Dolby Vision).
        Auto enables deband for 8-bit video (defaulting to off if MediaInfo is unavailable).
""".trimIndent()

private val shaderDescription = """
        GLSL upscaling shader for MPV (switches to GL output while active; bypassed on Dolby Vision).
        ArtCNN activates when upscaling >1.3×; NVScaler auto-skips HDR.
""".trimIndent()

private val glRenderResolutionDescription = """
        Framebuffer size for MPV's OpenGL output when Android scales the UI below the display's native resolution (such as 4K TVs or downscaled screens).
        Auto matches the display when shaders are active or video exceeds the UI size; Display always matches the display; Window stays at UI resolution.
""".trimIndent()

private val hwDecoding = """
        Use your GPU to decode the video. Both faster and more efficient.
        Leave on if at all possible and not causing issues.
        Copy is the same as yes but with copying the frame back to ram first.
        This may (will) work more reliably but will use more ram.
""".trimIndent()

private val backendDescription = """
        Selects the playback engine used when opening the player.
        Auto currently uses mpv. Media3 is experimental.
""".trimIndent()

private val mpvVoModeDescription = """
        mediacodec (default) outputs hardware-decoded video directly to a dedicated plane with a separate subtitle surface, falling back to GL automatically when needed.
        gl renders video and subtitles on a single GL/Vulkan surface using the driver below.
""".trimIndent()

private val matchRefreshRateDescription = """
        Votes the video's frame rate to Android so supported displays and Android TV boxes can match refresh rate (respects your device's system Match content frame rate setting on Android 12+).
""".trimIndent()

@Composable
fun MpvSettings() {
    var preferences by remember { mutableStateOf(MpvPreferences.getOrDefault()) }
    Column {
        Column(Modifier.settingsContainer()) {
            Text("Language Preferences", Modifier.padding(10.dp, 7.dp), style = MaterialTheme.typography.titleLarge)
            Text(
                "If nothing is selected here, it defaults to english subtitles.",
                Modifier.padding(10.dp, 5.dp),
                style = MaterialTheme.typography.titleMedium
            )
            Toggles.ContainerSwitch(
                "Prefer German subtitles",
                value = preferences.preferGerman,
            ) { preferences = preferences.copy(preferGerman = it).save() }
            Toggles.ContainerSwitch(
                "Prefer German dub",
                value = preferences.preferDeDub,
            ) { preferences = preferences.copy(preferDeDub = it).save() }
            Toggles.ContainerSwitch(
                "Prefer English dub",
                value = preferences.preferEnDub,
            ) { preferences = preferences.copy(preferEnDub = it).save() }
            Spacer(Modifier.height(3.dp))
        }

        if (Platform.current == Platform.ANDROID) {
            Column(Modifier.settingsContainer()) {
                Text("Playback Backend", Modifier.padding(10.dp, 7.dp), style = MaterialTheme.typography.titleLarge)
                Toggles.ContainerRadioSelect(
                    "Backend",
                    backendDescription,
                    value = settings["player-backend", "auto"],
                    choices = listOf("auto", "mpv", "media3"),
                ) { settings["player-backend"] = it }
                Spacer(Modifier.height(3.dp))
            }
        }

        if (Platform.current == Platform.ANDROID) {
            Column(Modifier.settingsContainer()) {
                Text("Performance / Quality", Modifier.padding(10.dp, 7.dp), style = MaterialTheme.typography.titleLarge)
                var debandMode by remember { mutableStateOf(DebandMode.readCurrent()) }
                Toggles.ContainerRadioSelect(
                    "Deband",
                    debandDescription,
                    value = debandMode.label,
                    choices = DebandMode.entries.map(DebandMode::label),
                ) { chosen ->
                    debandMode = DebandMode.fromLabel(chosen)
                    DebandMode.save(debandMode)
                }
                Toggles.ContainerRadioSelect(
                    "Deband Iterations",
                    "Higher = better (& slower)",
                    value = preferences.debandIterations,
                    choices = debandIterationsChoices,
                ) { preferences = preferences.copy(debandIterations = it).save() }

                var shaderPreset by remember { mutableStateOf(ShaderPreset.readCurrent()) }
                ShaderPresetSetting(
                    value = shaderPreset,
                    onValueChange = { chosen ->
                        shaderPreset = chosen
                        ShaderPreset.save(chosen)
                    }
                )

                Toggles.ContainerRadioSelect(
                    "Profile",
                    MpvDesc.profileDescription,
                    value = preferences.profile,
                    choices = profileChoices,
                ) { preferences = preferences.copy(profile = it).save() }

                Toggles.ContainerRadioSelect(
                    "Hardware Decoding",
                    hwDecoding,
                    value = settings["hwdec", "copy"],
                    choices = listOf("no", "yes", "copy"),
                ) { settings["hwdec"] = it }

                Toggles.ContainerRadioSelect(
                    "MPV Output Mode",
                    mpvVoModeDescription,
                    value = settings["mpv-vo-mode", "mediacodec"],
                    choices = listOf("mediacodec", "gl"),
                ) { settings["mpv-vo-mode"] = it }

                var glRenderResolution by remember { mutableStateOf(GlRenderResolutionMode.readCurrent()) }
                Toggles.ContainerRadioSelect(
                    "GL Render Resolution",
                    glRenderResolutionDescription,
                    value = glRenderResolution.label,
                    choices = GlRenderResolutionMode.entries.map(GlRenderResolutionMode::label),
                ) { chosen ->
                    glRenderResolution = GlRenderResolutionMode.fromLabel(chosen)
                    GlRenderResolutionMode.save(glRenderResolution)
                }

                Toggles.ContainerRadioSelect(
                    "GPU-API",
                    MpvDesc.gpuAPI,
                    value = preferences.gpuAPI,
                    choices = gpuApiChoices,
                ) { preferences = preferences.copy(gpuAPI = it).save() }
                Toggles.ContainerRadioSelect(
                    "Video Output Driver",
                    MpvDesc.outputDriver,
                    value = preferences.videoOutputDriver,
                    choices = videoOutputDriverChoices,
                ) { preferences = preferences.copy(videoOutputDriver = it).save() }
                Toggles.ContainerSwitch(
                    "Force 10bit Dithering",
                    MpvDesc.dither10bit,
                    value = preferences.dither10bit,
                ) { preferences = preferences.copy(dither10bit = it).save() }
                Toggles.ContainerSwitch(
                    "Blend Subtitles",
                    MpvDesc.blendSubs,
                    value = preferences.blendSubs,
                ) { preferences = preferences.copy(blendSubs = it).save() }
                var matchRefreshRate by remember { mutableStateOf(settings["match-refresh-rate", true]) }
                Toggles.ContainerSwitch(
                    "Match Content Frame Rate",
                    matchRefreshRateDescription,
                    value = matchRefreshRate,
                ) {
                    matchRefreshRate = it
                    settings["match-refresh-rate"] = it
                }
                Spacer(Modifier.height(3.dp))
            }
        }

        if (Platform.current == Platform.IOS) {
            Column(Modifier.settingsContainer()) {
                Text("Performance / Quality", Modifier.padding(10.dp, 7.dp), style = MaterialTheme.typography.titleLarge)
                Toggles.ContainerSwitch(
                    "Hardware Decoding",
                    MpvDesc.hwDecoding,
                    value = preferences.hwDecoding,
                ) { preferences = preferences.copy(hwDecoding = it).save() }
                Spacer(Modifier.height(3.dp))
            }
        }
    }
}

@Composable
private fun ShaderPresetSetting(
    value: ShaderPreset,
    onValueChange: (ShaderPreset) -> Unit
) {
    if (LocalIsTv.current) {
        Toggles.ContainerRadioSelect(
            "Upscaling Shader",
            shaderDescription,
            value = value.label,
            choices = ShaderPreset.entries.map(ShaderPreset::label),
        ) { chosen -> onValueChange(ShaderPreset.fromLabel(chosen)) }
        return
    }

    var showDialog by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp, 4.dp)
            .clip(AppShapes.large)
            .clickable { showDialog = true },
        shape = AppShapes.large,
        color = colors.surfaceColorAtElevation(6.dp),
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text("Upscaling Shader", style = MaterialTheme.typography.bodyLarge)
                Text(shaderDescription, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
                Text(
                    value.label,
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant
            )
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("Upscaling Shader") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    ShaderPreset.entries.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.medium)
                                .clickable {
                                    onValueChange(preset)
                                    showDialog = false
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RadioButton(
                                selected = preset == value,
                                onClick = {
                                    onValueChange(preset)
                                    showDialog = false
                                }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(preset.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    preset.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}
