import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.ComposeUIViewController
import moe.styx.styx2m.App
import moe.styx.styx2m.setupIosApp
import platform.UIKit.UIViewController

@Suppress("ktlint:standard:function-naming")
fun MainViewController(): UIViewController {
    setupIosApp()
    return ComposeUIViewController {
        val baseDensity = LocalDensity.current
        val newDensity = Density(baseDensity.density * 0.975F, baseDensity.fontScale * 0.99F)
        CompositionLocalProvider(
            LocalDensity provides newDensity
        ) {
            App()
        }
    }
}
