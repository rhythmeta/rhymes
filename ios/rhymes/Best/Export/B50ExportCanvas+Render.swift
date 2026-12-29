import CoreGraphics
import Foundation
import ImageIO
import WebP

nonisolated extension B50ExportCanvas {
    static func image(path: String?) -> CGImage? {
        guard let path, let source = CGImageSourceCreateWithURL(URL(filePath: path) as CFURL, nil) else { return nil }
        return CGImageSourceCreateThumbnailAtIndex(source, 0, [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: 256,
            kCGImageSourceCreateThumbnailWithTransform: true
        ] as CFDictionary)
    }

    func grouped(_ value: Int) -> String {
        value.formatted(.number.grouping(.automatic).locale(Locale(identifier: "en_US")))
    }

    @concurrent static func render(_ document: B50ExportDocument) async throws -> Data {
        let width = Int(B50ExportLayout.outputWidth)
        let scale = B50ExportLayout.outputWidth / B50ExportLayout.width
        let height = Int((document.height * scale).rounded())
        var avatar: CGImage?
        if let url = document.avatarURL {
            if url.isFileURL { avatar = image(path: url.path(percentEncoded: false)) }
            else if let (data, _) = try? await URLSession.shared.data(from: url),
                    let source = CGImageSourceCreateWithData(data as CFData, nil) {
                avatar = CGImageSourceCreateImageAtIndex(source, 0, nil)
            }
        }
        if !document.mai, avatar == nil {
            avatar = image(path: Bundle.main.path(forResource: "chuni_poster_art", ofType: "png"))
        }
        try Task.checkCancellation()
        guard height <= 16383, let context = CGContext(data: nil, width: width, height: height,
            bitsPerComponent: 8, bytesPerRow: width * 4, space: B50ExportPalette.colorSpace,
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { throw CocoaError(.fileWriteUnknown) }
        context.translateBy(x: 0, y: CGFloat(height))
        context.scaleBy(x: scale, y: -scale)
        var canvas = Self(context: context, document: document, avatar: avatar, palette: .init(dark: document.dark))
        canvas.draw()
        try Task.checkCancellation()
        context.flush()
        guard let bytes = context.data else { throw CocoaError(.fileWriteUnknown) }
        let pixels = Data(bytesNoCopy: bytes, count: height * context.bytesPerRow, deallocator: .none)
        return try withExtendedLifetime(context) {
            try WebPEncoder().encode(pixels, format: .rgba, config: .preset(.default, quality: 90),
                originWidth: width, originHeight: height, stride: context.bytesPerRow)
        }
    }
}
