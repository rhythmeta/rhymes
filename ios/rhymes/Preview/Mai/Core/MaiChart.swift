import Foundation

/// BPM change event.
nonisolated struct MaiBpmEvent: Sendable {
    var timing: Double
    var bpm: Double
}

/// Time-signature divisor change event.
nonisolated struct MaiDivisorEvent: Sendable {
    var timing: Double
    var divisor: Double
}

/// Chart fields consumed by the native preview.
nonisolated struct MaiChart {
    var bpm: Double
    var measures: Int
    var notes: [MaiChartNote]
    var bpmEvents: [MaiBpmEvent]
    var divisorEvents: [MaiDivisorEvent]

    /// Total playable length in ms, including hold tails and slide paths.
    var endTimeMs: Double {
        var maxTimingMs = 0.0
        for note in notes {
            let end: Double
            switch note.kind {
            case .holdStart:
                end = note.timingMs + note.holdLengthMs
            case .touchHoldStart:
                end = note.timingMs + note.durationMs
            case .slide:
                var pathEnd = note.timingMs
                let count = max(note.allSlideSegments.count, 1)
                for index in 0..<count {
                    let delay = index < note.allDelayMs.count ? note.allDelayMs[index] : note.delayMs
                    let duration = index < note.allDurationMs.count ? note.allDurationMs[index] : note.durationMs
                    let candidate = note.timingMs + delay + duration
                    if candidate > pathEnd { pathEnd = candidate }
                }
                end = pathEnd
            default:
                end = note.timingMs
            }
            if end > maxTimingMs { maxTimingMs = end }
        }
        return maxTimingMs
    }

    /// One measure of lead-in at the chart's initial BPM.
    var leadInMs: Double { 60_000.0 * 4.0 / bpm }
}
