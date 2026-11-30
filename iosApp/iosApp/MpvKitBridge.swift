import AVFoundation
import Foundation
import Libmpv
import QuartzCore
import UIKit
import ComposeApp

private func safeString(_ cstr: UnsafePointer<CChar>) -> String {
    if let string = String(validatingUTF8: cstr) {
        return string
    }
    let length = strlen(cstr)
    let buffer = UnsafeBufferPointer(
        start: UnsafeRawPointer(cstr).assumingMemoryBound(to: UInt8.self),
        count: length
    )
    return String(buffer.map { Character(Unicode.Scalar($0)) })
}

private final class MpvWakeupCallbackContext {
    private let lock = NSLock()
    private weak var bridge: MpvKitBridgeImpl?

    init(bridge: MpvKitBridgeImpl) {
        self.bridge = bridge
    }

    func dispatchWakeup() {
        lock.lock()
        let target = bridge
        lock.unlock()
        target?.scheduleEventDrain()
    }

    func detach() {
        lock.lock()
        bridge = nil
        lock.unlock()
    }
}

private final class MpvAudioSessionActivation {
    static let shared = MpvAudioSessionActivation()

    private let queue = DispatchQueue(label: "moe.styx.styx2m.mpv.audio-session", qos: .userInitiated)
    private let contextsLock = NSLock()
    private var liveContexts = 0
    private var activated = false

    func contextWillBeCreated() {
        contextsLock.lock()
        liveContexts += 1
        contextsLock.unlock()

        queue.async { [self] in
            do {
                let session = AVAudioSession.sharedInstance()
                try session.setCategory(.playback, mode: .moviePlayback)
                try session.setActive(true)
                activated = true
            } catch {
                print("[MPVKit] Failed to activate audio session: \(error)")
            }
        }
    }

    func contextWasDestroyed() {
        contextsLock.lock()
        liveContexts = max(0, liveContexts - 1)
        contextsLock.unlock()

        queue.async { [self] in
            guard activated, !hasLiveContexts else { return }
            do {
                try AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
                activated = false
            } catch {
                print("[MPVKit] Failed to deactivate audio session: \(error)")
            }
        }
    }

    private var hasLiveContexts: Bool {
        contextsLock.lock()
        defer { contextsLock.unlock() }
        return liveContexts > 0
    }
}

final class MPVVideoView: UIView {
    let displayLayer = AVSampleBufferDisplayLayer()

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .black
        isUserInteractionEnabled = false
        clipsToBounds = true
        layer.masksToBounds = true
        autoresizingMask = [.flexibleWidth, .flexibleHeight]

        displayLayer.isOpaque = true
        displayLayer.backgroundColor = UIColor.black.cgColor
        displayLayer.videoGravity = .resizeAspect
        layer.addSublayer(displayLayer)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("MPVVideoView is code-instantiated only")
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        layoutDisplayLayer()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        layoutDisplayLayer()
    }

    func updateEDRMode(sigPeak: Double) {
        let shouldEnableEDR = sigPeak > 1.0
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        if #available(iOS 26.0, *) {
            displayLayer.preferredDynamicRange = shouldEnableEDR ? .high : .standard
        } else if #available(iOS 17.0, *) {
            displayLayer.wantsExtendedDynamicRangeContent = shouldEnableEDR
        }
        CATransaction.commit()
    }

    func updateVideoGravity(_ gravity: AVLayerVideoGravity) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        displayLayer.videoGravity = gravity
        CATransaction.commit()
    }

    func recoverDisplayLayerIfNeeded() {
        var requiresFlush = false
        if #available(iOS 14.0, *) {
            requiresFlush = displayLayer.requiresFlushToResumeDecoding
        }
        if requiresFlush || displayLayer.status == .failed {
            displayLayer.flush()
        }
    }

    private func layoutDisplayLayer() {
        let scale: CGFloat
        if let screen = window?.screen {
            scale = screen.nativeScale > 0 ? screen.nativeScale : screen.scale
        } else {
            scale = traitCollection.displayScale > 0 ? traitCollection.displayScale : UIScreen.main.nativeScale
        }

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        displayLayer.contentsScale = scale
        displayLayer.bounds = CGRect(origin: .zero, size: bounds.size)
        displayLayer.position = CGPoint(x: bounds.midX, y: bounds.midY)
        CATransaction.commit()
    }
}

