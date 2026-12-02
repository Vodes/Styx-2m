package moe.styx.styx2m.player

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.findActivity

@Composable
actual fun HandlePlayerInsets() {
    val context = LocalContext.current
    val view = LocalView.current
    val window = context.findActivity()?.window
    val controller = remember(window, view) { window?.let { WindowCompat.getInsetsController(window, view) } }

    LaunchedEffect(window, controller) {
        window?.let {
            Log.d { "Hiding nav-bar and insets" }
            WindowCompat.setDecorFitsSystemWindows(it, false)
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(window, controller) {
        onDispose {
            Log.d { "Restoring nav-bar and insets" }
            window?.let {
                WindowCompat.setDecorFitsSystemWindows(it, false)
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

@Composable
actual fun HidePlayerSheetSystemBars() {
    val view = LocalView.current
    val dialogWindow = remember(view) {
        generateSequence(view.parent) { it.parent }
            .filterIsInstance<DialogWindowProvider>()
            .firstOrNull()
            ?.window
    }
    val hideBars = remember(dialogWindow) {
        {
            dialogWindow?.let { window ->
                val lp = window.attributes
                lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                window.attributes = lp
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            Unit
        }
    }
    LaunchedEffect(dialogWindow) {
        hideBars()
    }
    DisposableEffect(view, dialogWindow) {
        view.post(hideBars)
        onDispose { }
    }
}

@Composable
actual fun playerOverlayWindowInsets(): WindowInsets = WindowInsets.displayCutout
