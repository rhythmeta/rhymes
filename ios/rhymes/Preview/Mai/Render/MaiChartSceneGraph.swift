import Foundation

/// Everything the render loop needs that is derived once per chart: the parsed notes, the prepared
/// category lists and culling windows, the beat timeline and the key-press times.
///
/// The Android renderer keyed these caches on object identity; Swift `MaiChart` is a value type, so the
/// stage view creates one scene per parsed chart and the renderer compares `===`.
nonisolated final class MaiChartSceneGraph {
    let chart: MaiChart
    let prepared: MaiPreparedChart
    let progress: MaiChartProgress
    let timeline: MaiTimingTimeline
    let keyPressTimes: [Double]

    /// Total preview length: the reference stops at `measures × beatsPerMeasure + 500 ms`; the chart
    /// already carries one measure of padding on each side, so the last effects get to finish. A
    /// floor of 1.5 s after the final note keeps very short charts watchable.
    let playbackDurationMs: Double

    init(chart: MaiChart) {
        self.chart = chart
        self.progress = MaiChartProgress(notes: chart.notes)
        self.prepared = MaiPreparedChart.build(chart: chart)
        self.timeline = MaiTimingTimeline.fromChart(chart)
        self.keyPressTimes = MaiChartKeyDensity.pressTimes(chart.notes)
        self.playbackDurationMs = max(
            timeline.msFromBeat(Double(chart.measures) * 4.0) + 500.0,
            chart.endTimeMs + 1_500.0
        )
    }
}
