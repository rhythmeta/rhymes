@preconcurrency import AVFoundation
import CoreImage
import Foundation
import ImageIO
import os
import UniformTypeIdentifiers

/// AVFoundation mutation and delegate callbacks share one serial queue. The lock protects
/// control flags accessed from SwiftUI and keeps only one frame in the recognition pipeline.
nonisolated final class ScannerCameraCapture: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate, Sendable {
    private struct State {
        let session = AVCaptureSession()
        let photos = AVCapturePhotoOutput()
        var pending: CheckedContinuation<Data, Error>?
        var configured = false
        var viewport = CGSize.zero
        var frameCount = 0
        var pendingImage: CGImage?
        var enabled = false
        var analyzing = false
        var landscape: Int = 0
        var processing = false
        var frameInterval = 0.15
        var lastFrame = 0.0
        var onFrame: (@MainActor @Sendable (ScanFrame, ScannerPhysicalOrientation) async -> Void)?
        var onError: (@MainActor @Sendable () -> Void)?
    }
    private let maimai: Bool

    init(maimai: Bool) {
        self.maimai = maimai
        super.init()
    }

    private let state = OSAllocatedUnfairLock(uncheckedState: State())
    private let queue = DispatchQueue(label: String(describing: ScannerCameraCapture.self), qos: .userInitiated)
    private let context = CIContext(options: [.useSoftwareRenderer: false])
    var session: AVCaptureSession { state.withLockUnchecked { $0.session } }

    func update(enabled: Bool, analyzing: Bool, landscape: Int, qrOnly: Bool,
                onFrame: @escaping @MainActor @Sendable (ScanFrame, ScannerPhysicalOrientation) async -> Void,
                onError: @escaping @MainActor @Sendable () -> Void) {
        state.withLockUnchecked {
            if !enabled || !analyzing { $0.pendingImage = nil }
            $0.enabled = enabled; $0.analyzing = analyzing; $0.landscape = landscape
            $0.frameInterval = qrOnly ? 0.75 : 0.15
            $0.onFrame = onFrame; $0.onError = onError
        }
        queue.async { [self] in synchronizeSession() }
    }

    func stop() {
        state.withLockUnchecked { $0.enabled = false; $0.analyzing = false; $0.onFrame = nil; $0.onError = nil }
        queue.async { [self] in synchronizeSession() }
    }

    private func synchronizeSession() {
        let enabled = state.withLockUnchecked { $0.enabled }
        if enabled && !state.withLockUnchecked({ $0.configured }) {
            do { try configure() }
            catch {
                let callback = state.withLockUnchecked { $0.onError }
                Task { @MainActor in callback?() }
                return
            }
        }
        if enabled && !session.isRunning { session.startRunning() }
        else if !enabled && session.isRunning { session.stopRunning() }
    }

    private func configure() throws {
        let session = self.session
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        session.sessionPreset = maimai ? .high : .hd1920x1080
        let preferred = maimai ? Self.preferredBackCamera() : nil
        guard let device = preferred ?? AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) else {
            throw ScannerFailure.cameraUnavailable
        }
        let input = try AVCaptureDeviceInput(device: device)
        let output = AVCaptureVideoDataOutput()
        output.alwaysDiscardsLateVideoFrames = true
        if !maimai {
            output.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA]
        }
        guard session.canAddInput(input) else { throw ScannerFailure.cameraUnavailable }
        session.addInput(input)
        guard session.canAddOutput(output) else { session.removeInput(input); throw ScannerFailure.cameraUnavailable }
        session.addOutput(output)
        let photos = state.withLockUnchecked { $0.photos }
        if session.canAddOutput(photos) { session.addOutput(photos) }
        output.setSampleBufferDelegate(self, queue: queue)
        // maimaid consumes portrait buffers. chunithmd rotates native buffers using device gravity.
        let rotation: CGFloat = maimai ? 90 : 0
        if let connection = output.connection(with: .video), connection.isVideoRotationAngleSupported(rotation) {
            connection.videoRotationAngle = rotation
        }
        state.withLockUnchecked { $0.configured = true }
        if maimai { configureFieldOfView(device, previewSize: state.withLockUnchecked { $0.viewport }) }
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        if maimai {
            captureMaiFrame(sampleBuffer)
            return
        }
        let now = ProcessInfo.processInfo.systemUptime
        let frame = state.withLockUnchecked { state -> (Int, @MainActor @Sendable (ScanFrame, ScannerPhysicalOrientation) async -> Void)? in
            guard state.enabled, state.analyzing, !state.processing,
                  now - state.lastFrame >= state.frameInterval, let callback = state.onFrame else { return nil }
            state.processing = true; state.lastFrame = now
            return (state.landscape, callback)
        }
        guard let (orientation, callback) = frame else { return }
        guard let data = autoreleasepool(invoking: { encodeFrame(sampleBuffer, orientation: orientation) }) else {
            state.withLockUnchecked { $0.processing = false }; return
        }
        Task { @MainActor [self] in
            await callback(.encoded(data), ScannerPhysicalOrientation(rawValue: orientation) ?? .portrait)
            state.withLockUnchecked { $0.processing = false }
        }
    }

    private static func preferredBackCamera() -> AVCaptureDevice? {
        AVCaptureDevice.default(.builtInTripleCamera, for: .video, position: .back)
            ?? AVCaptureDevice.default(.builtInDualWideCamera, for: .video, position: .back)
            ?? AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
    }

    func updateViewport(_ size: CGSize) {
        guard maimai, size.width > 0, size.height > 0 else { return }
        let changed = state.withLockUnchecked {
            guard $0.viewport != size else { return false }
            $0.viewport = size
            return $0.configured
        }
        if changed {
            queue.async { [self] in
                if let device = (session.inputs.first as? AVCaptureDeviceInput)?.device {
                    configureFieldOfView(device, previewSize: size)
                }
            }
        }
    }

    private func configureFieldOfView(_ videoDevice: AVCaptureDevice, previewSize: CGSize) {
        guard previewSize.width > 0, previewSize.height > 0 else { return }
        let viewportAspect = max(previewSize.width, previewSize.height) / min(previewSize.width, previewSize.height)
        let videoAspect = CGFloat(16.0 / 9.0)
        let aspectFillCropFactor = max(1, viewportAspect / videoAspect)

        let wideCameraZoomFactor: CGFloat
        if videoDevice.isVirtualDevice,
            let wideCameraIndex = videoDevice.constituentDevices.firstIndex(where: {
                $0.deviceType == .builtInWideAngleCamera
            }),
           wideCameraIndex > 0,
           videoDevice.virtualDeviceSwitchOverVideoZoomFactors.indices.contains(wideCameraIndex - 1) {
            wideCameraZoomFactor = CGFloat(
                truncating: videoDevice.virtualDeviceSwitchOverVideoZoomFactors[wideCameraIndex - 1]
            )
        } else {
            wideCameraZoomFactor = 1
        }

        let compensatedZoomFactor = wideCameraZoomFactor / aspectFillCropFactor
        let availableZoomFactor = min(
            max(compensatedZoomFactor, videoDevice.minAvailableVideoZoomFactor),
            videoDevice.maxAvailableVideoZoomFactor
        )

        do {
            try videoDevice.lockForConfiguration()
            videoDevice.videoZoomFactor = availableZoomFactor
            videoDevice.unlockForConfiguration()
        } catch {
            return
        }
    }

    // Keep just the newest pending tenth frame while the previous prediction is running.
    private func captureMaiFrame(_ sample: CMSampleBuffer) {
        let selected = state.withLockUnchecked { state in
            state.frameCount += 1
            return state.enabled && state.analyzing && state.frameCount.isMultiple(of: 10)
        }
        guard selected, let buffer = CMSampleBufferGetImageBuffer(sample) else { return }
        let raw = CIImage(cvPixelBuffer: buffer)
        guard let image = context.createCGImage(raw, from: raw.extent) else { return }
        let start = state.withLockUnchecked { state in
            guard state.enabled && state.analyzing else { return false }
            state.pendingImage = image
            guard !state.processing else { return false }
            state.processing = true
            return true
        }
        guard start else { return }
        Task { @MainActor [self] in
            while let (image, callback) = nextMaiFrame() {
                await callback(.camera(image), .portrait)
            }
        }
    }

    private func nextMaiFrame() -> (CGImage, @MainActor @Sendable (ScanFrame, ScannerPhysicalOrientation) async -> Void)? {
        state.withLockUnchecked { state in
            defer { state.pendingImage = nil }
            guard state.enabled, state.analyzing, let image = state.pendingImage, let callback = state.onFrame else {
                state.processing = false
                return nil
            }
            return (image, callback)
        }
    }

    private func encodeFrame(_ sampleBuffer: CMSampleBuffer, orientation: Int) -> Data? {
        guard let buffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return nil }
        let source = CIImage(cvPixelBuffer: buffer).oriented((ScannerPhysicalOrientation(rawValue: orientation) ?? .portrait).imageOrientation)
        guard let image = context.createCGImage(source, from: source.extent) else { return nil }
        let data = NSMutableData()
        guard let destination = CGImageDestinationCreateWithData(data, UTType.jpeg.identifier as CFString, 1, nil) else { return nil }
        CGImageDestinationAddImage(destination, image, [kCGImageDestinationLossyCompressionQuality: 0.92] as CFDictionary)
        guard CGImageDestinationFinalize(destination) else { return nil }
        return data as Data
    }
}

