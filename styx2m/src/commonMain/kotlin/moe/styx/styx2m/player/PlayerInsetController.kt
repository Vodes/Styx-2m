package moe.styx.styx2m.player

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable

@Composable
expect fun HandlePlayerInsets()

@Composable
expect fun HidePlayerSheetSystemBars()

@Composable
expect fun playerOverlayWindowInsets(): WindowInsets
