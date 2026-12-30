import Foundation
import Shared

nonisolated extension Shared.KotlinDoubleArray {
    var values: [Double] { (0..<size).map { get(index: $0) } }
}

nonisolated extension Array where Element == Double {
    func completed(at time: Double) -> Int {
        var lo = 0
        var hi = count
        while lo < hi {
            let mid = (lo + hi) >> 1
            if self[mid] <= time { lo = mid + 1 } else { hi = mid }
        }
        return lo
    }
}

/// Sorted timings plus prefix-maximum end times for binary window culling.
nonisolated struct MaiTimeWindowIndex {
    private let timingMs: [Double]
    private let prefixMaxEndMs: [Double]

    /// Returns the half-open range `[start, end)` of items visible right now.
    func range(nowMs: Double, lookAheadMs: Double) -> Range<Int> {
        let end = timingMs.completed(at: nowMs + lookAheadMs)
        var lo = 0
        var hi = end
        while lo < hi {
            let mid = (lo + hi) >> 1
            if prefixMaxEndMs[mid] < nowMs { lo = mid + 1 } else { hi = mid }
        }
        return lo..<end
    }

    init(_ index: Shared.TimeWindowIndex) {
        timingMs = index.timingMs.values
        prefixMaxEndMs = index.prefixMaxEndMs.values
    }
}

/// Copy the shared draw order and time windows once. Frame rendering reads native arrays only.
nonisolated struct MaiPreparedChart {
    let slides: [MaiChartNote]
    let touches: [MaiChartNote]
    let fireworkTouches: [MaiChartNote]
    let holdEffectNotes: [MaiChartNote]
    let touchHoldNotes: [MaiChartNote]
    let holdEndMap: [String: MaiChartNote]
    let approachGroups: [[MaiChartNote]]
    let layeredHeads: [MaiChartNote]
    let hitEffectNotes: [MaiChartNote]
    let noteCompletionTimes: [Double]
    let breakCompletionTimes: [Double]
    let breakNoExCompletionTimes: [Double]
    let slideIndex: MaiTimeWindowIndex
    let touchIndex: MaiTimeWindowIndex
    let layeredIndex: MaiTimeWindowIndex
    let approachIndex: MaiTimeWindowIndex
    let holdEffectIndex: MaiTimeWindowIndex
    let touchHoldIndex: MaiTimeWindowIndex
    let minHiSpeed: Double

    init(_ render: Shared.PreparedChart, source: [Shared.ChartNote_], notes: [MaiChartNote]) throws {
        // Use the same value equality as PreparedChart.metaOf for duplicate notes.
        let indices = Dictionary(zip(source, notes.indices), uniquingKeysWith: { first, _ in first })
        func native(_ note: Shared.ChartNote_) throws -> MaiChartNote {
            guard let index = indices[note] else { throw URLError(.cannotParseResponse) }
            return notes[index]
        }

        slides = try render.slides.map(native)
        touches = try render.touches.map(native)
        fireworkTouches = try render.fireworkTouches.map(native)
        holdEffectNotes = try render.holdEffectNotes.map(native)
        touchHoldNotes = try render.touchHoldNotes.map(native)
        hitEffectNotes = try render.hitEffectNotes.map(native)
        layeredHeads = try render.layeredHeads.map { try native($0.note) }
        approachGroups = try render.approachGroups.map { group in
            try group.notes.map { try native($0.note) }
        }
        // Format hold keys on the same platform as their lookup (Double descriptions can differ).
        var ends: [String: MaiChartNote] = [:]
        for end in notes where end.kind == .holdEnd {
            ends["\(end.position):\(end.holdStartTiming)"] = end
        }
        holdEndMap = ends
        noteCompletionTimes = render.noteCompletionTimes.values
        breakCompletionTimes = render.breakCompletionTimes.values
        breakNoExCompletionTimes = render.breakNoExCompletionTimes.values
        slideIndex = MaiTimeWindowIndex(render.slideIndex)
        touchIndex = MaiTimeWindowIndex(render.touchIndex)
        layeredIndex = MaiTimeWindowIndex(render.layeredIndex)
        approachIndex = MaiTimeWindowIndex(render.approachIndex)
        holdEffectIndex = MaiTimeWindowIndex(render.holdEffectIndex)
        touchHoldIndex = MaiTimeWindowIndex(render.touchHoldIndex)
        minHiSpeed = render.minHiSpeed
    }
}
