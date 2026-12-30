import Foundation
import ImageIO

nonisolated enum ScanPhoto {
    @concurrent
    static func tag(_ data: Data, title: String, tags: [String]) async throws -> Data {
        let result = NSMutableData()
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let type = CGImageSourceGetType(source),
              let destination = CGImageDestinationCreateWithData(result, type, 1, nil)
        else { throw ScannerFailure.invalidImage }
        var metadata = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [String: Any] ?? [:]
        var iptc = metadata[kCGImagePropertyIPTCDictionary as String] as? [String: Any] ?? [:]
        iptc[kCGImagePropertyIPTCObjectName as String] = title
        iptc[kCGImagePropertyIPTCCaptionAbstract as String] = title
        iptc[kCGImagePropertyIPTCKeywords as String] = tags
        metadata[kCGImagePropertyIPTCDictionary as String] = iptc
        var tiff = metadata[kCGImagePropertyTIFFDictionary as String] as? [String: Any] ?? [:]
        tiff[kCGImagePropertyTIFFImageDescription as String] = title
        metadata[kCGImagePropertyTIFFDictionary as String] = tiff
        CGImageDestinationAddImageFromSource(destination, source, 0, metadata as CFDictionary)
        guard CGImageDestinationFinalize(destination) else { throw ScannerFailure.invalidImage }
        return result as Data
    }
}
