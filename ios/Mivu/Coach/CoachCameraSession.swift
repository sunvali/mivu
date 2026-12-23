import Foundation
import Dispatch
@preconcurrency import AVFoundation

enum CoachCameraFailure: Error, Equatable, Sendable {
    case unavailable, stalePresentation, captureFailed, busy
}

actor CoachCameraSession {
    enum Authorization: Equatable, Sendable { case authorized, denied, restricted }
    enum Destination: Equatable, Sendable { case camera, library }
    enum Phase: Equatable, Sendable { case closed, running, paused, interrupted, unavailable, denied, failed }
    struct State: Equatable, Sendable {
        var presentationID: UUID?
        var destination: Destination?
        var phase: Phase = .closed
        var isRunning = false
        var canChoosePhotos = false
        var canClose = false
        var isCapturing = false
        var hasFlash = false
        /// Zoom as people read it (0.5, 1, 3), with one entry in `lenses` per back lens.
        var zoom: CGFloat = 1
        var lenses: [CGFloat] = []
    }
    struct Dependencies: Sendable {
        let available: @Sendable () -> Bool
        let authorization: @Sendable () async -> Authorization
        let capture: @Sendable () async throws -> Data
    }
    private let dependencies: Dependencies?
    private nonisolated let queue = DispatchSerialQueue(label: "Mivu.CoachCamera")
    nonisolated var unownedExecutor: UnownedSerialExecutor { queue.asUnownedSerialExecutor() }
    private let session: AVCaptureSession
    private let output = AVCapturePhotoOutput()
    nonisolated let previewSource: any CoachPreviewSource
    private var configured = false
    private var device: AVCaptureDevice?
    private var foreground = true
    private var authorized = false
    private var interruptionActive = false
    private var generation: UInt64 = 0
    private var attachedPresentationID: UUID?
    private var observers: [NSObjectProtocol] = []
    private var subscribers: [UUID: AsyncStream<State>.Continuation] = [:]
    private struct CaptureRequest {
        let generation: UInt64
        var continuation: CheckedContinuation<Data, Error>?
        var data: Data?
        var failed = false
        var finished = false
    }
    /// Captures someone is waiting on; a cancelled one leaves at once so the shutter never stays locked.
    private var requests: [UUID: CaptureRequest] = [:]
    /// The photo output does not retain its delegates; each stays until its last callback or the session closes.
    private var delegates: [UUID: PhotoDelegate] = [:]
    private var rotation: AVCaptureDevice.RotationCoordinator?
    private(set) var state = State()

    init(dependencies: Dependencies? = nil) {
        self.dependencies = dependencies
        let session = AVCaptureSession(); self.session = session
        previewSource = CoachDefaultPreviewSource(session: session)
    }
    func updates() -> AsyncStream<State> {
        let id = UUID(), stream = AsyncStream<State>.makeStream()
        subscribers[id] = stream.continuation; stream.continuation.yield(state)
        stream.continuation.onTermination = { [weak self] _ in Task { await self?.unsubscribe(id) } }
        return stream.stream
    }
    private func unsubscribe(_ id: UUID) { subscribers[id] = nil }
    private func publish() { for subscriber in subscribers.values { subscriber.yield(state) } }

    func previewAttached(presentationID: UUID) {
        attachedPresentationID = presentationID
        if state.presentationID == presentationID, authorized { try? resumeIfVisible() }
    }
    func open(presentationID: UUID, ownership: DiarySelectionOwnership?) async throws {
        try Task.checkCancellation()
        let previewAlreadyAttached = attachedPresentationID == presentationID
        try close()
        if previewAlreadyAttached { attachedPresentationID = presentationID }
        interruptionActive = false
        generation &+= 1; let expected = generation
        state = State(presentationID: presentationID, destination: .camera, phase: .paused,
                      canChoosePhotos: true, canClose: true, isCapturing: !requests.isEmpty)
        publish()
        let available = dependencies?.available() ?? (AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) != nil)
        guard available else { state.phase = .unavailable; publish(); return }
        let permission: Authorization
        if let dependencies { permission = await dependencies.authorization() }
        else {
            switch AVCaptureDevice.authorizationStatus(for: .video) {
            case .authorized: permission = .authorized
            case .notDetermined: permission = await AVCaptureDevice.requestAccess(for: .video) ? .authorized : .denied
            case .restricted: permission = .restricted
            default: permission = .denied
            }
        }
        if Task.isCancelled {
            if generation == expected, state.presentationID == presentationID { try close(presentationID: presentationID) }
            throw CancellationError()
        }
        guard generation == expected, state.presentationID == presentationID else { throw CoachCameraFailure.stalePresentation }
        authorized = permission == .authorized
        guard authorized else { state.phase = .denied; publish(); return }
        do { try resumeIfVisible() }
        catch { state.phase = .failed; publish(); throw error }
    }
    private func configure() throws {
        guard !configured, dependencies == nil else { return }
        session.beginConfiguration(); defer { session.commitConfiguration() }
        session.sessionPreset = .photo
        // The combined back camera changes physical lens by itself as the zoom changes.
        guard let device = AVCaptureDevice.DiscoverySession(deviceTypes: [.builtInTripleCamera, .builtInDualWideCamera, .builtInDualCamera, .builtInWideAngleCamera],
                                                            mediaType: .video, position: .back).devices.first else { throw CoachCameraFailure.unavailable }
        let input = try AVCaptureDeviceInput(device: device)
        guard session.canAddInput(input), session.canAddOutput(output) else { throw CoachCameraFailure.unavailable }
        session.addInput(input); session.addOutput(output)
        self.device = device
        state.hasFlash = device.hasFlash
        state.lenses = Self.lensFactors(switchOvers: device.virtualDeviceSwitchOverVideoZoomFactors.map { CGFloat(truncating: $0) },
                                        multiplier: device.displayVideoZoomFactorMultiplier)
        setZoom(1)
        rotation = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: nil)
        configured = true
        observeSession()
    }
    private func observeSession() {
        let center = NotificationCenter.default
        observers = [
            center.addObserver(forName: AVCaptureSession.wasInterruptedNotification, object: session, queue: nil) { [weak self] _ in
                Task { try? await self?.interrupted() }
            },
            center.addObserver(forName: AVCaptureSession.interruptionEndedNotification, object: session, queue: nil) { [weak self] _ in
                Task { try? await self?.retry() }
            },
            center.addObserver(forName: AVCaptureSession.runtimeErrorNotification, object: session, queue: nil) { [weak self] note in
                let reset = (note.userInfo?[AVCaptureSessionErrorKey] as? AVError)?.code == .mediaServicesWereReset
                Task { await self?.runtimeFailure(reset: reset) }
            },
            // A tap holds focus on one spot; once the scene moves, the camera goes back to choosing for itself.
            center.addObserver(forName: AVCaptureDevice.subjectAreaDidChangeNotification, object: device, queue: nil) { [weak self] _ in
                Task { await self?.setFocus(CGPoint(x: 0.5, y: 0.5), held: false) }
            }
        ]
    }
    nonisolated static func lensFactors(switchOvers: [CGFloat], multiplier: CGFloat) -> [CGFloat] {
        ([1] + switchOvers).map { $0 * multiplier }
    }
    /// Past twice the longest lens the picture is too soft to read a plate or a label.
    nonisolated static func clampedZoom(_ zoom: CGFloat, lenses: [CGFloat]) -> CGFloat {
        guard let widest = lenses.first, let longest = lenses.last else { return 1 }
        return min(max(zoom, widest), longest * 2)
    }
    func setZoom(_ zoom: CGFloat) {
        guard let device, (try? device.lockForConfiguration()) != nil else { return }
        let multiplier = device.displayVideoZoomFactorMultiplier
        let factor = Self.clampedZoom(zoom, lenses: state.lenses) / multiplier
        device.videoZoomFactor = min(max(factor, device.minAvailableVideoZoomFactor), device.maxAvailableVideoZoomFactor)
        device.unlockForConfiguration()
        state.zoom = device.videoZoomFactor * multiplier; publish()
    }
    func zoom(by scale: CGFloat) { setZoom(state.zoom * scale) }
    /// `point` is in the capture device's 0...1 space, as the preview layer converts a tap.
    func focus(at point: CGPoint) { setFocus(point, held: true) }
    private func setFocus(_ point: CGPoint, held: Bool) {
        guard let device, (try? device.lockForConfiguration()) != nil else { return }
        defer { device.unlockForConfiguration() }
        let focus: AVCaptureDevice.FocusMode = held ? .autoFocus : .continuousAutoFocus
        if device.isFocusPointOfInterestSupported, device.isFocusModeSupported(focus) { device.focusPointOfInterest = point; device.focusMode = focus }
        let exposure: AVCaptureDevice.ExposureMode = held ? .autoExpose : .continuousAutoExposure
        if device.isExposurePointOfInterestSupported, device.isExposureModeSupported(exposure) { device.exposurePointOfInterest = point; device.exposureMode = exposure }
        device.isSubjectAreaChangeMonitoringEnabled = held
    }
    private func resumeIfVisible() throws {
        try Task.checkCancellation()
        guard state.presentationID != nil, authorized, foreground, !interruptionActive, state.destination == .camera else { publish(); return }
        guard dependencies != nil || attachedPresentationID == state.presentationID else { state.phase = .paused; publish(); return }
        try configure()
        try Task.checkCancellation()
        if dependencies == nil, !session.isRunning { session.startRunning() }
        if Task.isCancelled { pause(); throw CancellationError() }
        state.isRunning = dependencies != nil || session.isRunning
        // Started while the system still holds the camera, as when a shortcut opens the app: that ends by itself.
        if !state.isRunning, session.isInterrupted { interruptionActive = true; state.phase = .interrupted }
        else { state.phase = state.isRunning ? .running : .failed }
        publish()
    }
    private func pause() {
        if dependencies == nil { session.stopRunning() }
        // A stopped session gets no end-of-interruption notice; the next start finds out whether one is still on.
        interruptionActive = false
        state.isRunning = false
        if state.phase == .running { state.phase = .paused }
        for id in Array(requests.keys) { cancelCapture(id) }
    }
    func choosePhotos() async throws { guard state.presentationID != nil else { return }; state.destination = .library; pause(); publish() }
    func libraryCancelled() async throws { guard state.presentationID != nil else { return }; state.destination = .camera; try resumeIfVisible() }
    func setForeground(_ foreground: Bool) async throws {
        self.foreground = foreground
        if foreground, state.presentationID != nil, dependencies == nil {
            // Not asked yet is not a refusal: `open` is still asking, or has found there is no camera.
            let status = AVCaptureDevice.authorizationStatus(for: .video)
            authorized = status == .authorized
            if !authorized, status != .notDetermined { pause(); state.phase = .denied; publish(); return }
        }
        if foreground { try resumeIfVisible() } else { pause(); publish() }
    }
    /// The session stays started: AVFoundation resumes it and posts the end notice, which calls `retry`.
    func interrupted() async throws {
        // The notice comes on its own task, so the interruption may have ended already.
        guard state.presentationID != nil, dependencies != nil || session.isInterrupted else { return }
        interruptionActive = true; state.isRunning = false; state.phase = .interrupted
        for id in Array(requests.keys) { cancelCapture(id) }
        publish()
    }
    private func runtimeFailure(reset: Bool) {
        guard state.presentationID != nil else { return }
        pause(); state.phase = .failed
        // Apple's recovery for a media services reset is to start the session again.
        if reset { try? resumeIfVisible() } else { publish() }
    }
    func retry() async throws {
        guard state.presentationID != nil else { return }
        if dependencies == nil {
            guard !session.isInterrupted else { return }
            authorized = AVCaptureDevice.authorizationStatus(for: .video) == .authorized
            if !authorized { state.phase = .denied; publish(); return }
        }
        interruptionActive = false
        try resumeIfVisible()
    }
    func close(presentationID: UUID? = nil) throws {
        if let presentationID, state.presentationID != presentationID { return }
        generation &+= 1; pause(); authorized = false; attachedPresentationID = nil
        for observer in observers { NotificationCenter.default.removeObserver(observer) }; observers = []
        if configured {
            session.beginConfiguration()
            for input in session.inputs { session.removeInput(input) }
            for output in session.outputs { session.removeOutput(output) }
            session.commitConfiguration(); configured = false; device = nil; rotation = nil
        }
        delegates = [:]
        state = State(); publish()
    }
    nonisolated static func photoSettings(flash: AVCaptureDevice.FlashMode, supported: [AVCaptureDevice.FlashMode]) -> AVCapturePhotoSettings {
        let settings = AVCapturePhotoSettings(format: [AVVideoCodecKey: AVVideoCodecType.jpeg])
        settings.flashMode = supported.contains(flash) ? flash : .off
        settings.photoQualityPrioritization = .balanced
        return settings
    }
    func capture(flash: AVCaptureDevice.FlashMode = .off) async throws -> Data {
        guard state.isRunning, foreground, state.destination == .camera else { throw CoachCameraFailure.unavailable }
        guard requests.isEmpty, !state.isCapturing else { throw CoachCameraFailure.busy }
        let expected = generation, presentation = state.presentationID
        state.isCapturing = true; publish()
        defer { state.isCapturing = !requests.isEmpty; publish() }
        if let dependencies {
            let data = try await dependencies.capture()
            try Task.checkCancellation()
            guard generation == expected, state.presentationID == presentation, state.isRunning else { throw CoachCameraFailure.stalePresentation }
            return data
        }
        let id = UUID()
        let bytes: Data = try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                let delegate = PhotoDelegate(owner: self, id: id)
                delegates[id] = delegate
                requests[id] = CaptureRequest(generation: expected, continuation: continuation)
                // Upright for how the phone is held now, including landscape and the open Duo.
                if let connection = output.connection(with: .video), let angle = rotation?.videoRotationAngleForHorizonLevelCapture,
                   connection.isVideoRotationAngleSupported(angle) { connection.videoRotationAngle = angle }
                output.capturePhoto(with: Self.photoSettings(flash: flash, supported: output.supportedFlashModes), delegate: delegate)
            }
        } onCancel: { Task { await self.cancelCapture(id) } }
        try Task.checkCancellation()
        guard generation == expected, state.presentationID == presentation, state.isRunning else { throw CoachCameraFailure.stalePresentation }
        return bytes
    }
    private func cancelCapture(_ id: UUID) {
        guard let request = requests.removeValue(forKey: id) else { return }
        request.continuation?.resume(throwing: CoachCameraFailure.stalePresentation)
        state.isCapturing = !requests.isEmpty; publish()
    }
    private func processed(_ id: UUID, data: Data?) {
        guard var request = requests[id] else { return }
        request.data = data; request.failed = data == nil; requests[id] = request; finishIfReady(id)
    }
    private func finished(_ id: UUID, failed: Bool) {
        delegates[id] = nil
        guard var request = requests[id] else { return }
        request.finished = true; request.failed = request.failed || failed; requests[id] = request; finishIfReady(id)
    }
    private func finishIfReady(_ id: UUID) {
        guard let request = requests[id], request.finished, request.data != nil || request.failed else { return }
        requests[id] = nil; state.isCapturing = !requests.isEmpty; publish()
        guard let continuation = request.continuation else { return }
        if request.generation != generation { continuation.resume(throwing: CoachCameraFailure.stalePresentation) }
        else if let data = request.data, !request.failed { continuation.resume(returning: data) }
        else { continuation.resume(throwing: CoachCameraFailure.captureFailed) }
    }
    final class PhotoDelegate: NSObject, AVCapturePhotoCaptureDelegate {
        weak var owner: CoachCameraSession?
        let id: UUID
        init(owner: CoachCameraSession, id: UUID) { self.owner = owner; self.id = id }
        func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
            let data = error == nil ? photo.fileDataRepresentation() : nil
            let owner = owner, id = id
            Task { await owner?.processed(id, data: data) }
        }
        func photoOutput(_ output: AVCapturePhotoOutput, didFinishCaptureFor resolvedSettings: AVCaptureResolvedPhotoSettings, error: Error?) {
            let failed = error != nil
            let owner = owner, id = id
            Task { await owner?.finished(id, failed: failed) }
        }
    }
}
