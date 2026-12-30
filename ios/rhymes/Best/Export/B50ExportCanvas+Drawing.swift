import CoreGraphics
import CoreText
import Foundation

nonisolated protocol PosterDrawing {
    var context: CGContext { get }
    var typography: B50ExportTypography { get set }
}

nonisolated extension B50ExportCanvas: PosterDrawing {}

nonisolated extension PosterDrawing {
    mutating func measure(_ value: String, size: CGFloat, weight: Int = 400, tracking: CGFloat = 0) -> CGFloat {
        typography.measure(value, size: size, weight: weight, tracking: tracking)
    }

    mutating func inkBounds(_ value: String, size: CGFloat, weight: Int) -> CGRect {
        typography.inkBounds(value, size: size, weight: weight)
    }

    mutating func text(
        _ value: String, x positionX: CGFloat, baseline: CGFloat, size: CGFloat, color: CGColor,
        weight: Int = 400, alignment: B50ExportTextAlignment = .left, tracking: CGFloat = 0,
        maxWidth: CGFloat? = nil, gradient: [CGColor]? = nil, stops: [CGFloat]? = nil, vertical: Bool = false
    ) {
        guard maxWidth == nil || (maxWidth ?? 0) > 0 else { return }
        var line = typography.makeLine(value, size: size, color: color, weight: weight, tracking: tracking)
        if let maxWidth, CTLineGetTypographicBounds(line, nil, nil, nil) > maxWidth {
            let token = typography.makeLine("…", size: size, color: color, weight: weight)
            guard let truncated = CTLineCreateTruncatedLine(line, Double(maxWidth), .end, token) else { return }
            line = truncated
        }
        let width = CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil))
        let left = switch alignment {
        case .right: positionX - width
        case .center: positionX - width / 2
        case .left: positionX
        }
        context.saveGState()
        context.translateBy(x: left, y: baseline)
        context.scaleBy(x: 1, y: -1)
        context.textMatrix = .identity
        context.textPosition = .zero
        if let gradient, let shading = CGGradient(
            colorsSpace: B50ExportPalette.colorSpace, colors: gradient as CFArray, locations: stops
        ) {
            context.setTextDrawingMode(.clip)
            CTLineDraw(line, context)
            context.drawLinearGradient(
                shading, start: CGPoint(x: 0, y: stops == nil ? size * 0.9 : 0), end: CGPoint(x: vertical ? 0 : max(width, 1), y: 0),
                options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
            )
        } else {
            CTLineDraw(line, context)
        }
        context.restoreGState()
    }

    func roundedRect(_ rect: CGRect, color: CGColor, radius: CGFloat = 0) {
        context.setFillColor(color)
        context.addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
        context.fillPath()
    }

    func circle(x positionX: CGFloat, y positionY: CGFloat, radius: CGFloat, color: CGColor) {
        context.setFillColor(color)
        context.fillEllipse(in: CGRect(
            x: positionX - radius, y: positionY - radius, width: radius * 2, height: radius * 2
        ))
    }

    func line(from: CGPoint, to end: CGPoint, color: CGColor, width: CGFloat = 1) {
        context.setStrokeColor(color)
        context.setLineWidth(width)
        context.move(to: from)
        context.addLine(to: end)
        context.strokePath()
    }

    func drawImage(_ image: CGImage, in rect: CGRect, radius: CGFloat) {
        context.saveGState()
        context.addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
        context.clip()
        let scale = max(rect.width / CGFloat(image.width), rect.height / CGFloat(image.height))
        context.interpolationQuality = .high
        context.translateBy(x: rect.midX, y: rect.midY)
        context.scaleBy(x: scale, y: -scale)
        context.draw(image, in: CGRect(x: -CGFloat(image.width) / 2, y: -CGFloat(image.height) / 2,
                                      width: CGFloat(image.width), height: CGFloat(image.height)))
        context.restoreGState()
    }

    func alpha(_ color: CGColor, _ value: CGFloat) -> CGColor { color.copy(alpha: value) ?? color }

    func number(_ value: Double, decimals: Int) -> String {
        value.formatted(
            .number.precision(.fractionLength(decimals)).grouping(.never).locale(Locale(identifier: "en_US_POSIX"))
        )
    }
}
