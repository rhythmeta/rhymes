import CoreML
import CryptoKit
import Foundation

actor ScanModelStorage {
    private struct ChuniManifest: Decodable {
        let schemaVersion: Int
        let entries: [ModelManifestEntry]
    }

    private let fs = FileManager.default
    private let pack: ScanPack
    private let root: URL
    private var active: URL { root.appending(path: "active.json") }

    init(_ pack: ScanPack) {
        self.pack = pack
        root = URL.applicationSupportDirectory.appending(path: "scanner/\(pack.rawValue)", directoryHint: .isDirectory)
    }

    func inspect() async throws -> [ModelManifestEntry] {
        let file = pack == .maimai ? "manifest.json" : "ios-v2.json"
        let request = URLRequest(url: pack.base.appending(path: file), cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        let (data, response) = try await URLSession.shared.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw ScanModelError.download }
        let decoder = JSONDecoder()
        if pack == .maimai {
            let entries = try decoder.decode([ModelManifestEntry].self, from: data)
            return try pack.validated(entries.filter { pack.required.contains($0.filename) })
        }
        let manifest = try decoder.decode(ChuniManifest.self, from: data)
        guard manifest.schemaVersion == 1 else { throw ScanModelError.manifest }
        return try pack.validated(manifest.entries)
    }

    private func verify(_ url: URL, _ entry: ModelManifestEntry) throws {
        let data = try Data(contentsOf: url, options: .mappedIfSafe)
        guard data.count == entry.size,
              SHA256.hash(data: data).map({ String(format: "%02x", $0) }).joined() == entry.sha256
        else { throw ScanModelError.integrity }
    }

    func restore() throws -> ScanInstallation? {
        guard fs.fileExists(atPath: active.path) else {
            try? fs.removeItem(at: root)
            return nil
        }
        let id = try JSONDecoder().decode(UUID.self, from: Data(contentsOf: active))
        removeInactive(except: id)
        let directory = root.appending(path: id.uuidString)
        let data = try Data(contentsOf: directory.appending(path: "files.json"))
        let entries = try pack.validated(JSONDecoder().decode([ModelManifestEntry].self, from: data))
        for entry in entries { try verify(directory.appending(path: entry.filename), entry) }
        try prepare(directory)
        return ScanInstallation(directory: directory, entries: entries)
    }

    private func prepare(_ directory: URL) throws {
        let names = pack == .maimai ? ModelAsset.allCases.map(\.rawValue) : ["ScoreDetector", "SongDetector"]
        for name in names {
            try Task.checkCancellation()
            let compiled = directory.appending(path: name + ".mlmodelc")
            if fs.fileExists(atPath: compiled.path), (try? MLModel(contentsOf: compiled)) != nil { continue }
            try? fs.removeItem(at: compiled)
            let temporary = directory.appending(path: UUID().uuidString)
            defer { try? fs.removeItem(at: temporary) }
            let package: URL
            if pack == .maimai {
                try ZipArchiveExtractor.extract(archiveURL: directory.appending(path: name), to: temporary)
                guard let source = try fs.contentsOfDirectory(at: temporary, includingPropertiesForKeys: nil)
                    .first(where: { $0.pathExtension == "mlpackage" }) else { throw ScanModelError.archive }
                package = source
            } else {
                package = directory.appending(path: name + ".mlpackage")
            }
            let output = try MLModel.compileModel(at: package)
            defer { try? fs.removeItem(at: output) }
            try fs.moveItem(at: output, to: compiled)
            _ = try MLModel(contentsOf: compiled)
        }
    }

    func install(_ entries: [ModelManifestEntry], progress: @escaping @Sendable (Int64) -> Void) async throws -> ScanInstallation {
        let entries = try pack.validated(entries)
        let id = UUID()
        let directory = root.appending(path: id.uuidString)
        try fs.createDirectory(at: root, withIntermediateDirectories: true)
        var excluded = root
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try excluded.setResourceValues(values)
        var committed = false
        defer { if !committed { try? fs.removeItem(at: directory) } }
        var bytes: Int64 = 0
        for entry in entries {
            try Task.checkCancellation()
            let path = pack == .maimai ? entry.filename : "files/" + entry.sha256
            let delegate = ModelDownloadDelegate { [bytes] in progress(bytes + min($0, entry.size)) }
            let (temp, response) = try await URLSession.shared.download(from: pack.base.appending(path: path), delegate: delegate)
            defer { try? fs.removeItem(at: temp) }
            guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw ScanModelError.download }
            try verify(temp, entry)
            let dest = directory.appending(path: entry.filename)
            try fs.createDirectory(at: dest.deletingLastPathComponent(), withIntermediateDirectories: true)
            try fs.moveItem(at: temp, to: dest)
            bytes += entry.size
            progress(bytes)
        }
        try prepare(directory)
        try Task.checkCancellation()
        try JSONEncoder().encode(entries).write(to: directory.appending(path: "files.json"), options: .atomic)
        try JSONEncoder().encode(id).write(to: active, options: .atomic)
        committed = true
        removeInactive(except: id)
        return ScanInstallation(directory: directory, entries: entries)
    }

    private func removeInactive(except id: UUID) {
        for url in (try? fs.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? [] {
            if let old = UUID(uuidString: url.lastPathComponent), old != id { try? fs.removeItem(at: url) }
        }
    }

    func clear() throws {
        if fs.fileExists(atPath: root.path) { try fs.removeItem(at: root) }
    }
}