final class MpvKitBridgeImpl: MpvKitPlayerBridge, @unchecked Sendable {
    private let lifecycleLock = NSLock()
    private var mpv: OpaquePointer?
    private var wakeupCallbackContext: UnsafeMutableRawPointer?
    private var isTerminal = false

    private var videoView: MPVVideoView?
    private var videoGravity: AVLayerVideoGravity = .resizeAspect
    private var lastSigPeak: Double = 0
    private var isPaused = false
    private let eventQueue = DispatchQueue(label: "moe.styx.styx2m.mpvkit.events", qos: .userInitiated)
    private let eventQueueKey = DispatchSpecificKey<Void>()

    override init() {
        super.init()
        eventQueue.setSpecific(key: eventQueueKey, value: ())
    }

    deinit {
        // The Kotlin object may already be finalized when Swift releases this bridge.
        destroyNativeResources()
    }

    override func create(
        hardwareDecoding: Bool,
        slang: String,
        alang: String
    ) {
        lifecycleLock.lock()
        let alreadyCreated = mpv != nil
        lifecycleLock.unlock()
        guard !alreadyCreated else { return }

        guard let view = videoView else {
            print("[MPVKit] WARNING: create() called before getPlayerView(); video will not render")
            return
        }

        MpvAudioSessionActivation.shared.contextWillBeCreated()
        var contextCreated = false
        defer {
            if !contextCreated {
                MpvAudioSessionActivation.shared.contextWasDestroyed()
            }
        }

        guard let ctx = mpv_create() else {
            print("[MPVKit] mpv_create failed")
            return
        }

        #if DEBUG
        check(mpv_request_log_messages(ctx, "warn"), "request log messages")
        #else
        check(mpv_request_log_messages(ctx, "error"), "request log messages")
        #endif

        var wid = Int64(Int(bitPattern: Unmanaged.passUnretained(view.displayLayer).toOpaque()))
        check(mpv_set_option(ctx, "wid", MPV_FORMAT_INT64, &wid), "set option wid")

        setOption(ctx, "vo", "avfoundation")
        setOption(ctx, "avfoundation-presentation", "host")
        setOption(ctx, "avfoundation-composite-osd", "no")
        #if targetEnvironment(simulator)
        setOption(ctx, "hwdec", "no")
        #else
        setOption(ctx, "hwdec", hardwareDecoding ? "videotoolbox" : "no")
        #endif
        setOption(ctx, "hwdec-codecs", "all")
        setOption(ctx, "hwdec-software-fallback", "yes")
        setOption(ctx, "target-colorspace-hint", "auto")

        if #available(iOS 26.0, *) {
            setOption(ctx, "ao", "spatial,avfoundation,audiounit")
        } else {
            setOption(ctx, "ao", "avfoundation,audiounit")
        }

        setOption(ctx, "title", "mpv")
        setOption(ctx, "tls-verify", "no")
        setOption(ctx, "cache", "yes")
        setOption(ctx, "demuxer-max-bytes", "50MiB")
        setOption(ctx, "demuxer-max-back-bytes", "32MiB")
        setOption(ctx, "keep-open", "always")
        setOption(ctx, "keep-open-pause", "no")
        setOption(ctx, "idle", "yes")
        setOption(ctx, "input-default-bindings", "no")
        setOption(ctx, "input-vo-keyboard", "no")
        setOption(ctx, "save-position-on-quit", "no")
        if !slang.isEmpty {
            setOption(ctx, "slang", slang)
        }
        if !alang.isEmpty {
            setOption(ctx, "alang", alang)
        }

