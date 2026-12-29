import Foundation
import Photos

enum BestImageExport {
    case save, share

    @concurrent static func file(for document: B50ExportDocument) async throws -> URL {
        let data = try await B50ExportCanvas.render(document)
        try Task.checkCancellation()
        return try write(data, prefix: "rhymes-best")
    }

    nonisolated static func write(_ data: Data, prefix: String) throws -> URL {
        let folder = URL.temporaryDirectory.appending(path: "best-posters", directoryHint: .isDirectory)
        let files = FileManager.default
        try files.createDirectory(at: folder, withIntermediateDirectories: true)
        let previous = try files.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.contentModificationDateKey])
        let cutoff = Date.now.addingTimeInterval(-86400)
        for file in previous where file.pathExtension == "webp" {
            if let date = try? file.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate,
               date < cutoff { try? files.removeItem(at: file) }
        }
        let url = folder.appending(path: "\(prefix)-\(UUID()).webp")
        try data.write(to: url, options: .atomic)
        return url
    }

    static func saveToAlbum(_ url: URL) async throws {
        let permission = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard permission == .authorized || permission == .limited else { throw CocoaError(.fileWriteNoPermission) }
        try Task.checkCancellation()
        try await PHPhotoLibrary.shared().performChanges {
            PHAssetCreationRequest.forAsset().addResource(with: .photo, fileURL: url, options: nil)
        }
    }
}
