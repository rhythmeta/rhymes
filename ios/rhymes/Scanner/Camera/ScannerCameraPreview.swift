import AVFoundation
import SwiftUI

struct ScannerCameraPreview: UIViewRepresentable {
    let capture: ScannerCameraCapture
    let enabled: Bool
    let analyzing: Bool
    let landscape: Int
    let qrOnly: Bool
    let onFrame: @MainActor @Sendable (ScanFrame, ScannerPhysicalOrientation) async -> Void
    let onError: @MainActor @Sendable () -> Void

    final class Preview: UIView {
        let capture: ScannerCameraCapture
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
        init(capture: ScannerCameraCapture) {
            self.capture = capture
            super.init(frame: .zero)
            previewLayer.session = capture.session
            previewLayer.videoGravity = .resizeAspectFill
        }
        required init?(coder: NSCoder) { fatalError("init(coder:) is unsupported") }
        override func layoutSubviews() {
            super.layoutSubviews()
            capture.updateViewport(bounds.size)
            if let connection = previewLayer.connection, connection.isVideoRotationAngleSupported(90) {
                connection.videoRotationAngle = 90
            }
        }
    }
    func makeUIView(context: Context) -> Preview { Preview(capture: capture) }
    func updateUIView(_ view: Preview, context: Context) {
        view.capture.update(enabled: enabled, analyzing: analyzing, landscape: landscape, qrOnly: qrOnly,
                            onFrame: onFrame, onError: onError)
    }
    static func dismantleUIView(_ view: Preview, coordinator: ()) { view.capture.stop() }
}
