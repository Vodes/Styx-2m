package moe.styx.styx2m.player

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable

@Composable
actual fun HandlePlayerInsets() {
    // NO-OP
}

@Composable
actual fun HidePlayerSheetSystemBars() {
    // NO-OP
}

@Composable
actual fun playerOverlayWindowInsets(): WindowInsets = WindowInsets.safeDrawing
