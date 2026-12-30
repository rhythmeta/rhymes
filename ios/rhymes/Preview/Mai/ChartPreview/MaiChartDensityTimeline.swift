import SwiftUI

// MARK: - Palette

/// Note-family colours shared by the density legend, the stacked density bars and the rhythm lane.
///
/// They match the stage renderer so the timelines read like the notes on the stage. Holds share the
/// tap fill there, so the legend keeps them apart with yellow, exactly like the Android widget's
/// `DensityColors`.
nonisolated enum MaiChartTimelineColors {
    static let tap = MaiChartConstants.Colors.tapPink
    static let hold = MaiChartConstants.Colors.simultaneousGold
    static let slide = MaiChartConstants.Colors.slideCyan
    static let touch = MaiChartConstants.Colors.touchBlue
    static let breakNote = MaiChartConstants.Colors.breakOrange

    /// Yellow ring that marks a chord (双押) on the rhythm lane.
    static let chordRing = MaiChartColor(argb: 0xFFFF_D400)
}

// MARK: - Density data

/// One bucket of the density timeline.
nonisolated struct MaiChartDensityBucket: Equatable, Sendable {
    /// MaiChart time of the bucket's leading edge.
    var startMs: Double
    var tap: Int = 0
    var hold: Int = 0
    var slide: Int = 0
    var touch: Int = 0
    var breakNote: Int = 0

    /// Notes in this bucket; bar heights are stacked from these five counts.
    var total: Int { tap + hold + slide + touch + breakNote }
}

/// Precomputed density data for the chart timeline: one bucket per 500 ms of chart time.
nonisolated struct MaiChartDensityData: Equatable, Sendable {
    var buckets: [MaiChartDensityBucket]
    var durationMs: Double
    /// Busiest bucket, at least 1; bar heights are normalised against it.
    var maxCount: Int

    /// Buckets `notes` exactly like `MaiChartDensityData.from` on Android: a note counts when its head
    /// time falls inside `0...durationMs` (both bounds inclusive) and it belongs to one of the five
    /// bar families.
    static func make(notes: [MaiChartNote], durationMs: Double, bucketMs: Double = 500) -> MaiChartDensityData {
        // Kotlin returns `maxCount = 1` and no buckets for an empty chart, so the view can bail out
        // instead of dividing by a zero duration.
        guard durationMs > 0, bucketMs > 0 else {
            return MaiChartDensityData(buckets: [], durationMs: durationMs, maxCount: 1)
        }
        let bucketCount = Int((durationMs / bucketMs).rounded(.down)) + 1
        var counts = Array(repeating: [0, 0, 0, 0, 0], count: bucketCount)
        for note in notes {
            guard note.timingMs >= 0, note.timingMs <= durationMs else { continue }
            let index = Int((note.timingMs / bucketMs).rounded(.down))
            guard index >= 0, index < bucketCount else { continue }
            switch note.kind {
            case .tap:
                // Break taps get their own bar so breaks stay readable inside the stack.
                counts[index][note.isBreak ? 4 : 0] += 1
            case .holdStart:
                counts[index][1] += 1
            case .slide:
                counts[index][2] += 1
            case .touch, .touchHoldStart:
                counts[index][3] += 1
            case .holdEnd, .touchHoldEnd:
                // Tails are not note heads; the Kotlin `when` ignores them as well.
                break
            }
        }
        let buckets = counts.indices.map { index in
            MaiChartDensityBucket(
                startMs: Double(index) * bucketMs,
                tap: counts[index][0],
                hold: counts[index][1],
                slide: counts[index][2],
                touch: counts[index][3],
                breakNote: counts[index][4]
            )
        }
        let busiest = buckets.map(\.total).max() ?? 1
        return MaiChartDensityData(buckets: buckets, durationMs: durationMs, maxCount: max(1, busiest))
    }
}

// MARK: - Density timeline

/// Stacked note-density timeline with a seekable playhead, mirroring the Android
/// `MaiChartDensityTimeline` widget.
///
/// Dragging anywhere on the strip seeks, like the Kotlin `awaitEachGesture` / `drag` handler: the
/// touch-down starts the scrub, every following move reports the finger position, and releasing
/// finishes it. A plain tap therefore seeks and commits in one step, which is what the Android
/// widget does too.
struct MaiChartDensityTimeline: View {
    /// Strip height; the Android widget is `52.dp` tall.
    private static let height: CGFloat = 52

    let data: MaiChartDensityData
    let positionMs: Double
    /// Kept for API symmetry with `MaiChartRhythmTimeline`: the Android density strip draws the same
    /// whether the chart is running or paused, so nothing here depends on it.
    let isPlaying: Bool
    let onScrubStart: (Double) -> Void
    let onScrub: (Double) -> Void
    let onScrubEnd: () -> Void

    /// Strip width, needed to turn a touch position into chart time. `Canvas` has no size outside
    /// its renderer, so the gesture reads it from the layout pass instead of a `GeometryReader`.
    @State private var width: CGFloat = 0
    @State private var isScrubbing = false
    /// Mirrors the in-flight drag so a gesture that is cancelled (a system interruption, or another
    /// recogniser taking the touch) still ends the scrub; `DragGesture` has no cancellation callback.
    @GestureState private var isDragging = false
    /// Text sizes come from `sp` values on Android, which follow the system font scale.
    @ScaledMetric(relativeTo: .caption2) private var labelFontSize: CGFloat = 9
    @ScaledMetric(relativeTo: .caption2) private var badgeFontSize: CGFloat = 10

