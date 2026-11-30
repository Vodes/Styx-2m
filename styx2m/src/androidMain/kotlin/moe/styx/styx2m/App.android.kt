package moe.styx.styx2m

import Styx2m.styx2m.BuildConfig
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import com.russhwolf.settings.set
import moe.styx.common.compose.AppConfig
import moe.styx.common.compose.AppContextImpl
import moe.styx.common.compose.AppContextImpl.appConfig
import moe.styx.common.compose.settings
import moe.styx.common.http.getHttpClient
import moe.styx.common.util.Log
import moe.styx.common.util.launchThreaded
import moe.styx.styx2m.views.settings.cleanupDownloadedUpdates

private val deviceAppConfig: AppConfig by lazy { fetchDeviceAppConfig(AppContextImpl.get()) }

class AndroidApp : Application() {
    companion object {
        lateinit var INSTANCE: AndroidApp
    }

    override fun onCreate() {
        super.onCreate()
        INSTANCE = this
        AppContextImpl.setUp(this)
        launchThreaded {
            cleanupDownloadedUpdates()
        }
    }
}

class AppActivity : ComponentActivity() {
    private var syncedInitialWindowFlags = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        enableEdgeToEdge()
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        getHttpClient("${BuildConfig.APP_NAME} (Android${if (isTv) "-TV" else ""}) - ${BuildConfig.APP_VERSION}", enableZstd = !isTv)
        settings["is-tv"] = isTv
        appConfig = { deviceAppConfig }
        Log.debugEnabled = true
        setContent {
            App()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !syncedInitialWindowFlags) {
            syncedInitialWindowFlags = true
            // ColorOS 17 withholds live OnBackAnimationCallback progress (sending 0.0)
            // until the attached window commits a LayoutParams/flags relayout.
            window.decorView.post {
                val hadKeepScreenOn = (window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
                if (!hadKeepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }
}

fun fetchDeviceAppConfig(context: Context?): AppConfig {
    val ensuredContext = context ?: AppContextImpl.get()
    return AppConfig(
        BuildConfig.APP_SECRET,
        BuildConfig.APP_VERSION,
        BuildConfig.BASE_URL,
        BuildConfig.IMAGE_URL,
        BuildConfig.DEBUG_TOKEN,
        ensuredContext.cacheDir.path,
        ensuredContext.filesDir.path,
        BuildConfig.VERSION_CHECK_URL,
        BuildConfig.SITE,
        BuildConfig.SITE_URL
    )
}
