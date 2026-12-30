import Foundation

/// Category of a parsed chart note. Mirrors the reference engine's note classes.
nonisolated enum MaiChartNoteKind: String, Sendable, CaseIterable {
    case tap
    case holdStart
    case holdEnd
    case slide
    case touch
    case touchHoldStart
    case touchHoldEnd
}

/// Flatten the shared note types once to keep casts out of the render loop.
nonisolated struct MaiChartNote: Identifiable {
    /// Index of this note in `MaiChart.notes`, used as the render-metadata key.
    var id: Int = 0
    var kind: MaiChartNoteKind

    // Shared by every note class.
    var timing: Double
    var timingMs: Double
    var bpm: Double
    var hasDelayMarker: Bool
    var hiSpeed: Double?
    var sourceNoteIndex: Int?

    /// 1-based button position for tap, hold and slide notes; 0 for touch notes.
    var position: Int = 0
    /// Sensor name (`A1`…`E8`, `C`) for touch notes; empty for button notes.
    var touchPosition: String = ""

    // Tap flags.
    var isSameTime: Bool = false
    var isBreak: Bool = false
    var isStar: Bool = false
    var isSpinningStar: Bool = false
    var isEx: Bool = false

    // Hold fields (`duration` is in beats for button holds, `holdStartTiming` only on ends).
    var duration: Double = 0
    var holdStartTiming: Double = 0
    var isBreakHold: Bool = false

    // Touch fields.
    var durationMs: Double = 0
    var hasFirework: Bool = false

    // Slide fields.
    var isHeadless: Bool = false
    var headlessMode: String?
    var hasTapHead: Bool = false
    var isStartBreak: Bool = false
    var allSlideBreaks: [Bool] = []
    var delayMs: Double = 0
    var slideSegments: [MaiSlideSegment] = []
    var allSlideSegments: [[MaiSlideSegment]] = []
    var allDurationMs: [Double] = []
    var allDelayMs: [Double] = []
    var isSplitSlide: Bool = false

    /// Hold length in milliseconds for a button hold start.
    var holdLengthMs: Double { 60_000.0 * duration / bpm }

    /// Whether this note counts as a break for the break counters.
    var isBreakNote: Bool {
        switch kind {
        case .tap: return isBreak
        case .slide: return isStartBreak
        case .holdStart, .holdEnd: return isBreakHold
        default: return false
        }
    }
}