    var body: some View {
        if data.buckets.isEmpty {
            EmptyView()
        } else {
            let labelSize = labelFontSize
            let badgeSize = badgeFontSize
            Canvas { context, size in
                MaiChartDensityPainter.draw(
                    data: data,
                    positionMs: positionMs,
                    labelFontSize: labelSize,
                    badgeFontSize: badgeSize,
                    in: context,
                    size: size
                )
            }
            .frame(height: Self.height)
            .contentShape(.rect)
            .onGeometryChange(for: CGFloat.self) { proxy in
                proxy.size.width
            } action: { newWidth in
                width = newWidth
            }
            .gesture(scrubGesture())
            .onChange(of: isDragging) { wasDragging, dragging in
                if wasDragging, !dragging {
                    finishScrub()
                }
            }
            .accessibilityElement()
            .accessibilityLabel(Text(String(localized: "chart.preview.density.label")))
            .accessibilityValue(Text(ChartDensityPainter.timeText(positionMs)))
            .accessibilityHint(Text(String(localized: "chart.preview.density.hint")))
        }
    }

    /// Port of `Modifier.pointerInput { awaitEachGesture { … } }`. `minimumDistance: 0` makes the
    /// gesture start on touch-down like `awaitFirstDown`, and the first change only reports the
    /// start position so the sequence stays `onScrubStart` → `onScrub…` → `onScrubEnd`.
    private func scrubGesture() -> some Gesture {
        DragGesture(minimumDistance: 0)
            .updating($isDragging) { _, dragging, _ in
                dragging = true
            }
            .onChanged { value in
                guard data.durationMs > 0, width > 0 else { return }
                if isScrubbing {
                    onScrub(seekTime(forX: value.location.x))
                } else {
                    isScrubbing = true
                    onScrubStart(seekTime(forX: value.startLocation.x))
                }
            }
            .onEnded { _ in
                finishScrub()
            }
    }

    /// Kotlin `seek(x) = (x / size.width).coerceIn(0, 1) * durationMs`.
    private func seekTime(forX positionX: CGFloat) -> Double {
        let fraction = min(max(positionX / width, 0), 1)
        return Double(fraction) * data.durationMs
    }

    /// Ends an in-flight scrub exactly once, mirroring the Kotlin `onScrubEnd()` that runs after
    /// `drag()` returns, whether the drag finished or was interrupted.
    private func finishScrub() {
        guard isScrubbing else { return }
        isScrubbing = false
        onScrubEnd()
    }
}

// MARK: - Density legend

/// Coloured key for the density bars.
///
/// The note-type names stay in English in every locale, matching the reference legend, so they are
/// drawn verbatim instead of going through the string catalog.
struct MaiChartDensityLegend: View {
    var body: some View {
        FilterFlowLayout(spacing: 12, rowSpacing: 4, fillsWidth: true) {
            ChartDensityLegendItem(color: MaiChartTimelineColors.tap.color, label: "Tap")
            ChartDensityLegendItem(color: MaiChartTimelineColors.hold.color, label: "Hold")
            ChartDensityLegendItem(color: MaiChartTimelineColors.slide.color, label: "Slide")
            ChartDensityLegendItem(color: MaiChartTimelineColors.touch.color, label: "Touch")
            ChartDensityLegendItem(color: MaiChartTimelineColors.breakNote.color, label: "Break")
        }
    }
}

// MARK: - Density painter

/// Canvas drawing of the density strip, a 1:1 port of the Android widget's `Canvas` block.
nonisolated enum MaiChartDensityPainter {
    private static let barColors: [Color] = [
        MaiChartTimelineColors.tap,
        MaiChartTimelineColors.hold,
        MaiChartTimelineColors.slide,
        MaiChartTimelineColors.touch,
        MaiChartTimelineColors.breakNote
    ].map(\.color)

    static func draw(
        data: MaiChartDensityData,
        positionMs: Double,
        labelFontSize: CGFloat,
        badgeFontSize: CGFloat,
        in context: GraphicsContext,
        size: CGSize
    ) {
        let width = size.width
        let height = size.height
        // Every x below divides by the duration; a chart without one has no buckets, so the view
        // already returned nothing for it.
        guard width > 0, height > 0, data.durationMs > 0 else { return }

        ChartDensityPainter.drawTimeGrid(durationMs: data.durationMs, width: width, height: height,
                                         color: .primary.opacity(0.12), in: context)
        ChartDensityPainter.drawBars(data.buckets, duration: data.durationMs, bucketMs: 500,
                                     maxCount: Double(data.maxCount), colors: barColors, width: width, in: context) {
            ($0.startMs, $0.total, [$0.tap, $0.hold, $0.slide, $0.touch, $0.breakNote])
        }
        ChartDensityPainter.drawTimeLabels(durationMs: data.durationMs, width: width, fontSize: labelFontSize,
                                           color: .secondary, in: context)
        ChartDensityPainter.drawPlayhead(
            duration: data.durationMs,
            positionMs: positionMs,
            width: width,
            height: height,
            fontSize: badgeFontSize,
            primary: .accentColor,
            in: context
        )
    }
}
