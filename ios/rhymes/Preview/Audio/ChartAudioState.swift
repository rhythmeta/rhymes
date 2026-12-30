import Foundation

/// State of the preview's music track as seen by the UI (port of Android `ChartAudioState`).
nonisolated enum ChartAudioState: Equatable, Sendable {
    case idle
    case preparing
    /// The decoded track is ready to play; `durationMs` is the decoded track length in milliseconds.
    case ready(durationMs: Double)
    case failed(String)

    var isReady: Bool {
        if case .ready = self { return true }
        return false
    }
}

/// Live download statistics published while fetching a track.
///
/// Mirrors Android `TrackDownloadProgress`; `receivedBytes`/`bytesPerSecond` are bytes (not bits).
nonisolated struct ChartDownloadProgress: Equatable, Sendable {
    var receivedBytes: Int64
    var totalBytes: Int64
    var bytesPerSecond: Int64

    /// Completed percentage, 0...100; 0 while the total size is unknown.
    var percent: Int {
        guard totalBytes > 0 else { return 0 }
        return Int(min(100, max(0, receivedBytes * 100 / totalBytes)))
    }
}
