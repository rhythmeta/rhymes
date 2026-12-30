import SwiftUI

struct ScannerDetectionOverlay: View {
    let boxes: [RecognizedBox]
    let imageSize: CGSize
    let orientation: ScannerPhysicalOrientation

    var body: some View {
        GeometryReader { proxy in
            let size = proxy.size
            let viewport = orientation == .portrait ? size : CGSize(width: size.height, height: size.width)
            if imageSize.width > 0, imageSize.height > 0 {
                // Match the camera's aspect-fill crop before rotating boxes and text together.
                let scale = max(viewport.width / imageSize.width, viewport.height / imageSize.height)
                let width = imageSize.width * scale
                let height = imageSize.height * scale
                ZStack(alignment: .topLeading) {
                    ForEach(boxes.indices, id: \.self) { index in
                        let box = boxes[index]
                        let rect = CGRect(x: (viewport.width - width) / 2 + box.rect.minX * width,
                                          y: (viewport.height - height) / 2 + box.rect.minY * height,
                                          width: box.rect.width * width, height: box.rect.height * height)
                        Path(rect).stroke(.green, lineWidth: 2)
                        Text(verbatim: "\(box.label) \(Int(box.confidence * 100))%")
                            .font(.caption2.bold()).foregroundStyle(.black)
                            .padding(.horizontal, 4).padding(.vertical, 2)
                            .background(.green, in: .rect(cornerRadius: 3))
                            .position(x: min(max(60, rect.midX), max(60, viewport.width - 60)),
                                      y: min(max(12, rect.minY - 12), max(12, viewport.height - 12)))
                    }
                }
                .frame(width: viewport.width, height: viewport.height, alignment: .topLeading)
                .clipped()
                .rotationEffect(.degrees(90 * Double(orientation.rawValue)))
                .position(x: size.width / 2, y: size.height / 2)
            }
        }
        .allowsHitTesting(false).accessibilityHidden(true)
    }
}
