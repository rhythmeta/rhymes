import Foundation
import Shared

// Flatten the shared parser's sealed note types once, outside the render loop.
extension MaiChart {
    init(shared chart: Shared.Chart) throws {
        let designers = Dictionary(uniqueKeysWithValues: chart.designers.map { ($0.key.intValue, $0.value) })
        self.init(title: chart.title, artist: chart.artist, designer: chart.designer, bpm: chart.bpm,
                  level: Dictionary(uniqueKeysWithValues: chart.level.map { ($0.key.intValue, $0.value) }),
                  designers: designers, difficulty: chart.difficulty?.intValue,
                  availableDifficulties: Set(chart.availableDifficulties.map(\.intValue)),
                  measures: Int(chart.measures),
                  notes: try chart.notes.enumerated().map { try MaiChartNote(shared: $0.element, index: $0.offset) },
                  bpmEvents: chart.bpmEvents.map { MaiBpmEvent(timing: $0.timing, bpm: $0.bpm) },
                  divisorEvents: chart.divisorEvents.map { MaiDivisorEvent(timing: $0.timing, divisor: $0.divisor) },
                  firstMs: chart.firstMs?.doubleValue,
                  sheetDesigner: chart.difficulty.flatMap { designers[$0.intValue] } ?? chart.designer)
    }
}

private extension MaiChartNote {
    init(shared note: Shared.ChartNote_, index: Int) throws {
        self.init(kind: .tap, timing: note.timing, timingMs: note.timingMs, measure: Int(note.measure),
                  positionInMeasure: Int(note.positionInMeasure), scale: note.scale, bpm: note.bpm,
                  hasDelayMarker: note.hasDelayMarker)
        id = index
        hiSpeed = note.hiSpeed?.doubleValue
        sourceNoteIndex = note.sourceNoteIndex?.intValue
        switch note {
        case let n as TapNote:
            position = Int(n.position)
            isSameTime = n.isSameTime
            isBreak = n.isBreak
            isStar = n.isStar
            isSpinningStar = n.isSpinningStar
            isEx = n.isEx
        case let n as HoldStartNote:
            kind = .holdStart
            position = Int(n.position)
            duration = n.duration
            isSameTime = n.isSameTime
            isBreakHold = n.isBreakHold
            isEx = n.isEx
        case let n as HoldEndNote:
            kind = .holdEnd
            position = Int(n.position)
            holdStartTiming = n.holdStartTiming
            isSameTime = n.isSameTime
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
            allDurations = n.allDurations.map(\.doubleValue)
            allDurationMs = n.allDurationMs.map(\.doubleValue)
            allDelayMs = n.allDelayMs.map(\.doubleValue)
            allCustomLengths = n.allCustomLengths.map { ($0 as? NSNumber)?.doubleValue }
            isSplitSlide = n.isSplitSlide
            customLength = n.customLength?.doubleValue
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