extension ScannerCameraCapture: AVCapturePhotoCaptureDelegate {
    func takePhoto(orientation: ScannerPhysicalOrientation) async throws -> Data {
        try await withCheckedThrowingContinuation { continuation in
            queue.async { [self] in
                let output = state.withLockUnchecked { $0.photos }
                guard session.isRunning, let connection = output.connection(with: .video),
                      state.withLockUnchecked({ $0.pending == nil }) else {
                    continuation.resume(throwing: ScannerFailure.cameraUnavailable)
                    return
                }
                let angle: CGFloat = switch orientation {
                case .portrait: 90
                case .landscapeLeft: 0
                case .landscapeRight: 180
                }
                if connection.isVideoRotationAngleSupported(angle) { connection.videoRotationAngle = angle }
                state.withLockUnchecked { $0.pending = continuation }
                output.capturePhoto(with: AVCapturePhotoSettings(), delegate: self)
            }
        }
    }

    private func finishPhoto(_ result: Result<Data, Error>) {
        let pending = state.withLockUnchecked {
            defer { $0.pending = nil }
            return $0.pending
        }
        pending?.resume(with: result)
    }

    func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        if let error { finishPhoto(.failure(error)) }
        else if let data = photo.fileDataRepresentation() { finishPhoto(.success(data)) }
        else { finishPhoto(.failure(ScannerFailure.invalidImage)) }
    }

    func photoOutput(_ output: AVCapturePhotoOutput, didFinishCaptureFor settings: AVCaptureResolvedPhotoSettings, error: Error?) {
        if let error { finishPhoto(.failure(error)) }
    }
}
