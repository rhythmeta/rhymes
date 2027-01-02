import SwiftUI
import Shared

/// Stacked note-density strip with a seekable playhead: the SwiftUI port of the Android
/// `ChuniChartDensityTimeline` and the reference iOS density timeline.
///
/// Bars are stacked bottom-up in note-family order (tap, hold, slide, air, flick) on a 30 s grid.
/// Dragging or tapping anywhere on the strip seeks, mirroring the Kotlin pointer handler:
/// touch-down calls `onScrubStart`, every position (including the down position) calls `onScrub`,
/// and releasing or cancelling calls `onScrubEnd` exactly once. A plain tap therefore reports
/// start, scrub and end in order, so the strip seeks even if the caller only moves the playhead
/// on `onScrub`.
struct ChuniChartDensityTimeline: View {
    /// Strip height; the Android widget is `52.dp` tall.
    static let height: CGFloat = 52

    let data: ChartDensityData
    let inputs: OngekiInputs?
    let positionMs: Double
    let onScrubStart: (Double) -> Void
    let onScrub: (Double) -> Void
    let onScrubEnd: () -> Void
    /// Disables seeking, for example while the audio is still loading.
    let enabled: Bool
    /// Fullscreen presentation: labels and grid turn white for the dark stage backdrop.
    let onDarkBackground: Bool

    @Environment(\.colorScheme) private var colorScheme
    /// Strip width, needed to turn a touch position into chart time. `Canvas` has no size outside
    /// its renderer, so the gesture reads it from the layout pass instead of a `GeometryReader`.
    @State private var width: CGFloat = 0
    @State private var isScrubbing = false
    /// Mirrors the in-flight drag so a gesture that is cancelled still ends the scrub;
    /// `DragGesture` has no cancellation callback.
    @GestureState private var isDragging = false
    /// The Android labels are `9.sp` / `10.sp` and follow the system font scale.
    @ScaledMetric(relativeTo: .caption2) private var labelFontSize: CGFloat = 9
    @ScaledMetric(relativeTo: .caption2) private var badgeFontSize: CGFloat = 10

    init(
        data: ChartDensityData, inputs: OngekiInputs? = nil,
        positionMs: Double,
        onScrubStart: @escaping (Double) -> Void,
        onScrub: @escaping (Double) -> Void,
        onScrubEnd: @escaping () -> Void,
        enabled: Bool = true,
        onDarkBackground: Bool = false
    ) {
        self.data = data
        self.inputs = inputs
        self.positionMs = positionMs
        self.onScrubStart = onScrubStart
        self.onScrub = onScrub
        self.onScrubEnd = onScrubEnd
        self.enabled = enabled
        self.onDarkBackground = onDarkBackground
    }

    var body: some View {
        if data.durationMs > 0 {
            ChuniDensityBackground(data: data, inputs: inputs, identity: inputs.map(ObjectIdentifier.init) ?? ObjectIdentifier(data), labelSize: labelFontSize, scheme: colorScheme,
                                   onDarkBackground: onDarkBackground)
            .equatable()
            .overlay {
                Canvas { context, size in
                    ChartDensityPainter.drawPlayhead(
                        duration: data.durationMs, positionMs: positionMs, width: size.width, height: size.height,
                        fontSize: badgeFontSize, primary: ChuniChartTimelineColors.primary(for: colorScheme),
                        in: context
                    )
                }
            }
            .frame(maxWidth: .infinity)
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
            .onChange(of: enabled) { _, isEnabled in
                if !isEnabled {
                    finishScrub()
                }
            }
            .accessibilityElement()
            .accessibilityLabel(Text("谱面预览"))
            .accessibilityValue(Text(verbatim: ChartDensityPainter.timeText(clampedPosition)))
        }
    }

    /// Playhead position clamped to the chart, as the painter clamps it.
    private var clampedPosition: Double {
        guard data.durationMs > 0 else { return 0 }
        return min(max(positionMs, 0), data.durationMs)
    }

