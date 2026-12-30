import Foundation
import Shared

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
nonisolated struct MaiChartNote {
    var kind: MaiChartNoteKind

    // Shared by every note class.
    var timing: Double
    var timingMs: Double
    var bpm: Double
    var hiSpeed: Double?
    var simultaneous = false
    var simultaneousSlide = false
    var noExBreakIndex: Int?
    var sourceNoteIndex: Int?

    /// 1-based button position for tap, hold and slide notes; 0 for touch notes.
    var position: Int = 0
    /// Sensor name (`A1`…`E8`, `C`) for touch notes; empty for button notes.
    var touchPosition: String = ""

    // Tap flags.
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
}

nonisolated extension MaiChartNote {
    init(shared note: Shared.ChartNote_, meta: Shared.RenderNoteMeta) throws {
        self.init(kind: .tap, timing: note.timing, timingMs: note.timingMs, bpm: note.bpm)
        simultaneous = meta.simultaneousNoteCount >= 2
        simultaneousSlide = meta.simultaneousSlideCount >= 2
        noExBreakIndex = meta.noExBreakIndex?.intValue
        hiSpeed = note.hiSpeed?.doubleValue
        sourceNoteIndex = meta.sourceNoteIndex?.intValue
        switch note {
        case let n as TapNote:
            position = Int(n.position)
            isBreak = n.isBreak
            isStar = n.isStar
            isSpinningStar = n.isSpinningStar
            isEx = n.isEx
        case let n as HoldStartNote:
            kind = .holdStart
            position = Int(n.position)
            duration = n.duration
            isBreakHold = n.isBreakHold
            isEx = n.isEx
        case let n as HoldEndNote:
            kind = .holdEnd
            position = Int(n.position)
            holdStartTiming = n.holdStartTiming
            isBreakHold = n.isBreakHold
            isEx = n.isEx
        case let n as TouchNote:
            kind = .touch
            touchPosition = n.position
            hasFirework = n.hasFirework
        case let n as TouchHoldStartNote:
            kind = .touchHoldStart
            touchPosition = n.position
            duration = n.duration
            durationMs = n.durationMs
            hasFirework = n.hasFirework
        case let n as TouchHoldEndNote:
            kind = .touchHoldEnd
            touchPosition = n.position
            holdStartTiming = n.holdStartTiming
            hasFirework = n.hasFirework
        case let n as SlideNote:
            kind = .slide
            position = Int(n.position)
            isHeadless = n.isHeadless
            headlessMode = n.headlessMode
            hasTapHead = n.hasTapHead
            isStartBreak = n.isStartBreak
            isEx = n.isEx
            duration = n.duration
            durationMs = n.durationMs
            delayMs = n.delayMs
            allSlideBreaks = n.allSlideBreaks.map(\.boolValue)
            allDurationMs = n.allDurationMs.map(\.doubleValue)
            allDelayMs = n.allDelayMs.map(\.doubleValue)
            isSplitSlide = n.isSplitSlide
            func segment(_ value: Shared.SlideSegment) throws -> MaiSlideSegment {
                guard let type = MaiSlidePathType(rawValue: value.type.notation) else {
                    throw URLError(.cannotParseResponse)
                }
                return MaiSlideSegment(type: type, startPos: Int(value.startPos),
                                       endPos: Int(value.endPos), midPos: value.midPos?.intValue)
            }
            slideSegments = try n.slideSegments.map(segment)
            allSlideSegments = try n.allSlideSegments.map { try $0.map(segment) }
        default: throw URLError(.cannotParseResponse)
        }
    }
}
