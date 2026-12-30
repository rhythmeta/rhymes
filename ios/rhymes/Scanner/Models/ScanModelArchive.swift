import Foundation

nonisolated final class ModelDownloadDelegate: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    private let onBytesWritten: @Sendable (Int64) -> Void

    init(onBytesWritten: @escaping @Sendable (Int64) -> Void) {
        self.onBytesWritten = onBytesWritten
    }

    func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didWriteData bytesWritten: Int64,
        totalBytesWritten: Int64,
        totalBytesExpectedToWrite: Int64
    ) {
        onBytesWritten(totalBytesWritten)
    }

    func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didFinishDownloadingTo location: URL
    ) {}
}

nonisolated enum ZipArchiveExtractor {
    static func extract(archiveURL: URL, to destination: URL) throws {
        let data = try Data(contentsOf: archiveURL)
        var offset = 0
        var packageRoot: String?
        while offset + 4 <= data.count {
            let signature = data.uint32(at: offset)
            if signature == 0x02014b50 || signature == 0x06054b50 { break }
            guard signature == 0x04034b50, offset + 30 <= data.count else {
                throw ScanModelError.archive
            }
            let flags = data.uint16(at: offset + 6)
            let method = data.uint16(at: offset + 8)
            let compressedSize = Int(data.uint32(at: offset + 18))
            let nameLength = Int(data.uint16(at: offset + 26))
            let extraLength = Int(data.uint16(at: offset + 28))
            guard flags & 0x08 == 0, method == 0 else {
                throw ScanModelError.archive
            }
            let nameStart = offset + 30
            let payloadStart = nameStart + nameLength + extraLength
            let payloadEnd = payloadStart + compressedSize
            guard payloadEnd <= data.count,
                  let name = String(data: data[nameStart..<(nameStart + nameLength)], encoding: .utf8) else {
                throw ScanModelError.archive
            }
            let components = name.split(separator: "/", omittingEmptySubsequences: true).map(String.init)
            guard !name.hasPrefix("/"),
                  !name.contains("\\"),
                  !components.contains(".."),
                  !components.contains(".") else {
                throw ScanModelError.archive
            }
            guard let root = components.first, root.hasSuffix(".mlpackage") else {
                throw ScanModelError.archive
            }
            if let packageRoot, packageRoot != root {
                throw ScanModelError.archive
            }
            packageRoot = root
            let outputURL = destination.appending(
                path: components.joined(separator: "/"),
                directoryHint: name.hasSuffix("/") ? .isDirectory : .notDirectory)
            if name.hasSuffix("/") {
                try FileManager.default.createDirectory(at: outputURL, withIntermediateDirectories: true)
            } else {
                try FileManager.default.createDirectory(
                    at: outputURL.deletingLastPathComponent(), withIntermediateDirectories: true)
                try Data(data[payloadStart..<payloadEnd]).write(to: outputURL, options: .atomic)
            }
            offset = payloadEnd
        }
        guard packageRoot != nil else { throw ScanModelError.archive }
    }
}

private extension Data {
    nonisolated func uint16(at offset: Int) -> UInt16 {
        UInt16(self[offset]) | UInt16(self[offset + 1]) << 8
    }

    nonisolated func uint32(at offset: Int) -> UInt32 {
        UInt32(uint16(at: offset)) | UInt32(uint16(at: offset + 2)) << 16
    }
}
