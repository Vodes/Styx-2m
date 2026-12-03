package moe.styx.styx2m.player

import android.app.Activity
import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import com.russhwolf.settings.get
import moe.styx.common.compose.settings
import moe.styx.common.util.Log
import moe.styx.styx2m.misc.findActivity
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Votes the active video frame rate to the Android display compositor on API 30+
 * (deferring to the OS "Match content frame rate" policy on Android 12+) with a
 * resolution-preserving display mode fallback on older Android TV devices (API 28-30).
 */
internal class DisplayRefreshRateController(
    context: Context,
    private val onDisplayRefreshRateChanged: (Float) -> Unit = {},
    private val onDisplaySizeChanged: (physical: Pair<Int, Int>?, logical: Pair<Int, Int>?) -> Unit = { _, _ -> }
) {
    private val appContext = context.applicationContext
    private val activity: Activity? = context.findActivity()
    private val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isTv = settings["is-tv", false]

    @Volatile
    private var released = false

    @Volatile
    private var activeSurface: Surface? = null

    @Volatile
    private var videoFps: Float = 0f

    @Volatile
    private var isPlaying: Boolean = false

    @Volatile
    private var lastVotedFps: Float = -1f

    @Volatile
    private var originalModeId: Int? = null

    @Volatile
    private var modeSwitched: Boolean = false

    @Volatile
    var currentDisplayRefreshRate: Float = readCurrentDisplayRefreshRate()
        private set

    @Volatile
    var currentDisplayPhysicalSize: Pair<Int, Int>? = readCurrentDisplayPhysicalSize()
        private set

    @Volatile
    var currentDisplayLogicalSize: Pair<Int, Int>? = readCurrentDisplayLogicalSize()
        private set

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (released) return
            val targetDisplayId = resolveDisplay()?.displayId ?: Display.DEFAULT_DISPLAY
            if (displayId != targetDisplayId) return
            val previousPhysical = currentDisplayPhysicalSize
            val previousLogical = currentDisplayLogicalSize
            val updatedPhysical = readCurrentDisplayPhysicalSize()
            val updatedLogical = readCurrentDisplayLogicalSize()
            if (updatedPhysical != previousPhysical || updatedLogical != previousLogical) {
                currentDisplayPhysicalSize = updatedPhysical
                currentDisplayLogicalSize = updatedLogical
                onDisplaySizeChanged(updatedPhysical, updatedLogical)
            }
            val updatedRate = readCurrentDisplayRefreshRate()
            if (updatedRate > 0f && abs(updatedRate - currentDisplayRefreshRate) > 0.05f) {
                currentDisplayRefreshRate = updatedRate
                Log.d("RefreshRate") { "Display refresh rate changed to ${"%.2f".format(updatedRate)} Hz" }
                onDisplayRefreshRateChanged(updatedRate)
            }
        }
    }

    init {
        runCatching {
            displayManager?.registerDisplayListener(displayListener, mainHandler)
        }
    }

    fun attachSurface(surface: Surface?) {
        if (released) return
        val previous = activeSurface
        if (previous !== surface) {
            clearSurfaceVote(previous)
            activeSurface = surface
            lastVotedFps = -1f
        }
        syncVote()
    }

    fun updateVideoFrameRate(fps: Float) {
        if (released) return
        val sanitized = if (fps.isFinite() && fps in 10f..240f) fps else 0f
        if (abs(sanitized - videoFps) < 0.005f) return
        videoFps = sanitized
        syncVote()
    }

    fun updatePlaybackActive(playing: Boolean) {
        if (released || isPlaying == playing) return
        isPlaying = playing
        syncVote()
    }

    fun release() {
        if (released) return
        released = true
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        clearSurfaceVote(activeSurface)
        activeSurface = null
        lastVotedFps = -1f
        restoreLegacyDisplayMode()
    }

    private fun isEnabled(): Boolean = settings[MATCH_REFRESH_RATE_KEY, true]

    private fun syncVote() {
        if (released) return
        val enabled = isEnabled()
        val desiredFps = if (enabled && isPlaying && videoFps > 0f) videoFps else 0f

        val surface = activeSurface
        if (surface != null && surface.isValid) {
            if (abs(desiredFps - lastVotedFps) > 0.005f) {
                applySurfaceVote(surface, desiredFps)
                lastVotedFps = desiredFps
            }
        }

        // On Android 9-11 TV boxes where Surface.setFrameRate lacks CHANGE_FRAME_RATE_ALWAYS,
        // use preferredDisplayModeId while playback is active and restore on exit.
        if (isTv && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            if (desiredFps > 0f) {
                applyLegacyTvDisplayMode(desiredFps)
            } else if (!enabled) {
                restoreLegacyDisplayMode()
            }
        }
    }

    private fun applySurfaceVote(surface: Surface, fps: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            if (fps <= 0f) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    surface.clearFrameRate()
                } else {
                    surface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                }
                Log.d("RefreshRate") { "Cleared surface frame rate vote" }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                surface.setFrameRate(
                    fps,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ALWAYS
                )
                Log.d("RefreshRate") { "Voted surface frame rate ${"%.3f".format(fps)} fps (CHANGE_FRAME_RATE_ALWAYS)" }
            } else {
                surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                Log.d("RefreshRate") { "Voted surface frame rate ${"%.3f".format(fps)} fps (API 30)" }
            }
        }.onFailure {
            Log.w("RefreshRate") { "Failed to set surface frame rate ($fps): ${it.message}" }
        }
    }

    private fun clearSurfaceVote(surface: Surface?) {
        if (surface == null || !surface.isValid || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        applySurfaceVote(surface, 0f)
    }

    private fun applyLegacyTvDisplayMode(targetFps: Float) {
        val window = activity?.window ?: return
        val display = resolveDisplay() ?: return
        val currentMode = display.mode ?: return
        val sameResModes = display.supportedModes.filter {
            it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight
        }
        if (sameResModes.size <= 1) return

        val bestMode = pickBestDisplayMode(sameResModes, targetFps) ?: return
        if (bestMode.modeId == currentMode.modeId) return

        if (originalModeId == null) {
            originalModeId = currentMode.modeId
        }
        modeSwitched = true
        mainHandler.post {
            if (released) return@post
            runCatching {
                val lp = window.attributes
                if (lp.preferredDisplayModeId != bestMode.modeId) {
                    lp.preferredDisplayModeId = bestMode.modeId
                    window.attributes = lp
                    Log.d("RefreshRate") {
                        "Requested legacy TV mode ${bestMode.modeId} (${bestMode.refreshRate} Hz) for ${"%.3f".format(targetFps)} fps"
                    }
                }
            }
        }
    }

    private fun restoreLegacyDisplayMode() {
        if (!modeSwitched) return
        modeSwitched = false
        val restoreId = originalModeId ?: 0
        originalModeId = null
        val window = activity?.window ?: return
        mainHandler.post {
            runCatching {
                val lp = window.attributes
                lp.preferredDisplayModeId = restoreId
                window.attributes = lp
            }
        }
    }

    private fun pickBestDisplayMode(modes: List<Display.Mode>, targetFps: Float): Display.Mode? {
        // Prefer exact match, then integer multiple (e.g. 23.976 -> 47.95 / 119.88 / 120).
        val scored = modes.mapNotNull { mode ->
            val rate = mode.refreshRate
            if (rate <= 0f) return@mapNotNull null
            val ratio = rate / targetFps
            val nearestInt = ratio.roundToInt().coerceAtLeast(1)
            val relativeError = abs(rate - targetFps * nearestInt) / (targetFps * nearestInt)
            if (relativeError > 0.015f) return@mapNotNull null
            // Prefer lowest relative error, then prefer exact 1x match over higher multiples.
            val score = relativeError * 1000f + (nearestInt - 1) * 0.5f
            mode to score
        }
        return scored.minByOrNull { it.second }?.first
    }

    private fun resolveDisplay(): Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching { activity?.display }.getOrNull()
            ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
    } else {
        @Suppress("DEPRECATION")
        (appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
    }

    private fun readCurrentDisplayRefreshRate(): Float = resolveDisplay()?.mode?.refreshRate?.takeIf { it > 0f } ?: 0f

    private fun readCurrentDisplayPhysicalSize(): Pair<Int, Int>? = resolveDisplay()?.mode?.let { mode ->
        if (mode.physicalWidth > 0 && mode.physicalHeight > 0) mode.physicalWidth to mode.physicalHeight else null
    }

    private fun readCurrentDisplayLogicalSize(): Pair<Int, Int>? {
        val windowManager = activity?.windowManager
            ?: appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowManager != null) {
            val bounds = runCatching { windowManager.maximumWindowMetrics.bounds }.getOrNull()
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val point = Point()
        @Suppress("DEPRECATION")
        resolveDisplay()?.getRealSize(point)
        return if (point.x > 0 && point.y > 0) point.x to point.y else null
    }

    companion object {
        const val MATCH_REFRESH_RATE_KEY = "match-refresh-rate"
    }
}
