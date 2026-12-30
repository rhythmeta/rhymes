import SwiftUI

nonisolated enum ChartDensityPainter {
    /// Grid line and time-label interval, `markerIntervalMs` in Kotlin.
    static let markerIntervalMs: Double = 30_000
    static let barsTop: CGFloat = 14
    static let barsHeight: CGFloat = 32
    /// Bars grow upwards from this line (`barsTop + barsHeight`).
    static var barsBottom: CGFloat { barsTop + barsHeight }
    static let markerTop: CGFloat = 12
    static let labelBaseline: CGFloat = 10
    static let minBarHeight: CGFloat = 2
    static let minBarWidth: CGFloat = 1
    static let gridLineWidth: CGFloat = 1
    static let gridDash: [CGFloat] = [2, 2]
    static let playheadWidth: CGFloat = 2
    static let badgeHeight: CGFloat = 16
    static let badgeTextPadding: CGFloat = 8
    static let badgeCornerRadius: CGFloat = 4

    /// `m:ss` chart time, the Kotlin `formatDensityTime`.
    static func timeText(_ timeMs: Double) -> String {
        let totalSeconds = max(Int(timeMs / 1000), 0)
        let minutes = totalSeconds / 60
        let seconds = totalSeconds % 60
        // Zero-padded by hand so the label keeps ASCII digits in every locale, like `padStart`.
        return "\(minutes):\(seconds < 10 ? "0" : "")\(seconds)"
    }

    /// 30 s grid lines behind the bars.
    static func drawTimeGrid(
        durationMs: Double,
        width: CGFloat,
        height: CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var path = Path()
        var markerMs = markerIntervalMs
        while markerMs < durationMs {
            let lineX = CGFloat(markerMs / durationMs) * width
            path.move(to: CGPoint(x: lineX, y: markerTop))
            path.addLine(to: CGPoint(x: lineX, y: height))
            markerMs += markerIntervalMs
        }
        guard !path.isEmpty else { return }
        context.stroke(
            path,
            with: .color(color),
            style: StrokeStyle(lineWidth: gridLineWidth, dash: gridDash)
        )
    }

    /// Accumulate one path per note family in the same order as the legend.
    static func drawBars<Bucket>(
        _ buckets: [Bucket], duration: Double, bucketMs: Double, maxCount: Double,
        colors: [Color], width: CGFloat, in context: GraphicsContext,
        values: (Bucket) -> (startMs: Double, total: Int, segments: [Int])
    ) {
        guard duration > 0, maxCount > 0 else { return }
        let bucketWidth = max(minBarWidth, CGFloat(bucketMs / duration) * width)
        var paths = [Path](repeating: Path(), count: colors.count)
        for bucket in buckets {
            let (startMs, total, segments) = values(bucket)
            guard total > 0 else { continue }
            let left = CGFloat(startMs / duration) * width
            let barHeight = max(minBarHeight, CGFloat(Double(total) / maxCount) * barsHeight)
            var stackBottom = barsBottom
            for index in segments.indices {
                let count = segments[index]
                guard count > 0 else { continue }
                let segmentHeight = barHeight * CGFloat(count) / CGFloat(total)
                paths[index].addRect(
                    CGRect(x: left, y: stackBottom - segmentHeight, width: bucketWidth, height: segmentHeight)
                )
                stackBottom -= segmentHeight
            }
        }
        for index in colors.indices where !paths[index].isEmpty {
            context.fill(paths[index], with: .color(colors[index]))
        }
    }

    /// Time labels, edge-clamped like the reference: the first label is left-aligned, the last one
    /// right-aligned, everything in between is centred on its grid line.
    static func drawTimeLabels(
        durationMs: Double,
        width: CGFloat,
        fontSize: CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var labelMs = 0.0
        while labelMs <= durationMs {
            let text = timeText(labelMs)
            let textWidth = ChartTimelineText.width(text, size: fontSize, in: context)
            let labelX: CGFloat
            if labelMs == 0 {
                labelX = 0
            } else if labelMs >= durationMs {
                labelX = width - textWidth
            } else {
                labelX = CGFloat(labelMs / durationMs) * width - textWidth / 2
            }
            ChartTimelineText.draw(
                text,
                left: labelX,
                baseline: labelBaseline,
                size: fontSize,
                color: color,
                in: context
            )
            labelMs += markerIntervalMs
        }
    }

    /// Playhead line plus its current-time badge, clamped to the strip.
    static func drawPlayhead(
        duration: Double,
        positionMs: Double,
        width: CGFloat,
        height: CGFloat,
        fontSize: CGFloat,
        primary: Color,
        in context: GraphicsContext
    ) {
        guard duration > 0 else { return }
        let playhead = min(max(positionMs, 0), duration)
        let playheadX = CGFloat(playhead / duration) * width

        var line = Path()
        line.move(to: CGPoint(x: playheadX, y: markerTop))
        line.addLine(to: CGPoint(x: playheadX, y: height))
        context.stroke(
            line,
            with: .color(primary),
            style: StrokeStyle(lineWidth: playheadWidth, lineCap: .butt)
        )

        let text = timeText(playhead)
        let textWidth = ChartTimelineText.width(text, size: fontSize, in: context)
        let badgeWidth = textWidth + badgeTextPadding
        let badgeLeft = min(max(playheadX - badgeWidth / 2, 0), max(width - badgeWidth, 0))
        let badge = Path(
            roundedRect: CGRect(x: badgeLeft, y: 0, width: badgeWidth, height: badgeHeight),
            cornerRadius: badgeCornerRadius
        )
        context.fill(badge, with: .color(primary))
        ChartTimelineText.drawCentered(
            text,
            center: CGPoint(x: badgeLeft + badgeWidth / 2, y: badgeHeight / 2),
            size: fontSize,
            color: .white,
            in: context
        )
    }
}