        let initStatus = mpv_initialize(ctx)
        if initStatus < 0 {
            print("[MPVKit] mpv_initialize failed: \(safeString(mpv_error_string(initStatus)))")
            mpv_terminate_destroy(ctx)
            return
        }

        let callbackOwner = MpvWakeupCallbackContext(bridge: self)
        let retainedContext = Unmanaged.passRetained(callbackOwner).toOpaque()

        lifecycleLock.lock()
        guard !isTerminal, mpv == nil else {
            lifecycleLock.unlock()
            mpv_terminate_destroy(ctx)
            Unmanaged<MpvWakeupCallbackContext>.fromOpaque(retainedContext).release()
            return
        }
        mpv = ctx
        wakeupCallbackContext = retainedContext
        mpv_set_wakeup_callback(
            ctx,
            { ctxPtr in
                guard let ctxPtr else { return }
                Unmanaged<MpvWakeupCallbackContext>.fromOpaque(ctxPtr)
                    .takeUnretainedValue()
                    .dispatchWakeup()
            },
            retainedContext
        )
        lifecycleLock.unlock()
        contextCreated = true

        observe(ctx, "time-pos", MPV_FORMAT_DOUBLE)
        observe(ctx, "duration", MPV_FORMAT_DOUBLE)
        observe(ctx, "demuxer-cache-time", MPV_FORMAT_DOUBLE)
        observe(ctx, "percent-pos", MPV_FORMAT_DOUBLE)
        observe(ctx, "pause", MPV_FORMAT_FLAG)
        observe(ctx, "paused-for-cache", MPV_FORMAT_FLAG)
        observe(ctx, "seeking", MPV_FORMAT_FLAG)
        observe(ctx, "eof-reached", MPV_FORMAT_FLAG)
        observe(ctx, "metadata/by-key/title", MPV_FORMAT_STRING)
        observe(ctx, "track-list", MPV_FORMAT_STRING)
        observe(ctx, "chapter-list", MPV_FORMAT_STRING)
        observe(ctx, "video-params/sig-peak", MPV_FORMAT_DOUBLE)

