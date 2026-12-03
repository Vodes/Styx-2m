package moe.styx.styx2m.components.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme
import moe.styx.styx2m.player.PlayerDiagnostics

private data class DiagnosticSection(
    val title: String,
    val icon: ImageVector,
    val rows: List<Pair<String, String>>
)

private val OverlayBgColor = Color(0xFF0A0D10).copy(alpha = 0.84f)
private val OverlayBorderStroke = BorderStroke(1.dp, darkScheme.outlineVariant.copy(alpha = 0.34f))
private val OverlayEmptyStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 11.sp,
    color = Color.White.copy(alpha = 0.72f)
)
private val SectionTitleStyle = TextStyle(
    fontSize = 11.sp,
    fontWeight = FontWeight.SemiBold,
    color = Color.White.copy(alpha = 0.94f)
)
private val RowLabelSpanStyle = SpanStyle(color = Color.White.copy(alpha = 0.62f))
private val RowValueSpanStyle = SpanStyle(color = Color.White.copy(alpha = 0.92f))
private val RowTextStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 10.sp,
    lineHeight = 13.5.sp,
    fontFeatureSettings = "tnum"
)

@Composable
fun PlayerPerformanceOverlay(
    diagnostics: PlayerDiagnostics?,
    modifier: Modifier = Modifier
) {
    val sections = remember(diagnostics) {
        buildList {
            diagnostics?.video?.takeIf { it.hasData() }?.let { v ->
                add(
                    DiagnosticSection(
                        title = "Video",
                        icon = Icons.Default.Videocam,
                        rows = listOfNotNull(
                            v.codec?.let { "Codec" to it },
                            v.resolution?.let { "Resolution" to it },
                            v.fps?.let { "FPS" to it },
                            v.bitrate?.let { "Bitrate" to it },
                            v.decoder?.let { "Decoder" to it },
                            v.vo?.let { "VO" to it },
                            v.aspect?.let { "Aspect" to it }
                        )
                    )
                )
            }
            diagnostics?.audio?.takeIf { it.hasData() }?.let { a ->
                add(
                    DiagnosticSection(
                        title = "Audio",
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        rows = listOfNotNull(
                            a.codec?.let { "Codec" to it },
                            a.sampleRate?.let { "Sample Rate" to it },
                            a.channels?.let { "Channels" to it },
                            a.bitrate?.let { "Bitrate" to it }
                        )
                    )
                )
            }
            diagnostics?.color?.takeIf { it.hasData() }?.let { c ->
                add(
                    DiagnosticSection(
                        title = "Color",
                        icon = Icons.Default.Palette,
                        rows = listOfNotNull(
                            c.pixelFormat?.let { "Pixel Fmt" to it },
                            c.format?.let { "Format" to it },
                            c.matrix?.let { "Matrix" to it },
                            c.primaries?.let { "Primaries" to it },
                            c.transfer?.let { "Transfer" to it }
                        )
                    )
                )
            }
            diagnostics?.performance?.takeIf { it.hasData() }?.let { p ->
                add(
                    DiagnosticSection(
                        title = "Performance",
                        icon = Icons.Default.Speed,
                        rows = listOfNotNull(
                            p.renderFps?.let { "Render FPS" to it },
                            p.displayFps?.let { "Display FPS" to it },
                            p.avSync?.let { "A/V Sync" to it },
                            p.droppedFrames?.let { "Dropped" to it }
                        )
                    )
                )
            }
            diagnostics?.render?.takeIf { it.hasData() }?.let { r ->
                add(
                    DiagnosticSection(
                        title = "Render",
                        icon = Icons.Default.AutoFixHigh,
                        rows = listOfNotNull(
                            r.surface?.let { "Surface" to it },
                            r.videoOutput?.let { "Output" to it },
                            r.display?.let { "Display" to it },
                            r.deband?.let { "Deband" to it },
                            r.shader?.let { "Shader" to it }
                        )
                    )
                )
            }
            diagnostics?.hdr?.takeIf { it.hasData() }?.let { h ->
                add(
                    DiagnosticSection(
                        title = "HDR",
                        icon = Icons.Default.HdrOn,
                        rows = listOfNotNull(
                            h.maxLuma?.let { "Max Luma" to it },
                            h.minLuma?.let { "Min Luma" to it },
                            h.maxCll?.let { "MaxCLL" to it },
                            h.maxFall?.let { "MaxFALL" to it }
                        )
                    )
                )
            }
            diagnostics?.buffer?.takeIf { it.hasData() }?.let { b ->
                add(
                    DiagnosticSection(
                        title = "Buffer",
                        icon = Icons.Default.Memory,
                        rows = listOfNotNull(
                            b.duration?.let { "Duration" to it },
                            b.cacheUsed?.let { "Cache Used" to it },
                            b.cacheLimit?.let { "Cache Limit" to it },
                            b.speed?.let { "Speed" to it }
                        )
                    )
                )
            }
            diagnostics?.app?.takeIf { it.hasData() }?.let { app ->
                add(
                    DiagnosticSection(
                        title = "App",
                        icon = Icons.Default.Apps,
                        rows = listOfNotNull(
                            app.player?.let { "Player" to it },
                            app.source?.let { "Source" to it },
                            app.memory?.let { "Memory" to it }
                        )
                    )
                )
            }
        }
    }

    BoxWithConstraints(modifier = modifier) {
        val columnCount = when {
            maxWidth >= 600.dp -> 4
            maxWidth >= 430.dp -> 3
            else -> 2
        }
        val maxCardWidth = when (columnCount) {
            4 -> 660.dp
            3 -> 490.dp
            else -> 340.dp
        }

        // Plain Box (not Material3 Surface) so pointer events pass straight through to
        // controls and gestures underneath.
        Box(
            modifier = Modifier
                .widthIn(min = 220.dp, max = maxCardWidth)
                .clip(AppShapes.large)
                .background(OverlayBgColor)
                .border(OverlayBorderStroke, AppShapes.large)
        ) {
            if (sections.isEmpty()) {
                Text(
                    text = "Collecting playback stats…",
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = OverlayEmptyStyle
                )
            } else {
                val chunked = remember(sections, columnCount) { sections.chunked(columnCount) }
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    chunked.forEach { rowSections ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            rowSections.forEach { section ->
                                DiagnosticSectionColumn(
                                    section = section,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(columnCount - rowSections.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticSectionColumn(
    section: DiagnosticSection,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = section.icon,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = darkScheme.primary.copy(alpha = 0.9f)
            )
            Text(
                text = section.title,
                style = SectionTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(1.dp))
        section.rows.forEach { (label, value) ->
            Text(
                text = buildAnnotatedString {
                    withStyle(RowLabelSpanStyle) {
                        append(label)
                        append(": ")
                    }
                    withStyle(RowValueSpanStyle) {
                        append(value)
                    }
                },
                style = RowTextStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
