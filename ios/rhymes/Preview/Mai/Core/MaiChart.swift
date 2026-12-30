import Foundation
import Shared

/// One scene per parsed chart. Only the timeline and the score lookup need shared objects after setup.
nonisolated final class MaiChart {
    let measures: Int
    let leadInMs: Double
    let notes: [MaiChartNote]
    let bpmEvents: [(timing: Double, bpm: Double)]
    let prepared: MaiPreparedChart
    let timeline: Shared.TimingTimeline
    let progress: Shared.ChartProgress
    let playbackDurationMs: Double
    private let keyPressTimes: [Double]

    init(shared chart: Shared.Chart) throws {
        let source = chart.notes
        let render = Shared.PreparedChart.companion.build(chart: chart)
        notes = try source.map { try MaiChartNote(shared: $0, meta: render.metaOf(note: $0)) }
        prepared = try MaiPreparedChart(render, source: source, notes: notes)
        timeline = Shared.TimingTimeline.companion.fromChart(chart: chart)
        progress = Shared.ChartProgress(notes: source)
        keyPressTimes = Shared.ChartKeyDensity.shared.pressTimes(notes: source).values
        bpmEvents = chart.bpmEvents.map { ($0.timing, $0.bpm) }
        measures = Int(chart.measures)
        leadInMs = chart.leadInMs
        playbackDurationMs = max(timeline.msFromBeat(beat: Double(measures) * 4) + 500, chart.endTimeMs + 1_500)
    }

    func keysPerSecond(at time: Double) -> Int {
        keyPressTimes.completed(at: time) - keyPressTimes.completed(at: time - 1_000)
    }
}
