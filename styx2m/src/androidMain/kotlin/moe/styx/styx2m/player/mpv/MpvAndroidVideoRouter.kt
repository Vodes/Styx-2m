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
    private val currentPlayer: () -> MpvPlayer?
) {
    private lateinit var config: MpvSessionConfig
    private var initialGlVo = "gpu"
    private var currentGlVo = "gpu"
    private var hasTextureNorm16 = true
    private var cheapRenderTierApplied = false
    private var currentDvOptions: GpuVoPolicy.DvDecoderOptions? = null
    private var lastWrittenDecoderOptions: String? = null

    private val gpuVoReasons = LinkedHashSet<String>()
    private val hwdecHoldReasons = LinkedHashSet<String>()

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
        this.hasTextureNorm16 = hasTextureNorm16
    }

    fun routePreloaded(mpv: MpvPlayer) {
        if (!::config.isInitialized) return
        if (config.usesMediaCodecVo) {
            routePlanePreloadedTrack(mpv)
        } else {
            routeGlPreloadedTrack(mpv)
        }
    }

    fun onHwdecCurrentChanged(hwdecCurrent: String) {
        if (!::config.isInitialized) return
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
                    syncHwdecHoldLocked(mpv)
                    if (needsGlDvReshape && currentGlVo != "gpu-next") {
                        surfaceController.attachCurrentSurfacesLocked(mpv, targetRenderer = "gpu-next")
                        currentGlVo = "gpu-next"
                    }
                }
            }
            return
        }

        val swRender = GpuVoPolicy.needsSoftwareRender(hwdecCurrent)
        val swDvReshape = GpuVoPolicy.softwareDecodeNeedsDvReshaping(pendingDvProfile, "auto", hwdecCurrent)
        var changed = false
        val target = synchronized(gpuVoReasons) {
            changed = if (swRender) {
                gpuVoReasons.add(GpuVoPolicy.REASON_SW_DECODE)
            } else {
                gpuVoReasons.remove(GpuVoPolicy.REASON_SW_DECODE)
            }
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
                currentPlayer()?.let(::syncHwdecHoldLocked)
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

    private fun routePlanePreloadedTrack(mpv: MpvPlayer) {
        val track = mpv.readPendingVideoTrack()
        currentVideoCodec = track?.codec
        pendingDvProfile = track?.doviProfile

        val needsSw = GpuVoPolicy.needsSoftwareDecode(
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
            softwareDecode = needsSw
        )
        currentDvOptions = GpuVoPolicy.dvDecoderOptions(
            conversionMode = "auto",
            displaySupportsDv = config.displaySupportsDv,
            doviProfile = track?.doviProfile,
            nativeP5Decoder = p5Decoder
        )

        synchronized(hwdecHoldReasons) {
            hwdecHoldReasons.remove(GpuVoPolicy.REASON_HW_DECODE_FAILURE)
            if (needsSw) hwdecHoldReasons.add(GpuVoPolicy.REASON_CODEC_SW_DECODE) else hwdecHoldReasons.remove(GpuVoPolicy.REASON_CODEC_SW_DECODE)
            if (needsDvReshape) hwdecHoldReasons.add(GpuVoPolicy.REASON_DV_RESHAPE) else hwdecHoldReasons.remove(GpuVoPolicy.REASON_DV_RESHAPE)
        }
        syncHwdecHoldLocked(mpv)

        val desiredTarget = synchronized(gpuVoReasons) {
            gpuVoReasons.remove(GpuVoPolicy.REASON_FORMAT_REJECTED)
            gpuVoReasons.remove(GpuVoPolicy.REASON_SW_DECODE)
            if (needsSw) gpuVoReasons.add(GpuVoPolicy.REASON_CODEC_SW_DECODE) else gpuVoReasons.remove(GpuVoPolicy.REASON_CODEC_SW_DECODE)
            if (needsDvReshape) gpuVoReasons.add(GpuVoPolicy.REASON_DV_RESHAPE) else gpuVoReasons.remove(GpuVoPolicy.REASON_DV_RESHAPE)
            GpuVoPolicy.targetFor(gpuVoReasons).also { activeGpuVoTarget = it }
        }

        if (desiredTarget != appliedGpuVoTarget) {
            applyVoTransitionLocked(mpv, desiredTarget)
        }
    }

    private fun routeGlPreloadedTrack(mpv: MpvPlayer) {
        val track = mpv.readPendingVideoTrack()
        currentVideoCodec = track?.codec
        pendingDvProfile = track?.doviProfile

        val p5Decoder = GpuVoPolicy.nativeDvDecoder(MediaCodecQuery.dvDecoderCandidates, 5) != null
        val needsDvReshape = GpuVoPolicy.needsDvReshaping(
            doviProfile = track?.doviProfile,
            conversionMode = "auto",
            nativeP5Decoder = p5Decoder,
            softwareDecode = config.baseHwdec == "no"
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
            if (needsDvReshape) hwdecHoldReasons.add(GpuVoPolicy.REASON_DV_RESHAPE) else hwdecHoldReasons.remove(GpuVoPolicy.REASON_DV_RESHAPE)
        }
        syncHwdecHoldLocked(mpv)

        val desiredGlVo = if (needsDvReshape) "gpu-next" else initialGlVo
        if (desiredGlVo != currentGlVo) {
            surfaceController.attachCurrentSurfacesLocked(mpv, targetRenderer = desiredGlVo)
            currentGlVo = desiredGlVo
        }
    }

    private fun syncHwdecHoldLocked(mpv: MpvPlayer) {
        if (config.baseHwdec == "no") return
        val shouldHold = synchronized(hwdecHoldReasons) { hwdecHoldReasons.isNotEmpty() }
        if (shouldHold != hwdecHeld) {
            hwdecHeld = shouldHold
            runCatching {
                mpv.setProperty("hwdec", if (shouldHold) "no" else config.baseHwdec)
            }
        }
        syncDecoderOptionsLocked(mpv)
    }

    private fun syncDecoderOptionsLocked(mpv: MpvPlayer) {
        if (config.baseHwdec == "no") return
        val desired = if (hwdecHeld) "" else mediaCodecDecoderOptions(currentDvOptions)
        if (desired == lastWrittenDecoderOptions) return
        lastWrittenDecoderOptions = desired
        runCatching {
            mpv.setProperty("vd-lavc-o", desired)
        }
    }

    private fun scheduleVoTransition(target: String?) {
        if (isDisposing()) return
        surfaceController.prepareForRenderer(onPlane = target == null)
        operationQueue.launch("voTransition") {
            val mpv = currentPlayer() ?: return@launch
            val currentTarget = synchronized(gpuVoReasons) { activeGpuVoTarget }
            if (currentTarget == appliedGpuVoTarget) {
                syncHwdecHoldLocked(mpv)
                return@launch
            }
            applyVoTransitionLocked(mpv, currentTarget)
        }
    }

    private fun applyVoTransitionLocked(mpv: MpvPlayer, target: String?) {
        syncHwdecHoldLocked(mpv)
        val rendererName = target ?: "mediacodec"
        val parkVideo = GpuVoPolicy.needsParkedRebuild(
            codec = currentVideoCodec,
            hwdec = if (hwdecHeld) "no" else config.baseHwdec,
            bigOceanAv1 = MediaCodecQuery.bigOceanAv1
        )
        val previousVid = if (parkVideo) mpv.getString("vid") else null
        if (parkVideo && previousVid != null && previousVid != "no") {
            runCatching { mpv.setProperty("vid", "no") }
        }
        try {
            surfaceController.attachCurrentSurfacesLocked(mpv, targetRenderer = rendererName)
            appliedGpuVoTarget = target
            if (target != null && !cheapRenderTierApplied &&
                GpuVoPolicy.needsCheapRenderTier(glVoActive = true, textureNorm16 = hasTextureNorm16)
            ) {
                GpuVoPolicy.CHEAP_RENDER_OPTIONS.forEach { (option, value) ->
                    runCatching { mpv.setProperty(option, value) }
                }
                cheapRenderTierApplied = true
            }
        } finally {
            if (parkVideo && previousVid != null && previousVid != "no") {
                runCatching { mpv.setProperty("vid", previousVid) }
            }
        }
        surfaceController.applyRendererViews(onPlane = appliedGpuVoTarget == null)
    }
}