    /// Port of `Modifier.pointerInput { awaitEachGesture { ... } }`. `minimumDistance: 0` starts
    /// the gesture on touch-down like `awaitFirstDown`.
    private func scrubGesture() -> some Gesture {
        DragGesture(minimumDistance: 0)
            .updating($isDragging) { _, dragging, _ in
                dragging = true
            }
            .onChanged { value in
                guard enabled, data.durationMs > 0, width > 0 else { return }
                if isScrubbing {
                    onScrub(seekTime(forX: value.location.x))
                } else {
                    isScrubbing = true
                    // Report the down position first, then the current position, so a tap that
                    // never moves still delivers a seek value through `onScrub`.
                    onScrubStart(seekTime(forX: value.startLocation.x))
                    onScrub(seekTime(forX: value.location.x))
                }
            }
            .onEnded { value in
                if !isScrubbing, enabled, data.durationMs > 0, width > 0 {
                    // A tap that never delivered a drag update still seeks: start -> scrub -> end.
                    isScrubbing = true
                    onScrubStart(seekTime(forX: value.startLocation.x))
                    onScrub(seekTime(forX: value.location.x))
                }
                finishScrub()
            }
    }

    /// Kotlin `seek(x) = (x / size.width).coerceIn(0, 1) * durationMs`.
    private func seekTime(forX positionX: CGFloat) -> Double {
        let fraction = min(max(positionX / width, 0), 1)
        return Double(fraction) * data.durationMs
    }

    /// Ends an in-flight scrub exactly once, whether the drag finished or was cancelled.
    private func finishScrub() {
        guard isScrubbing else { return }
        isScrubbing = false
        onScrubEnd()
    }
}

// The grid, labels and all density buckets are independent of playback.
private struct ChuniDensityBackground: View, Equatable {
    let data: ChartDensityData
    let inputs: OngekiInputs?
    let identity: ObjectIdentifier
    let labelSize: CGFloat
    let scheme: ColorScheme
    let onDarkBackground: Bool

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.identity == rhs.identity && lhs.labelSize == rhs.labelSize && lhs.scheme == rhs.scheme
            && lhs.onDarkBackground == rhs.onDarkBackground
    }

    var body: some View {
        Canvas { context, size in
            ChuniChartDensityPainter.drawBackground(
                data: data, inputs: inputs, labelFontSize: labelSize, colorScheme: scheme,
                onDarkBackground: onDarkBackground, in: context, size: size
            )
        }
    }
}

// MARK: - Density painter

/// Canvas drawing of the density strip, a 1:1 port of the Android widget's `Canvas` block.
nonisolated enum ChuniChartDensityPainter {
    /// Stack order, bottom-up: tap, hold, slide, air, flick.
    static let barColors = ChuniChartTimelineColors.densityStack.map(\.color)

    static func drawBackground(
        data: ChartDensityData, inputs: OngekiInputs?,
        labelFontSize: CGFloat,
        colorScheme: ColorScheme,
        onDarkBackground: Bool,
        in context: GraphicsContext,
        size: CGSize
    ) {
        let width = size.width
        let height = size.height
        let duration = data.durationMs
        guard width > 0, height > 0, duration > 0, duration.isFinite else { return }

        let muted = ChuniChartTimelineColors.muted(for: colorScheme, onDarkBackground: onDarkBackground)
        let grid = ChuniChartTimelineColors.densityGrid(for: colorScheme, onDarkBackground: onDarkBackground)

        ChartDensityPainter.drawTimeGrid(durationMs: duration, width: width, height: height, color: grid, in: context)
        let bucket = ChartDensityData.companion.BUCKET_MS
        if let inputs {
            ChartDensityPainter.drawBars(Array(inputs.buckets.enumerated()), duration: duration, bucketMs: bucket,
                maxCount: Double(data.maxCount), colors: OngekiInputs.palette.map(\.color), width: width, in: context) {
                (Double($0.offset) * bucket, $0.element.reduce(0, +), $0.element)
            }
        } else {
            ChartDensityPainter.drawBars(data.buckets, duration: duration, bucketMs: bucket,
                                         maxCount: Double(data.maxCount), colors: barColors, width: width, in: context) {
                ($0.startMs, Int($0.total), [Int($0.tap), Int($0.hold), Int($0.slide), Int($0.air), Int($0.flick)])
            }
        }
        ChartDensityPainter.drawTimeLabels(durationMs: duration, width: width, fontSize: labelFontSize, color: muted, in: context)
    }
}