// MARK: - Timeline text

/// Small text drawing shared by both timeline canvases.
///
/// `GraphicsContext` only places text by anchor, while the Android widgets place it by baseline
/// (`drawText(text, x, baselineY, paint)`), so these helpers resolve the text first, measure it,
/// and offset the draw by its first baseline to land the glyphs on the same rows as the reference.
nonisolated enum ChartTimelineText {
    /// Generous single-line proposal for measurement; both widgets only draw short labels.
    private static let measurementBox = CGSize(width: 4096, height: 4096)

    /// Width of `text`, the equivalent of Android `Paint.measureText`.
    static func width(_ text: String, size: CGFloat, in context: GraphicsContext) -> CGFloat {
        context.resolve(makeText(text, size: size)).measure(in: measurementBox).width
    }

    /// Draws `text` with its baseline on `baseline` and its left edge on `left`.
    static func draw(
        _ text: String,
        left: CGFloat,
        baseline: CGFloat,
        size: CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var resolved = context.resolve(makeText(text, size: size))
        resolved.shading = .color(color)
        let firstBaseline = resolved.firstBaseline(in: measurementBox)
        context.draw(resolved, at: CGPoint(x: left, y: baseline - firstBaseline), anchor: .topLeading)
    }

    /// Draws `text` centred on `center`, for the places where the Android paint is centre-aligned.
    static func drawCentered(
        _ text: String,
        center: CGPoint,
        size: CGFloat,
        color: Color,
        in context: GraphicsContext
    ) {
        var resolved = context.resolve(makeText(text, size: size))
        resolved.shading = .color(color)
        context.draw(resolved, at: center, anchor: .center)
    }

    private static func makeText(_ text: String, size: CGFloat) -> Text {
        // `verbatim:` because these strings are chart data (times, divisors) or invariant labels.
        Text(verbatim: text).font(.system(size: size))
    }
}
