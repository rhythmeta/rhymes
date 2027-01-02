import Shared

/// Keep bridged collections for the lifetime of a chart. Both playback and
/// backwards seeks start at the first event that can still be visible.
nonisolated final class ChuniRhythmData {
    let analysis: ChartAnalysis
    let inputs: OngekiInputs?
    let steps: [RhythmStep]
    let lines: [RhythmLine]
    let measureTicks: [Double]
    private let latestEnds: [Double]

    init(_ analysis: ChartAnalysis, inputs: OngekiInputs? = nil) {
        self.inputs = inputs
        self.analysis = analysis
        steps = analysis.steps
        lines = analysis.lines
        measureTicks = analysis.measureTicks.map(\.doubleValue)
        latestEnds = lines.timelineEnds { $0.endMs }
    }

    func upcomingSteps(at position: Double) -> ArraySlice<RhythmStep> {
        steps.timelineSuffix { $0.timeMs < position }
    }

    func activeLines(at position: Double) -> ArraySlice<RhythmLine> {
        let first = latestEnds.timelineSuffix { $0 <= position }.startIndex
        return lines[first...]
    }
}
