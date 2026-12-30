import Foundation

nonisolated struct ModelManifestEntry: Codable, Equatable, Sendable {
    let filename: String
    let sha256: String
    let size: Int64

    var valid: Bool {
        (1...100_000_000).contains(size) && sha256.utf8.count == 64 &&
            sha256.utf8.allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
    }
}

nonisolated enum ModelAsset: String, CaseIterable, Sendable {
    case score = "maimaid-v141n.mlpackage.zip"
    case detector = "maimaidetector-v12n.mlpackage.zip"
    case distinguish = "maimaidistinguish-v12.mlpackage.zip"
}

nonisolated enum ScanModelError: String, LocalizedError {
    case archive = "无法解压模型，请重新下载。"
    case manifest = "扫描模型清单无效，请稍后重试。"
    case download = "无法下载扫描模型，请检查网络连接。"
    case integrity = "模型文件校验失败，请重新下载。"

    var errorDescription: String? { L10n.text(rawValue) }
}

nonisolated enum ScanPack: String, CaseIterable, Sendable {
    case maimai, chunithm

    var base: URL {
        URL(string: self == .maimai ? "https://models.rhythmeta.org" : "https://chunithmd-models.rhythmeta.org")!
    }

    var required: Set<String> {
        if self == .maimai { return Set(ModelAsset.allCases.map(\.rawValue)) }
        return Set(["ScoreDetector", "SongDetector"].flatMap { name in
            ["Manifest.json", "Data/com.apple.CoreML/model.mlmodel", "Data/com.apple.CoreML/weights/weight.bin"]
                .map { "\(name).mlpackage/\($0)" }
        })
    }

    func validated(_ entries: [ModelManifestEntry]) throws -> [ModelManifestEntry] {
        guard entries.count == required.count, Set(entries.map(\.filename)) == required,
              entries.allSatisfy(\.valid) else { throw ScanModelError.manifest }
        return entries.sorted { $0.filename < $1.filename }
    }
}

nonisolated struct ScanInstallation: Sendable, Equatable {
    let directory: URL
    let entries: [ModelManifestEntry]
}
