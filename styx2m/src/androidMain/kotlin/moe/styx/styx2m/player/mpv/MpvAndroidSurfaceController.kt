package moe.styx.styx2m.player.mpv

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.FrameLayout
import com.edde746.mpv.MpvPlaceholderSurface
import com.edde746.mpv.MpvPlayer
import com.edde746.mpv.VideoRectPolicy
import moe.styx.common.util.Log
import moe.styx.styx2m.player.GlRenderResolutionMode
import moe.styx.styx2m.player.VideoAspectMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Owns Android SurfaceViews, placeholder fallback surface, surface-generation handoffs,
 * and `vo=mediacodec` video-rect layout.
 */
internal class MpvAndroidSurfaceController(
    private val operationQueue: MpvOperationQueue,
    private val isDisposing: () -> Boolean,
    private val currentPlayer: () -> MpvPlayer?,
    private val isPlaneActive: () -> Boolean,
    private val isPlaneRequested: () -> Boolean,
    private val isPaused: () -> Boolean = { false },
    private val onVideoSurfaceChanged: (Surface?) -> Unit = {},
    private val onOsdSurfaceReady: () -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var placeholder: MpvPlaceholderSurface? = null
    private var dualSurfaceEnabled = false

    private var surfaceContainer: FrameLayout? = null
    private var videoSurfaceView: SurfaceView? = null
    private var osdSurfaceView: SurfaceView? = null

    @Volatile
    private var pendingVideoSurface: Surface? = null

    @Volatile
    private var pendingOsdSurface: Surface? = null

    @Volatile
    private var attachedVideoSurface: Surface? = null

    @Volatile
    private var attachedOsdSurface: Surface? = null

    @Volatile
    private var videoGeneration = 0L

    @Volatile
    private var osdGeneration = 0L

    @Volatile
    private var attachedVideoGeneration = -1L

    @Volatile
    private var attachedOsdGeneration = -1L

    @Volatile
    private var lastSurfaceWidth = 0

    @Volatile
    private var lastSurfaceHeight = 0

    // Accessed only on operationQueue.
    private var lastAppliedSurfaceSize: String? = null

    val currentSurfaceSize: Pair<Int, Int>?
        get() = if (lastSurfaceWidth > 0 && lastSurfaceHeight > 0) lastSurfaceWidth to lastSurfaceHeight else null

    fun hasValidRealVideoSurface(): Boolean = pendingVideoSurface?.isValid == true

    fun hasValidOsdSurface(): Boolean = pendingOsdSurface?.isValid == true

    @Volatile
    private var videoDisplayWidth = 0

    @Volatile
    private var videoDisplayHeight = 0

    @Volatile
    private var containerWidth = 0

    @Volatile
    private var containerHeight = 0

    @Volatile
    private var displayPhysicalSize: Pair<Int, Int>? = null

    @Volatile
    private var displayLogicalSize: Pair<Int, Int>? = null

    @Volatile
    private var glRenderResolutionMode: GlRenderResolutionMode = GlRenderResolutionMode.readCurrent()

    @Volatile
    private var shadersActive = false

    // Accessed on the main thread when applying SurfaceHolder.setFixedSize / setSizeFromLayout.
    @Volatile
    private var fixedSurfaceSize: Pair<Int, Int>? = null

    @Volatile
    private var aspectMode: VideoAspectMode = VideoAspectMode.FIT
    private val lastPublishedVideoRect = AtomicReference<VideoRectPolicy.Rect?>(null)

    private inner class MpvSurfaceContainer(context: Context) : FrameLayout(context) {
        private val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            if (isDisposing()) return@OnGlobalLayoutListener
            val videoView = videoSurfaceView ?: return@OnGlobalLayoutListener
            if (dualSurfaceEnabled && isPlaneRequested() && isPlaneActive()) {
                publishCurrentVideoRect()
            } else {
                syncFixedGlSurfaceSizeOnMain()
                val effective = fixedSurfaceSize ?: (videoView.width to videoView.height)
                if (effective.first > 0 && effective.second > 0 &&
                    (effective.first != lastSurfaceWidth || effective.second != lastSurfaceHeight)
                ) {
                    rememberSurfaceSize(effective.first, effective.second)
                    scheduleSurfaceSizeSync("globalLayout", force = false)
                }
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            viewTreeObserver.addOnGlobalLayoutListener(globalLayoutListener)
        }

        override fun onDetachedFromWindow() {
            if (viewTreeObserver.isAlive) {
                viewTreeObserver.removeOnGlobalLayoutListener(globalLayoutListener)
            }
            super.onDetachedFromWindow()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val videoView = videoSurfaceView ?: return
            val planeSize = computePlaneVideoSize(measuredWidth, measuredHeight) ?: return
            videoView.measure(
                MeasureSpec.makeMeasureSpec(planeSize.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(planeSize.height, MeasureSpec.EXACTLY)
            )
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val width = right - left
            val height = bottom - top
            if (width > 0 && height > 0) {
                containerWidth = width
                containerHeight = height
            }
            val videoView = videoSurfaceView
            val osdView = osdSurfaceView

            if (osdView != null && osdView.visibility != View.GONE) {
                osdView.layout(0, 0, width, height)
            }

            if (videoView != null && videoView.visibility != View.GONE) {
                val planeSize = computePlaneVideoSize(width, height)
                if (planeSize != null) {
                    val childLeft = (width - planeSize.width) / 2
                    val childTop = (height - planeSize.height) / 2
                    videoView.layout(childLeft, childTop, childLeft + planeSize.width, childTop + planeSize.height)
                    if (changed || lastPublishedVideoRect.get() == null) {
                        post { publishCurrentVideoRect(force = changed) }
                    }
                } else {
                    videoView.layout(0, 0, width, height)
                    syncFixedGlSurfaceSizeOnMain()
                    val effective = fixedSurfaceSize ?: (width to height)
                    if (effective.first > 0 && effective.second > 0 &&
                        (changed || effective.first != lastSurfaceWidth || effective.second != lastSurfaceHeight)
                    ) {
                        rememberSurfaceSize(effective.first, effective.second)
                        post { scheduleSurfaceSizeSync("onLayout", force = changed) }
                    }
                }
            }
        }
    }

    fun createSurfaceContainer(context: Context, dualSurface: Boolean): FrameLayout {
        dualSurfaceEnabled = dualSurface
        return MpvSurfaceContainer(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
            clipChildren = true

            val videoView = SurfaceView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setZOrderOnTop(false)
                setZOrderMediaOverlay(false)
                holder.addCallback(videoSurfaceCallback)
            }
            addView(videoView)
            videoSurfaceView = videoView

            if (dualSurface) {
                val osdView = SurfaceView(context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    holder.setFormat(PixelFormat.TRANSLUCENT)
                    setZOrderOnTop(false)
                    setZOrderMediaOverlay(true)
                    holder.addCallback(osdSurfaceCallback)
                }
                addView(osdView)
                osdSurfaceView = osdView
            }

            surfaceContainer = this
        }
    }

    fun updateVideoDisplayWidth(width: Int) {
        val clamped = width.coerceAtLeast(0)
        if (videoDisplayWidth == clamped) return
        videoDisplayWidth = clamped
        requestPlaneLayout(forceRectPublish = true)
        postOnMain { syncFixedGlSurfaceSizeOnMain() }
    }

    fun updateVideoDisplayHeight(height: Int) {
        val clamped = height.coerceAtLeast(0)
        if (videoDisplayHeight == clamped) return
        videoDisplayHeight = clamped
        requestPlaneLayout(forceRectPublish = true)
        postOnMain { syncFixedGlSurfaceSizeOnMain() }
    }

    fun updateDisplaySizes(physical: Pair<Int, Int>?, logical: Pair<Int, Int>?) {
        if (displayPhysicalSize == physical && displayLogicalSize == logical) return
        displayPhysicalSize = physical
        displayLogicalSize = logical
        postOnMain { syncFixedGlSurfaceSizeOnMain() }
    }

    fun updateShadersActive(active: Boolean) {
        if (shadersActive == active) return
        shadersActive = active
        postOnMain { syncFixedGlSurfaceSizeOnMain() }
    }

    fun updateAspectMode(mode: VideoAspectMode) {
        if (aspectMode == mode) return
        aspectMode = mode
        requestPlaneLayout(forceRectPublish = true)
    }

    fun prepareForRenderer(onPlane: Boolean) {
        postOnMain {
            if (isDisposing()) return@postOnMain
            if (onPlane) {
                osdSurfaceView?.visibility = View.VISIBLE
                syncFixedGlSurfaceSizeOnMain()
            }
            videoSurfaceView?.requestLayout()
            surfaceContainer?.requestLayout()
        }
    }

    fun applyRendererViews(onPlane: Boolean) {
        postOnMain {
            if (isDisposing()) return@postOnMain
            osdSurfaceView?.visibility = if (onPlane) View.VISIBLE else View.GONE
            if (onPlane) {
                lastPublishedVideoRect.set(null)
            }
            syncFixedGlSurfaceSizeOnMain()
            videoSurfaceView?.requestLayout()
            surfaceContainer?.requestLayout()
            if (!onPlane) {
                val container = surfaceContainer
                val fallbackW = container?.width?.takeIf { it > 0 } ?: videoSurfaceView?.width ?: 0
                val fallbackH = container?.height?.takeIf { it > 0 } ?: videoSurfaceView?.height ?: 0
                val effective = fixedSurfaceSize ?: (fallbackW to fallbackH)
                if (effective.first > 0 && effective.second > 0) {
                    rememberSurfaceSize(effective.first, effective.second)
                    scheduleSurfaceSizeSync("rendererViews", force = true)
                }
            }
        }
    }

    fun applySurfaceSizeLocked(mpv: MpvPlayer, force: Boolean = false) {
        if (isDisposing()) return
        val width = lastSurfaceWidth
        val height = lastSurfaceHeight
        if (width <= 0 || height <= 0) return
        val sizeStr = "${width}x$height"
        val sizeChanged = sizeStr != lastAppliedSurfaceSize
        if (!force && !sizeChanged) return
        lastAppliedSurfaceSize = sizeStr
        runCatching { mpv.setProperty("android-surface-size", sizeStr) }
        if ((sizeChanged || force) && !isPlaneActive() && isPaused()) {
            schedulePausedGlRedraw()
        }
    }

    fun attachCurrentSurfacesLocked(mpv: MpvPlayer, targetRenderer: String? = null) {
        val fallbackSurface = placeholder?.surface ?: return
        val realVideo = pendingVideoSurface?.takeIf { it.isValid }
        val videoSurface = realVideo ?: fallbackSurface
        val targetVideoGen = if (realVideo != null) videoGeneration else 0L

        val desiredPlane = dualSurfaceEnabled &&
            (targetRenderer == "mediacodec" || (targetRenderer == null && isPlaneActive()))
        val osdSurface = if (desiredPlane && realVideo != null) pendingOsdSurface?.takeIf { it.isValid } else null
        val targetOsdGen = if (osdSurface != null) osdGeneration else 0L

        val needsAttach = targetRenderer != null ||
            videoSurface !== attachedVideoSurface ||
            osdSurface !== attachedOsdSurface ||
            targetVideoGen != attachedVideoGeneration ||
            targetOsdGen != attachedOsdGeneration

        if (!needsAttach) return

        val effectiveRenderer = targetRenderer?.takeIf {
            videoSurface === attachedVideoSurface && targetVideoGen == attachedVideoGeneration
        }
        val needsVideoSwapBeforeVoChange = targetRenderer != null && effectiveRenderer == null
        if (needsVideoSwapBeforeVoChange) {
            mpv.attachSurfaces(videoSurface, osdSurface, targetVideoGen, targetOsdGen, null)
            mpv.attachSurfaces(videoSurface, osdSurface, targetVideoGen, targetOsdGen, targetRenderer)
        } else {
            mpv.attachSurfaces(videoSurface, osdSurface, targetVideoGen, targetOsdGen, effectiveRenderer)
        }

        attachedVideoSurface = videoSurface
        attachedOsdSurface = osdSurface
        attachedVideoGeneration = targetVideoGen
        attachedOsdGeneration = targetOsdGen

        if (!desiredPlane && realVideo != null) {
            applySurfaceSizeLocked(mpv, force = true)
        }
        if (desiredPlane && realVideo != null) {
            requestPlaneLayout(forceRectPublish = true)
        }
    }

    fun detachViews(): MpvPlaceholderSurface? {
        mainHandler.removeCallbacks(pausedRedrawAddRunnable)
        mainHandler.removeCallbacks(pausedRedrawRemoveRunnable)
        videoSurfaceView?.holder?.removeCallback(videoSurfaceCallback)
        osdSurfaceView?.holder?.removeCallback(osdSurfaceCallback)
        videoSurfaceView = null
        osdSurfaceView = null
        surfaceContainer = null
        fixedSurfaceSize = null
        containerWidth = 0
        containerHeight = 0
        pendingVideoSurface = null
        pendingOsdSurface = null
        attachedVideoSurface = null
        attachedOsdSurface = null
        return placeholder.also { placeholder = null }
    }

    // On displays whose Android UI is scaled below the physical panel resolution (e.g. 4K Android TV
    // with a 1080p UI, or FHD+ override on a QHD+ screen), SurfaceView inherits the logical window size
    // unless given a fixed buffer size. Scaling by physical / maxLogical preserves aspect ratio and
    // avoids supersampling split-screen or PiP windows on native-resolution tablets and phones.
    private fun desiredFixedGlSize(containerW: Int, containerH: Int): Pair<Int, Int>? {
        if (isDisposing() || (dualSurfaceEnabled && (isPlaneRequested() || isPlaneActive()))) return null
        if (containerW <= 0 || containerH <= 0) return null
        val (dispW, dispH) = displayPhysicalSize ?: return null
        val (logicalW, logicalH) = displayLogicalSize ?: (containerW to containerH)
        val physLong = maxOf(dispW, dispH)
        val physShort = minOf(dispW, dispH)
        val logLong = maxOf(logicalW, logicalH)
        val logShort = minOf(logicalW, logicalH)
        if (logLong <= 0 || logShort <= 0) return null
        if (physLong <= logLong && physShort <= logShort) return null

        val landscape = containerW >= containerH
        val maxW = if (landscape) physLong else physShort
        val maxH = if (landscape) physShort else physLong
        val scaleX = (if (landscape) physLong.toDouble() / logLong else physShort.toDouble() / logShort).coerceAtLeast(1.0)
        val scaleY = (if (landscape) physShort.toDouble() / logShort else physLong.toDouble() / logLong).coerceAtLeast(1.0)
        val targetW = (containerW * scaleX).roundToInt().coerceAtMost(maxW)
        val targetH = (containerH * scaleY).roundToInt().coerceAtMost(maxH)
        if (targetW <= containerW && targetH <= containerH) return null

        return when (glRenderResolutionMode) {
            GlRenderResolutionMode.WINDOW -> null

            GlRenderResolutionMode.DISPLAY -> targetW to targetH

            GlRenderResolutionMode.AUTO ->
                if (shadersActive || videoDisplayWidth > containerW || videoDisplayHeight > containerH) {
                    targetW to targetH
                } else {
                    null
                }
        }
    }

    private fun syncFixedGlSurfaceSizeOnMain() {
        if (isDisposing()) return
        val videoView = videoSurfaceView ?: return
        val w = containerWidth.takeIf { it > 0 } ?: surfaceContainer?.width?.takeIf { it > 0 } ?: videoView.width
        val h = containerHeight.takeIf { it > 0 } ?: surfaceContainer?.height?.takeIf { it > 0 } ?: videoView.height
        val target = desiredFixedGlSize(w, h)
        if (target == fixedSurfaceSize) return
        fixedSurfaceSize = target
        if (target != null) {
            videoView.holder.setFixedSize(target.first, target.second)
        } else {
            videoView.holder.setSizeFromLayout()
        }
    }

    private fun computePlaneVideoSize(containerWidth: Int, containerHeight: Int): VideoRectPolicy.Size? {
        if (!dualSurfaceEnabled || isDisposing() || !isPlaneRequested() || !isPlaneActive()) return null
        if (containerWidth <= 0 || containerHeight <= 0) return null
        return when (aspectMode) {
            VideoAspectMode.STRETCH -> VideoRectPolicy.Size(containerWidth, containerHeight)

            VideoAspectMode.FILL -> VideoRectPolicy.sizeFor(
                containerWidth = containerWidth,
                containerHeight = containerHeight,
                videoWidth = videoDisplayWidth,
                videoHeight = videoDisplayHeight,
                panscan = 1.0f
            )

            VideoAspectMode.FIT -> VideoRectPolicy.sizeFor(
                containerWidth = containerWidth,
                containerHeight = containerHeight,
                videoWidth = videoDisplayWidth,
                videoHeight = videoDisplayHeight,
                panscan = 0.0f
            )
        }
    }

    private fun requestPlaneLayout(forceRectPublish: Boolean = false) {
        if (!dualSurfaceEnabled || isDisposing()) return
        postOnMain {
            if (isDisposing() || !isPlaneRequested() || !isPlaneActive()) return@postOnMain
            if (forceRectPublish) lastPublishedVideoRect.set(null)
            val container = surfaceContainer ?: return@postOnMain
            videoSurfaceView?.requestLayout()
            container.requestLayout()
        }
    }

    private fun publishCurrentVideoRect(force: Boolean = false) {
        if (!dualSurfaceEnabled || isDisposing() || !isPlaneRequested() || !isPlaneActive()) return
        if (force) lastPublishedVideoRect.set(null)
        val container = surfaceContainer ?: return
        val videoView = videoSurfaceView ?: return
        val osdView = osdSurfaceView ?: return
        if (container.isLayoutRequested || videoView.isLayoutRequested || osdView.isLayoutRequested) return

        val rect = VideoRectPolicy.rectFor(
            viewportWidth = osdView.width,
            viewportHeight = osdView.height,
            left = videoView.left - osdView.left,
            top = videoView.top - osdView.top,
            right = videoView.right - osdView.left,
            bottom = videoView.bottom - osdView.top
        ) ?: return

        if (lastPublishedVideoRect.getAndSet(rect) == rect) return
        operationQueue.launch("videoRect") {
            if (!isPlaneActive() || isDisposing()) return@launch
            currentPlayer()?.setProperty("vo-mediacodec-video-rect", rect.propertyValue())
        }
    }

    private val videoSurfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            val validSurface = holder.surface.takeIf { it.isValid }
            pendingVideoSurface = validSurface
            videoGeneration += 1L
            onVideoSurfaceChanged(validSurface)
            scheduleSurfaceSync("videoSurfaceCreated")
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            rememberSurfaceSize(width, height)
            if (dualSurfaceEnabled && isPlaneActive() && isPlaneRequested()) {
                postOnMain { publishCurrentVideoRect(force = true) }
            }
            if (width > 0 && height > 0) {
                scheduleSurfaceSizeSync("surfaceChanged", force = true)
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            pendingVideoSurface = null
            onVideoSurfaceChanged(null)
            handoffDestroyedSurface("videoSurfaceDestroyed")
        }
    }

    private val osdSurfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            pendingOsdSurface = holder.surface.takeIf { it.isValid }
            osdGeneration += 1L
            scheduleSurfaceSync("osdSurfaceCreated")
            onOsdSurfaceReady()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            postOnMain { publishCurrentVideoRect(force = true) }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            pendingOsdSurface = null
            if (attachedOsdSurface == null && !isPlaneActive() && !isPlaneRequested()) return
            handoffDestroyedSurface("osdSurfaceDestroyed")
        }
    }

    private fun rememberSurfaceSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        lastSurfaceWidth = width
        lastSurfaceHeight = height
    }

    private fun scheduleSurfaceSizeSync(reason: String, force: Boolean) {
        if (isDisposing()) return
        operationQueue.launch(reason) {
            val mpv = currentPlayer() ?: return@launch
            applySurfaceSizeLocked(mpv, force = force)
        }
    }

    private fun scheduleSurfaceSync(reason: String) {
        if (isDisposing()) return
        operationQueue.launch(reason) {
            val mpv = currentPlayer() ?: return@launch
            attachCurrentSurfacesLocked(mpv)
        }
    }

    private fun handoffDestroyedSurface(reason: String) {
        if (isDisposing() || currentPlayer() == null) return
        val latch = CountDownLatch(1)
        operationQueue.launch(reason, timeoutMs = SURFACE_HANDOFF_TIMEOUT_MS) {
            try {
                val mpv = currentPlayer() ?: return@launch
                attachCurrentSurfacesLocked(mpv)
            } finally {
                latch.countDown()
            }
        }
        val completed = runCatching {
            latch.await(SURFACE_HANDOFF_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.getOrDefault(false)
        if (!completed) {
            Log.w("MPV") { "Timed out waiting for $reason handoff" }
        }
    }

    // Adreno/Android EGL may render the first paused swap after ANativeWindow_setBuffersGeometry
    // into an already-dequeued buffer of the previous orientation; trigger follow-up redraws so
    // EGL dequeues and presents a buffer at the new geometry without seeking or re-decoding.
    private val pausedRedrawRemoveRunnable = Runnable {
        if (isDisposing()) return@Runnable
        operationQueue.launch("pausedResizeRedrawCleanup") {
            val mpv = currentPlayer() ?: return@launch
            if (isDisposing()) return@launch
            runCatching { mpv.command("osd-overlay", PAUSED_REDRAW_OVERLAY_ID, "none", "") }
        }
    }

    private val pausedRedrawAddRunnable = Runnable {
        if (isDisposing() || isPlaneActive() || !isPaused()) return@Runnable
        operationQueue.launch("pausedResizeRedraw") {
            val mpv = currentPlayer() ?: return@launch
            if (isDisposing() || isPlaneActive() || !isPaused()) return@launch
            runCatching { mpv.command("osd-overlay", PAUSED_REDRAW_OVERLAY_ID, "ass-events", "") }
            mainHandler.removeCallbacks(pausedRedrawRemoveRunnable)
            mainHandler.postDelayed(pausedRedrawRemoveRunnable, PAUSED_REDRAW_CLEANUP_DELAY_MS)
        }
    }

    private fun schedulePausedGlRedraw() {
        mainHandler.removeCallbacks(pausedRedrawAddRunnable)
        mainHandler.postDelayed(pausedRedrawAddRunnable, PAUSED_REDRAW_DELAY_MS)
    }

    private fun postOnMain(block: () -> Unit) {
        mainHandler.post(block)
    }

    private companion object {
        const val SURFACE_HANDOFF_TIMEOUT_MS = 2_000L
        const val PAUSED_REDRAW_DELAY_MS = 40L
        const val PAUSED_REDRAW_CLEANUP_DELAY_MS = 50L
        const val PAUSED_REDRAW_OVERLAY_ID = "99"
    }
}
