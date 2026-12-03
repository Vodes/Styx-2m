package moe.styx.styx2m.player.mpv

import com.edde746.mpv.GpuVoPolicy
import com.edde746.mpv.MediaCodecQuery
import com.edde746.mpv.MpvPlayer

/**
 * Routes per-file hardware/software decode, Dolby Vision decoder options, and
 * `vo=mediacodec` <-> GL video-output fallbacks using `com.edde746.mpv.GpuVoPolicy`.
 */
internal class MpvAndroidVideoRouter(
    private val operationQueue: MpvOperationQueue,
    private val surfaceController: MpvAndroidSurfaceController,
    private val isDisposing: () -> Boolean,
    private val currentPlayer: () -> MpvPlayer?,
    private val onTrackPreloaded: (MpvPlayer, PendingVideoTrackInfo?) -> Unit = { _, _ -> },
    private val onVoTransitioned: () -> Unit = {}
) {
    private lateinit var config: MpvSessionConfig
    private var initialGlVo = "gpu"
    private var currentGlVo = "gpu"
    private var hasTextureNorm16 = true
    private var cheapRenderTierApplied = false
    private var debandActiveForRenderTier = false
    private val cheapRenderRestore = LinkedHashMap<String, String>()
    private var currentDvOptions: GpuVoPolicy.DvDecoderOptions? = null
    private var lastWrittenDecoderOptions: String? = null

    private val gpuVoReasons = LinkedHashSet<String>()
    private val hwdecHoldReasons = LinkedHashSet<String>()

    @Volatile
    private var lastWrittenHwdec: String? = null

    @Volatile
    private var activeGpuVoTarget: String? = null

    @Volatile
    private var appliedGpuVoTarget: String? = null

    @Volatile
    private var currentVideoCodec: String? = null

    @Volatile
    private var pendingDvProfile: Int? = null

    @Volatile
    private var hwdecHeld = false

    @Volatile
    private var planarHwdecRequested = false

    @Volatile
    private var voTransitionInFlight = false

    val isPlaneActive: Boolean
        get() = ::config.isInitialized && config.usesMediaCodecVo && appliedGpuVoTarget == null

    val isPlaneRequested: Boolean
        get() = ::config.isInitialized && config.usesMediaCodecVo && activeGpuVoTarget == null

    fun configure(
        sessionConfig: MpvSessionConfig,
        initialState: InitialRenderState,
        hasTextureNorm16: Boolean
    ) {
        config = sessionConfig
        initialGlVo = initialState.initialGlVo
        currentGlVo = initialState.initialGlVo
        cheapRenderTierApplied = initialState.cheapRenderTierApplied
        lastWrittenDecoderOptions = initialState.initialDecoderOptions
        lastWrittenHwdec = sessionConfig.baseHwdec
        this.hasTextureNorm16 = hasTextureNorm16
    }

    fun setProcessingRequirementsLocked(
        mpv: MpvPlayer,
        debandActive: Boolean,
        shadersActive: Boolean,
        inPreloadedHook: Boolean = false
    ) {
        if (!::config.isInitialized) return
        // Only //!HOOK LUMA shaders require planar YUV (mediacodec-copy); deband runs zero-copy on RGB OES too.
        planarHwdecRequested = shadersActive
        val debandChanged = debandActiveForRenderTier != debandActive
        debandActiveForRenderTier = debandActive

        if (!config.usesMediaCodecVo) {
            syncHwdecLocked(mpv, target = currentGlVo)
            if (debandChanged && cheapRenderTierApplied) {
                syncCheapRenderDitherLocked(mpv)
            }
            return
        }

        val desired = synchronized(gpuVoReasons) {
            gpuVoReasons.setPresence(REASON_DEBAND, debandActive)
            gpuVoReasons.setPresence(GpuVoPolicy.REASON_SHADERS, shadersActive)
            GpuVoPolicy.targetFor(gpuVoReasons).also { activeGpuVoTarget = it }
        }

        if (inPreloadedHook) return

        if (desired != appliedGpuVoTarget) {
            surfaceController.prepareForRenderer(onPlane = desired == null)
            applyVoTransitionLocked(mpv, desired)
        } else {
            syncHwdecLocked(mpv, target = appliedGpuVoTarget)
            if (debandChanged && cheapRenderTierApplied) {
                syncCheapRenderDitherLocked(mpv)
            }
        }
    }

    fun onOsdSurfaceReady() {
        if (!::config.isInitialized || !config.usesMediaCodecVo || isDisposing()) return
        val target = synchronized(gpuVoReasons) { activeGpuVoTarget }
        if (target == null && appliedGpuVoTarget != null) {
            scheduleVoTransition(null)
        }
    }

    fun routePreloaded(mpv: MpvPlayer) {
        if (!::config.isInitialized) return
        val track = mpv.readPendingVideoTrack()
        currentVideoCodec = track?.codec
        pendingDvProfile = track?.doviProfile
        onTrackPreloaded(mpv, track)

        val needsSw = config.usesMediaCodecVo && GpuVoPolicy.needsSoftwareDecode(
            codec = track?.codec,
            codecProfile = track?.codecProfile,
            hardwareHigh10 = MediaCodecQuery.hardwareAvcHigh10,
            hardwareHevcMain10 = MediaCodecQuery.hardwareHevcMain10,
            hardwareAv1 = MediaCodecQuery.hardwareAv1
        )
        val p5Decoder = GpuVoPolicy.nativeDvDecoder(MediaCodecQuery.dvDecoderCandidates, 5) != null
        val needsDvReshape = GpuVoPolicy.needsDvReshaping(
            doviProfile = track?.doviProfile,
            conversionMode = "auto",
            nativeP5Decoder = p5Decoder,
            softwareDecode = needsSw || config.baseHwdec == "no"
        )
        currentDvOptions = if (config.baseHwdec != "no") {
            GpuVoPolicy.dvDecoderOptions(
                conversionMode = "auto",
                displaySupportsDv = config.displaySupportsDv,
                doviProfile = track?.doviProfile,
                nativeP5Decoder = p5Decoder
            )
        } else {
            null
        }

        synchronized(hwdecHoldReasons) {
            hwdecHoldReasons.remove(GpuVoPolicy.REASON_HW_DECODE_FAILURE)
            hwdecHoldReasons.setPresence(GpuVoPolicy.REASON_CODEC_SW_DECODE, needsSw)
            hwdecHoldReasons.setPresence(GpuVoPolicy.REASON_DV_RESHAPE, needsDvReshape)
        }

        if (config.usesMediaCodecVo) {
            val desiredTarget = synchronized(gpuVoReasons) {
                gpuVoReasons.remove(GpuVoPolicy.REASON_FORMAT_REJECTED)
                gpuVoReasons.remove(GpuVoPolicy.REASON_SW_DECODE)
                gpuVoReasons.setPresence(GpuVoPolicy.REASON_CODEC_SW_DECODE, needsSw)
                gpuVoReasons.setPresence(GpuVoPolicy.REASON_DV_RESHAPE, needsDvReshape)
                GpuVoPolicy.targetFor(gpuVoReasons).also { activeGpuVoTarget = it }
            }
            if (desiredTarget != appliedGpuVoTarget) {
                surfaceController.prepareForRenderer(onPlane = desiredTarget == null)
                applyVoTransitionLocked(mpv, desiredTarget)
            } else {
                syncHwdecLocked(mpv, target = desiredTarget)
                if (cheapRenderTierApplied) {
                    syncCheapRenderDitherLocked(mpv)
                }
            }
        } else {
            val desiredGlVo = if (needsDvReshape) "gpu-next" else initialGlVo
            syncHwdecLocked(mpv, target = desiredGlVo)
            if (cheapRenderTierApplied) {
                syncCheapRenderDitherLocked(mpv)
            }
            if (desiredGlVo != currentGlVo) {
                surfaceController.attachCurrentSurfacesLocked(mpv, targetRenderer = desiredGlVo)
                currentGlVo = desiredGlVo
                onVoTransitioned()
            }
        }
    }

    fun onHwdecCurrentChanged(hwdecCurrent: String) {
        if (!::config.isInitialized || voTransitionInFlight) return
        val hwdecFailureAdded = if (config.baseHwdec != "no" && hwdecCurrent == "no") {
            synchronized(hwdecHoldReasons) {
                hwdecHoldReasons.add(GpuVoPolicy.REASON_HW_DECODE_FAILURE)
            }
        } else {
            false
        }

        if (!config.usesMediaCodecVo) {
            val needsGlDvReshape = GpuVoPolicy.softwareDecodeNeedsDvReshaping(pendingDvProfile, "auto", hwdecCurrent) &&
                currentGlVo != "gpu-next"
            if ((hwdecFailureAdded || needsGlDvReshape) && !isDisposing()) {
                operationQueue.launch("glHwdecFallback") {
                    val mpv = currentPlayer() ?: return@launch
                    syncHwdecLocked(mpv, target = currentGlVo)
                    if (needsGlDvReshape && currentGlVo != "gpu-next") {
                        surfaceController.attachCurrentSurfacesLocked(mpv, targetRenderer = "gpu-next")
                        currentGlVo = "gpu-next"
                        onVoTransitioned()
                    }
                }
            }
            return
        }

        // Ignore our own intentional mediacodec-copy decode (including while waiting for OSD surface recreation).
        val intentionalCopy = hwdecCurrent == "mediacodec-copy" &&
            (planarHwdecRequested || lastWrittenHwdec == "mediacodec-copy")
        val swRender = !intentionalCopy && GpuVoPolicy.needsSoftwareRender(hwdecCurrent)
        val swDvReshape = GpuVoPolicy.softwareDecodeNeedsDvReshaping(pendingDvProfile, "auto", hwdecCurrent)
        var changed = false
        val target = synchronized(gpuVoReasons) {
            changed = gpuVoReasons.setPresence(GpuVoPolicy.REASON_SW_DECODE, swRender)
            if (swDvReshape && gpuVoReasons.add(GpuVoPolicy.REASON_DV_RESHAPE)) {
                changed = true
            }
            val next = GpuVoPolicy.targetFor(gpuVoReasons)
            if (next != activeGpuVoTarget) {
                activeGpuVoTarget = next
                changed = true
            }
            next
        }
        if (changed) {
            scheduleVoTransition(target)
        } else if (hwdecFailureAdded && !isDisposing()) {
            operationQueue.launch("hwdecHold") {
                currentPlayer()?.let { syncHwdecLocked(it, target = appliedGpuVoTarget) }
            }
        }
    }

    fun onVoFormatRejected() {
        if (!::config.isInitialized || !config.usesMediaCodecVo) return
        synchronized(hwdecHoldReasons) {
            hwdecHoldReasons.add(GpuVoPolicy.REASON_HW_DECODE_FAILURE)
        }
        val next = synchronized(gpuVoReasons) {
            if (!gpuVoReasons.add(GpuVoPolicy.REASON_FORMAT_REJECTED)) return
            GpuVoPolicy.targetFor(gpuVoReasons).also { activeGpuVoTarget = it }
        }
        scheduleVoTransition(next)
    }

    private fun resolveDesiredHwdec(target: String?): String {
        if (config.baseHwdec == "no") return "no"
        val shouldHold = synchronized(hwdecHoldReasons) { hwdecHoldReasons.isNotEmpty() }
        hwdecHeld = shouldHold
        if (shouldHold) return "no"
        return if (config.usesMediaCodecVo) {
            if (target != null && planarHwdecRequested) "mediacodec-copy" else "mediacodec"
        } else {
            if (planarHwdecRequested) "mediacodec-copy" else config.baseHwdec
        }
    }

    private fun syncHwdecLocked(mpv: MpvPlayer, target: String?) {
        if (config.baseHwdec == "no") return
        val desiredHwdec = resolveDesiredHwdec(target)
        if (desiredHwdec != lastWrittenHwdec) {
            lastWrittenHwdec = desiredHwdec
            runCatching { mpv.setProperty("hwdec", desiredHwdec) }
        }
        syncDecoderOptionsLocked(mpv)
    }

    private fun syncDeferredPlaneDecoderStateLocked(mpv: MpvPlayer) {
        if (config.baseHwdec == "no") return
        val shouldHold = synchronized(hwdecHoldReasons) { hwdecHoldReasons.isNotEmpty() }
        hwdecHeld = shouldHold
        // Leave software-decode hold before on_preloaded continues; keep mediacodec-copy until the plane swap runs.
        if (!shouldHold && lastWrittenHwdec == "no") {
            lastWrittenHwdec = "mediacodec"
            runCatching { mpv.setProperty("hwdec", "mediacodec") }
        }
        syncDecoderOptionsLocked(mpv)
    }

    private fun syncDecoderOptionsLocked(mpv: MpvPlayer) {
        if (config.baseHwdec == "no") return
        val desired = if (hwdecHeld) "" else mediaCodecDecoderOptions(currentDvOptions)
        if (desired == lastWrittenDecoderOptions) return
        lastWrittenDecoderOptions = desired
        runCatching { mpv.setProperty("vd-lavc-o", desired) }
    }

    private fun scheduleVoTransition(target: String?) {
        if (isDisposing()) return
        surfaceController.prepareForRenderer(onPlane = target == null)
        operationQueue.launch("voTransition") {
            val mpv = currentPlayer() ?: return@launch
            val currentTarget = synchronized(gpuVoReasons) { activeGpuVoTarget }
            if (currentTarget == appliedGpuVoTarget) {
                syncHwdecLocked(mpv, target = currentTarget)
                return@launch
            }
            applyVoTransitionLocked(mpv, currentTarget)
        }
    }

    private fun applyVoTransitionLocked(mpv: MpvPlayer, target: String?) {
        // Wait for the OSD SurfaceView to finish recreating before switching back to vo=mediacodec.
        if (target == null && surfaceController.hasValidRealVideoSurface() && !surfaceController.hasValidOsdSurface()) {
            syncDeferredPlaneDecoderStateLocked(mpv)
            surfaceController.prepareForRenderer(onPlane = true)
            return
        }

        voTransitionInFlight = true
        try {
            syncHwdecLocked(mpv, target = target)
            val rendererName = target ?: "mediacodec"
            val parkVideo = GpuVoPolicy.needsParkedRebuild(
                codec = currentVideoCodec,
                hwdec = lastWrittenHwdec ?: config.baseHwdec,
                bigOceanAv1 = MediaCodecQuery.bigOceanAv1
            )
            val previousVid = if (parkVideo) mpv.getString("vid") else null
            if (parkVideo && previousVid != null && previousVid != "no") {
                runCatching { mpv.setProperty("vid", "no") }
            }
            try {
                surfaceController.attachCurrentSurfacesLocked(mpv, targetRenderer = rendererName)
                appliedGpuVoTarget = target
                applyCheapRenderTierLocked(mpv, glVoActive = target != null)
                if (target != null) {
                    surfaceController.applySurfaceSizeLocked(mpv, force = true)
                }
            } finally {
                if (parkVideo && previousVid != null && previousVid != "no") {
                    runCatching { mpv.setProperty("vid", previousVid) }
                    runCatching { mpv.command("seek", "0", "relative", "exact") }
                }
            }
        } finally {
            voTransitionInFlight = false
        }
        surfaceController.applyRendererViews(onPlane = appliedGpuVoTarget == null)
        onVoTransitioned()
    }

    private fun applyCheapRenderTierLocked(mpv: MpvPlayer, glVoActive: Boolean) {
        val wanted = GpuVoPolicy.needsCheapRenderTier(glVoActive = glVoActive, textureNorm16 = hasTextureNorm16)
        if (wanted == cheapRenderTierApplied) {
            if (wanted) syncCheapRenderDitherLocked(mpv)
            return
        }
        if (wanted) {
            GpuVoPolicy.CHEAP_RENDER_OPTIONS.forEach { (option, value) ->
                if (option == "tone-mapping") return@forEach
                mpv.getString(option)?.let { previous -> cheapRenderRestore[option] = previous }
                val effectiveValue = if (option == "dither" && debandActiveForRenderTier) "ordered" else value
                runCatching { mpv.setProperty(option, effectiveValue) }
            }
        } else {
            cheapRenderRestore.forEach { (option, value) ->
                runCatching { mpv.setProperty(option, value) }
            }
            cheapRenderRestore.clear()
        }
        cheapRenderTierApplied = wanted
    }

    private fun syncCheapRenderDitherLocked(mpv: MpvPlayer) {
        runCatching { mpv.setProperty("dither", if (debandActiveForRenderTier) "ordered" else "no") }
    }

    private fun <T> MutableSet<T>.setPresence(value: T, present: Boolean): Boolean =
        if (present) add(value) else remove(value)

    companion object {
        const val REASON_DEBAND = "deband"
    }
}