        setupNotifications()
        scheduleEventDrain()
    }

    override func destroy() {
        onPropertyChange = nil
        onEvent = nil
        destroyNativeResources()
    }

    private func destroyNativeResources() {
        lifecycleLock.lock()
        guard !isTerminal else {
            lifecycleLock.unlock()
            return
        }
        isTerminal = true
        let handle = mpv
        let callbackContext = wakeupCallbackContext
        mpv = nil
        wakeupCallbackContext = nil
        lifecycleLock.unlock()

        NotificationCenter.default.removeObserver(self)
        if let callbackContext {
            Unmanaged<MpvWakeupCallbackContext>.fromOpaque(callbackContext)
                .takeUnretainedValue()
                .detach()
        }

        videoView = nil
        lastSigPeak = 0

        if handle != nil || callbackContext != nil {
            eventQueue.async {
                if let handle {
                    mpv_set_wakeup_callback(handle, nil, nil)
                    mpv_terminate_destroy(handle)
                    MpvAudioSessionActivation.shared.contextWasDestroyed()
                }
                if let callbackContext {
                    Unmanaged<MpvWakeupCallbackContext>.fromOpaque(callbackContext).release()
                }
            }
        }
    }

    override func getPlayerView() -> UIView {
        if let videoView {
            return videoView
        }
        let view = MPVVideoView(frame: .zero)
        view.updateVideoGravity(videoGravity)
        videoView = view
        return view
    }

    override func resizeSurface(width: Int32, height: Int32) {
        guard width > 1, height > 1 else { return }
        DispatchQueue.main.async { [weak self] in
            guard let view = self?.videoView else { return }
            view.setNeedsLayout()
            view.layoutIfNeeded()
        }
    }

    override func loadFile(path: String, startAt: Double) {
        load(pathOrUrl: path, startAt: startAt)
    }

    override func loadUrl(url: String, startAt: Double) {
        load(pathOrUrl: url, startAt: startAt)
    }

    override func setPaused(paused: Bool) {
        setFlagPropertyAsync("pause", paused)
    }

    override func seekTo(positionSeconds: Double) {
        setDoublePropertyAsync("time-pos", positionSeconds)
    }

    override func setAudioTrack(id: Int32) {
        if id < 0 {
            setStringPropertyAsync("aid", "no")
        } else {
            setInt64PropertyAsync("aid", Int64(id))
        }
    }

    override func setSubtitleTrack(id: Int32) {
        if id < 0 {
            setStringPropertyAsync("sid", "no")
        } else {
            setInt64PropertyAsync("sid", Int64(id))
        }
    }

    override func setSpeed(speed: Double) {
        // Flush ao_avfoundation's buffered audio after a speed change (matching Plezy)
        // so speed changes and 2x hold-speed take effect immediately without clock drift.
        eventQueue.async { [weak self] in
            guard let self, let ctx = self.activeMpvHandle() else { return }
            let isAvFoundationAo = self.readPropertyStringOnEventQueue(ctx, "current-ao") == "avfoundation"
            let positionBeforeWrite = isAvFoundationAo
                ? self.readPropertyStringOnEventQueue(ctx, "time-pos")
                : nil

            var doubleValue = speed
            let status = mpv_set_property(ctx, "speed", MPV_FORMAT_DOUBLE, &doubleValue)
            self.check(status, "set speed=\(speed)")

            if status >= 0, isAvFoundationAo, let positionBeforeWrite, !positionBeforeWrite.isEmpty {
                self.commandAsync(["seek", positionBeforeWrite, "absolute+exact"])
            }
        }
    }

    override func setAspectMode(mode: VideoAspectMode) {
        let gravity: AVLayerVideoGravity
        switch mode {
        case .fill:
            gravity = .resizeAspectFill
            setStringPropertyAsync("keepaspect", "yes")
            setDoublePropertyAsync("panscan", 1.0)
        case .stretch:
            gravity = .resize
            setDoublePropertyAsync("panscan", 0.0)
            setStringPropertyAsync("keepaspect", "no")
        default:
            gravity = .resizeAspect
            setStringPropertyAsync("keepaspect", "yes")
            setDoublePropertyAsync("panscan", 0.0)
        }
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.videoGravity = gravity
            self.videoView?.updateVideoGravity(gravity)
        }
    }

    override func setSubtitleDelay(seconds: Double) {
        setDoublePropertyAsync("sub-delay", seconds)
    }

    override func getPropertyString(name: String) -> String? {
        if DispatchQueue.getSpecific(key: eventQueueKey) != nil {
            guard let ctx = activeMpvHandle() else { return nil }
            return readPropertyStringOnEventQueue(ctx, name)
        }
        if Thread.isMainThread {
            // Avoid blocking the main thread on an mpv core round-trip while vo=avfoundation may wait on main.
            return nil
        }
        return eventQueue.sync { [weak self] in
            guard let self, let ctx = self.activeMpvHandle() else { return nil }
            return self.readPropertyStringOnEventQueue(ctx, name)
        }
    }

    override func showMessage(message: String, durationMillis: Int32) {
        commandAsync(["show-text", message, "\(durationMillis)"])
    }

    private func readPropertyStringOnEventQueue(_ ctx: OpaquePointer, _ name: String) -> String? {
        dispatchPrecondition(condition: .onQueue(eventQueue))
        return name.withCString { namePtr in
            guard let cstr = mpv_get_property_string(ctx, namePtr) else {
                return nil
            }
            defer { mpv_free(cstr) }
            return safeString(cstr)
        }
    }

    private func load(pathOrUrl: String, startAt: Double) {
        commandAsync(["set", "start", "\(startAt)"])
        commandAsync(["loadfile", pathOrUrl, "replace"])
    }

    private func setupNotifications() {
        let center = NotificationCenter.default
        center.addObserver(
            self,
            selector: #selector(sceneDidEnterBackground),
            name: UIScene.didEnterBackgroundNotification,
            object: nil
        )
        center.addObserver(
            self,
            selector: #selector(sceneWillEnterForeground),
            name: UIScene.willEnterForegroundNotification,
            object: nil
        )
        center.addObserver(
            self,
            selector: #selector(sceneDidActivate),
            name: UIScene.didActivateNotification,
            object: nil
        )
    }

    @objc private func sceneDidEnterBackground() {
        setStringPropertyAsync("vid", "no")
    }

    @objc private func sceneWillEnterForeground() {
        setStringPropertyAsync("vid", "auto")
    }

    @objc private func sceneDidActivate() {
        setStringPropertyAsync("vid", "auto")
        DispatchQueue.main.async { [weak self] in
            guard let self, let view = self.videoView else { return }
            view.recoverDisplayLayerIfNeeded()
            view.updateEDRMode(sigPeak: self.lastSigPeak)
            if self.isPaused {
                self.commandAsync(["seek", "0", "relative+exact"])
            }
        }
    }

    fileprivate func scheduleEventDrain() {
        eventQueue.async { [weak self] in
            guard let self else { return }
            while let ctx = self.activeMpvHandle() {
                let event = mpv_wait_event(ctx, 0)
                guard let pointee = event?.pointee else { return }
                if pointee.event_id == MPV_EVENT_NONE { return }
                self.handle(event: pointee)
            }
        }
    }

    private func handle(event: mpv_event) {
        switch event.event_id {
        case MPV_EVENT_PROPERTY_CHANGE:
            guard let property = event.data?
                .assumingMemoryBound(to: mpv_event_property.self)
                .pointee
            else { return }
            let name = safeString(property.name)
            let value = propertyValue(property)
            if name == "video-params/sig-peak" {
                let sigPeak = (value as? Double) ?? 0
                DispatchQueue.main.async { [weak self] in
                    self?.lastSigPeak = sigPeak
                    self?.videoView?.updateEDRMode(sigPeak: sigPeak)
                }
                return
            }
            if name == "pause", let paused = value as? Bool {
                DispatchQueue.main.async { [weak self] in
                    self?.isPaused = paused
                    self?.onPropertyChange?(name, value)
                }
                return
            }
            DispatchQueue.main.async { [weak self] in
                self?.onPropertyChange?(name, value)
            }

        case MPV_EVENT_FILE_LOADED:
            DispatchQueue.main.async { [weak self] in
                self?.onEvent?("file-loaded")
            }

        case MPV_EVENT_PLAYBACK_RESTART:
            DispatchQueue.main.async { [weak self] in
                self?.onEvent?("playback-restart")
            }

        case MPV_EVENT_END_FILE:
            guard let endFile = event.data?
                .assumingMemoryBound(to: mpv_event_end_file.self)
                .pointee
            else { return }
            if endFile.reason == MPV_END_FILE_REASON_EOF {
                DispatchQueue.main.async { [weak self] in
                    self?.onEvent?("end-file")
                }
            } else if endFile.reason == MPV_END_FILE_REASON_ERROR {
                let msg = safeString(mpv_error_string(endFile.error))
                print("[MPVKit] end-file error: \(msg)")
                DispatchQueue.main.async { [weak self] in
                    self?.onEvent?("error")
                }
            }

        case MPV_EVENT_LOG_MESSAGE:
            guard let message = event.data?
                .assumingMemoryBound(to: mpv_event_log_message.self)
                .pointee
            else { return }
            let prefix = message.prefix.map(safeString) ?? "mpv"
            let level = message.level.map(safeString) ?? ""
            let text = message.text.map(safeString)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !text.isEmpty {
                print("[MPVKit][\(prefix)][\(level)] \(text)")
            }

        default:
            break
        }
    }

    private func propertyValue(_ property: mpv_event_property) -> Any? {
        guard let data = property.data else { return nil }
        switch property.format {
        case MPV_FORMAT_DOUBLE:
            return data.assumingMemoryBound(to: Double.self).pointee
        case MPV_FORMAT_FLAG:
            return data.assumingMemoryBound(to: Int32.self).pointee != 0
        case MPV_FORMAT_INT64:
            return data.assumingMemoryBound(to: Int64.self).pointee
        case MPV_FORMAT_STRING:
            guard let cString = data.assumingMemoryBound(to: UnsafePointer<CChar>?.self).pointee else {
                return nil
            }
            return safeString(cString)
        default:
            return nil
        }
    }

    private func activeMpvHandle() -> OpaquePointer? {
        lifecycleLock.lock()
        defer { lifecycleLock.unlock() }
        guard !isTerminal else { return nil }
        return mpv
    }

    private func withActiveMpv(_ body: (OpaquePointer) -> Int32) -> Int32? {
        lifecycleLock.lock()
        defer { lifecycleLock.unlock() }
        guard !isTerminal, let ctx = mpv else { return nil }
        return body(ctx)
    }

    private func commandAsync(_ args: [String]) {
        guard !args.isEmpty else { return }
        var cargs: [UnsafeMutablePointer<CChar>?] = args.map { strdup($0) }
        cargs.append(nil)

        let status = withActiveMpv { ctx in
            cargs.withUnsafeBufferPointer { buffer in
                var constPointers = buffer.map { UnsafePointer($0) }
                return mpv_command_async(ctx, 0, &constPointers)
            }
        }

        for ptr in cargs {
            free(ptr)
        }

        if let status, status < 0 {
            print("[MPVKit] command \(args) failed: \(safeString(mpv_error_string(status)))")
        }
    }

    private func setStringPropertyAsync(_ name: String, _ value: String) {
        let status = withActiveMpv { ctx in
            name.withCString { namePtr in
                value.withCString { valuePtr in
                    var prop: UnsafePointer<CChar>? = valuePtr
                    return mpv_set_property_async(ctx, 0, namePtr, MPV_FORMAT_STRING, &prop)
                }
            }
        }
        if let status {
            check(status, "set \(name)=\(value)")
        }
    }

    private func setFlagPropertyAsync(_ name: String, _ value: Bool) {
        var flag: Int32 = value ? 1 : 0
        let status = withActiveMpv { ctx in
            name.withCString { namePtr in
                mpv_set_property_async(ctx, 0, namePtr, MPV_FORMAT_FLAG, &flag)
            }
        }
        if let status {
            check(status, "set \(name)=\(value)")
        }
    }

    private func setDoublePropertyAsync(_ name: String, _ value: Double) {
        var doubleValue = value
        let status = withActiveMpv { ctx in
            name.withCString { namePtr in
                mpv_set_property_async(ctx, 0, namePtr, MPV_FORMAT_DOUBLE, &doubleValue)
            }
        }
        if let status {
            check(status, "set \(name)=\(value)")
        }
    }

    private func setInt64PropertyAsync(_ name: String, _ value: Int64) {
        var intValue = value
        let status = withActiveMpv { ctx in
            name.withCString { namePtr in
                mpv_set_property_async(ctx, 0, namePtr, MPV_FORMAT_INT64, &intValue)
            }
        }
        if let status {
            check(status, "set \(name)=\(value)")
        }
    }

    private func observe(_ ctx: OpaquePointer, _ name: String, _ format: mpv_format) {
        check(mpv_observe_property(ctx, 0, name, format), "observe \(name)")
    }

    private func setOption(_ ctx: OpaquePointer, _ name: String, _ value: String) {
        check(mpv_set_option_string(ctx, name, value), "set option \(name)=\(value)")
    }

    @discardableResult
    private func check(_ status: Int32, _ context: String) -> Int32 {
        if status < 0 {
            print("[MPVKit] \(context) failed: \(safeString(mpv_error_string(status)))")
        }
        return status
    }
}
