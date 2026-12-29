import CoreGraphics
import Foundation
import SwiftUI

/// Shared helpers: position mapping, approach timing and color math.
nonisolated class MaiBasePainter {
    let context: MaiRenderContext

    var fillPaint = MaiChartPaint()
    var strokePaint: MaiChartPaint = {
        var paint = MaiChartPaint()
        paint.style = .stroke
        return paint
    }()

    init(_ context: MaiRenderContext) {
        self.context = context
    }

    // MARK: - Positions

    func mirrorTouchPosition(_ position: String) -> String {
        MaiTouchGeometry.mirrorTouchSensor(position, context.config.mirrorMode)
    }

    /// Canvas-space angle of a button (already mirrored).
    func buttonAngle(_ position: Int) -> Double {
        context.config.mirrorMode.buttonAngle(position)
    }

    func buttonPosition(_ position: Int) -> MaiChartPoint {
        let angle = buttonAngle(position)
        return MaiChartPoint(
            Double(context.centerX) + cos(angle) * Double(context.radius),
            Double(context.centerY) + sin(angle) * Double(context.radius)
        )
    }

    func touchPosition(_ position: String) -> MaiChartPoint {
        MaiTouchGeometry.sensorPoint(
            position,
            centerX: Double(context.centerX),
            centerY: Double(context.centerY),
            radius: Double(context.radius),
            mirrorMode: context.config.mirrorMode
        )
    }

    // MARK: - Timing

    func approachTimeMs() -> Double {
        let config = context.config
        if config.alwaysKeepHiSpeed {
            return MaiChartConstants.baseApproachTimeMs / (config.hiSpeed / config.playbackSpeed)
        }
        return MaiChartConstants.baseApproachTimeMs / config.hiSpeed
    }

    func noteApproachTimeMs(_ hiSpeed: Double?) -> Double {
        let magnitude = abs(hiSpeed ?? 1.0)
        return approachTimeMs() / (magnitude > 0 ? magnitude : 1.0)
    }

    func noteApproachDir(_ hiSpeed: Double?) -> Double {
        (hiSpeed ?? 1.0) < 0 ? -1.0 : 1.0
    }

    func scaleByRadius(_ ratio: Double) -> Float {
        Float(ratio * Double(context.radius))
    }

    func distanceToCenter(_ x: Double, _ y: Double) -> Double {
        ((x - Double(context.centerX)) * (x - Double(context.centerX))
            + (y - Double(context.centerY)) * (y - Double(context.centerY))).squareRoot()
    }

    func durationToMs(_ duration: Double, bpm: Double) -> Double {
        60_000.0 * duration / bpm
    }

    // MARK: - Colors

    /// Beat-based coloring: 1/1, 1/2, 1/4 and (extended) 1/8, 1/6.
    func ddrColor(_ timing: Double) -> MaiChartColor? {
        guard context.config.ddrColorMode else { return nil }
        let epsilon = 0.001
        let fractional = abs(timing.truncatingRemainder(dividingBy: 1.0))
        if fractional < epsilon || fractional > 1 - epsilon { return MaiChartConstants.Colors.ddrRed }
        let half = abs(timing.truncatingRemainder(dividingBy: 0.5))
        if !(half >= epsilon && half <= 0.499) { return MaiChartConstants.Colors.ddrBlue }
        let quarter = abs(timing.truncatingRemainder(dividingBy: 0.25))
        if !(quarter >= epsilon && quarter <= 0.249) { return MaiChartConstants.Colors.ddrYellow }
        if context.config.ddrColorExtended {
            let eighth = abs(timing.truncatingRemainder(dividingBy: 0.125))
            if !(eighth >= epsilon && eighth <= 0.124) { return MaiChartConstants.Colors.ddrOrange }
            let sixth = 1.0 / 6.0
            let sixthRemainder = abs(timing.truncatingRemainder(dividingBy: sixth))
            if sixthRemainder < epsilon || sixthRemainder > sixth - epsilon {
                return MaiChartConstants.Colors.ddrCyan
            }
        }
        return MaiChartConstants.Colors.ddrGreen
    }

    /// Ring colors [light end, dark end] with priority DDR > break > simultaneous > tap.
    func gradientColors(ddr: MaiChartColor?, isBreak: Bool, isSimultaneous: Bool) -> [MaiChartColor] {
        if let ddr {
            return [ddr, mixColor(ddr, MaiChartConstants.Colors.black, MaiChartConstants.ddrDarkenRatio)]
        }
        if isBreak {
            return [MaiChartConstants.Colors.breakGradientStart, MaiChartConstants.Colors.breakGradientEnd]
        }
        if isSimultaneous {
            return [MaiChartConstants.Colors.simultaneousGradientStart, MaiChartConstants.Colors.simultaneousGradientEnd]
        }
        return [MaiChartConstants.Colors.tapGradientStart, MaiChartConstants.Colors.tapGradientEnd]
    }

    func mixColor(_ from: MaiChartColor, _ target: MaiChartColor, _ amount: Double) -> MaiChartColor {
        func mix(_ a: Double, _ b: Double) -> Double { a + (b - a) * amount }
        return MaiChartColor(
            red: mix(from.red, target.red),
            green: mix(from.green, target.green),
            blue: mix(from.blue, target.blue),
            alpha: from.alpha
        )
    }

    func scaleBrightness(_ color: MaiChartColor, _ factor: Double) -> MaiChartColor {
        MaiChartColor(
            red: (color.red * factor).clampedToUnit,
            green: (color.green * factor).clampedToUnit,
            blue: (color.blue * factor).clampedToUnit,
            alpha: color.alpha
        )
    }

    func applyColor(_ paint: inout MaiChartPaint, _ color: MaiChartColor, alpha: Double = 1) {
        paint.shading = nil
        paint.color = color
        paint.alpha = alpha.clampedToUnit
    }

    func strokeSettings(_ width: Float, _ cap: CGLineCap, _ join: CGLineJoin) {
        strokePaint.strokeWidth = CGFloat(width)
        strokePaint.strokeCap = cap
        strokePaint.strokeJoin = join
    }

    func noteStrokeWidth() -> Float {
        scaleByRadius(MaiChartConstants.noteStrokeWidthRatio)
    }

    // MARK: - Paths

    /// Appends a circular arc, connecting from the current path point like `ctx.arc`.
    func arcTo(_ path: inout Path, cx: Float, cy: Float, radius: Float,
               startDeg: Float, sweepDeg: Float) {
        path.addArc(
            center: CGPoint(x: Double(cx), y: Double(cy)),
            radius: Double(radius),
            startAngle: .degrees(Double(startDeg)),
            endAngle: .degrees(Double(startDeg + sweepDeg)),
            clockwise: sweepDeg < 0
        )
    }

    /// Circular path built from explicit line segments: hardware canvases tessellate large path
    /// arcs too coarsely (visible facets on tap rings), so circles are emitted as dense polygons at
    /// a fixed angular step instead.
    func circlePath(cx: Float, cy: Float, radius: Float) -> Path {
        var path = Path()
        let segments = max(32, Int(ceil(Double(radius))))
        for index in 0...segments {
            let angle = Double.pi * 2 * Double(index) / Double(segments)
            let x = Double(cx) + cos(angle) * Double(radius)
            let y = Double(cy) + sin(angle) * Double(radius)
            if index == 0 {
                path.move(to: CGPoint(x: x, y: y))
            } else {
                path.addLine(to: CGPoint(x: x, y: y))
            }
        }
        path.closeSubpath()
        return path
    }

    func arcPath(cx: Float, cy: Float, radius: Float, startDeg: Float, sweepDeg: Float) -> Path {
        if abs(sweepDeg) >= 359.9 {
            return circlePath(cx: cx, cy: cy, radius: radius)
        }
        var path = Path()
        let startRad = Double(startDeg) * Double.pi / 180
        path.move(to: CGPoint(
            x: Double(cx) + cos(startRad) * Double(radius),
            y: Double(cy) + sin(startRad) * Double(radius)
        ))
        appendArc(&path, cx: cx, cy: cy, radius: radius, startDeg: startDeg, sweepDeg: sweepDeg)
        // No close: a stroked arc must not gain a chord between its endpoints.
        return path
    }

    /// Appends a polygonal arc in degrees, connecting from the current point.
    func appendArc(_ path: inout Path, cx: Float, cy: Float, radius: Float,
                   startDeg: Float, sweepDeg: Float) {
        let steps = max(2, Int(ceil(abs(sweepDeg) / 7.5)))
        let start = Double(startDeg) * Double.pi / 180
        let sweep = Double(sweepDeg) * Double.pi / 180
        for index in 0...steps {
            let angle = start + sweep * Double(index) / Double(steps)
            let x = Double(cx) + cos(angle) * Double(radius)
            let y = Double(cy) + sin(angle) * Double(radius)
            path.addLine(to: CGPoint(x: x, y: y))
        }
    }

    /// Angle difference in (-π, π], matching the reference helper.
    func angleDelta(_ a: Double, _ b: Double) -> Double {
        var delta = (b - a).truncatingRemainder(dividingBy: Double.pi * 2)
        if delta > Double.pi { delta -= Double.pi * 2 }
        if delta < -Double.pi { delta += Double.pi * 2 }
        return delta
    }

    func lerpAngle(_ a: Double, _ b: Double, _ t: Double) -> Double {
        a + angleDelta(a, b) * t
    }

    func slideTrackAppearance(_ note: MaiChartNote, currentTimeMs: Double, isWifi: Bool) -> MaiSlideTrackAppearance {
        MaiSlideAppearance.trackAppearance(
            noteTimeMs: note.timingMs,
            approachTimeMs: noteApproachTimeMs(note.hiSpeed),
            slideDelay: context.config.slideDelay,
            currentTimeMs: currentTimeMs,
            isWifi: isWifi
        )
    }
}

extension Double {
    /// Clamp into 0...1 for color channels.
    nonisolated var clampedToUnit: Double { Swift.min(1, Swift.max(0, self)) }
}
