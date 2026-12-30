import CoreGraphics

// The bundled HUD atlas predates the distinct EXPERT and MASTER ALL JUSTICE frames.
// Cache each face at 3× and let the ribbon size it for the list or the preview slot.
enum ChuniAJFrame {
    static let expert = render(rim: 0xDA1A16, accent: 0xFF7750, face: [0xFFFFDF, 0xFFF857, 0xFFD22B, 0xFFB92D])
    static let master = render(rim: 0xA225E9, accent: 0xC377FD, face: [0xFFF9AE, 0xFFFFFF, 0xFFF3A2, 0xFFF69B])

    private static func render(rim: UInt32, accent: UInt32, face: [UInt32]) -> CGImage? {
        let space = CGColorSpaceCreateDeviceRGB()
        guard let context = CGContext(data: nil, width: 1200, height: 126, bitsPerComponent: 8,
                                      bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue),
              let gradient = CGGradient(colorsSpace: space, colors: face.map(rgb) as CFArray,
                                        locations: [0, 0.49, 0.51, 1]) else { return nil }
        context.translateBy(x: 0, y: 126)
        context.scaleBy(x: 3, y: -3)

        func rounded(_ rect: CGRect, _ radius: CGFloat, _ color: CGColor) {
            context.addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
            context.setFillColor(color)
            context.fillPath()
        }
        rounded(CGRect(x: 3, y: 3, width: 394, height: 37), 7, CGColor(gray: 0, alpha: 0.2))
        rounded(CGRect(x: 4, y: 4, width: 392, height: 34), 6, rgb(0xFFFFFF))
        rounded(CGRect(x: 6, y: 5, width: 388, height: 32), 5, rgb(rim))

        let inset = CGRect(x: 8, y: 7, width: 384, height: 28)
        context.addPath(CGPath(roundedRect: inset, cornerWidth: 4, cornerHeight: 4, transform: nil))
        context.clip()
        context.drawLinearGradient(gradient, start: inset.origin, end: CGPoint(x: 8, y: 35), options: [])

        func stripe(_ x: CGFloat, _ width: CGFloat, _ color: CGColor, slope: CGFloat = -28) {
            context.setStrokeColor(color)
            context.setLineWidth(width / 1.4142)
            context.move(to: CGPoint(x: x - slope, y: -21))
            context.addLine(to: CGPoint(x: x + 2 * slope, y: 63))
            context.strokePath()
        }

        let hatch = CGColor(gray: 1, alpha: 41 / 255)
        for x in stride(from: 0, through: 420, by: 5) {
            stripe(CGFloat(x), 1.4142, hatch)
        }
        stripe(164, 4, CGColor(gray: 1, alpha: 117 / 255), slope: 27)
        stripe(180, 2, CGColor(gray: 1, alpha: 101 / 255), slope: 27)
        stripe(222, 7, CGColor(gray: 1, alpha: 128 / 255), slope: 27)

        let ends = rgb(accent)
        stripe(35, 50, ends)
        stripe(393, 50, ends)
        stripe(69, 4, ends)
        stripe(358, 4, ends)
        context.setFillColor(CGColor(gray: 1, alpha: 86 / 255))
        context.fill(CGRect(x: 8, y: 7, width: 384, height: 14))
        return context.makeImage()
    }

    private static func rgb(_ value: UInt32) -> CGColor {
        CGColor(red: CGFloat(value >> 16) / 255, green: CGFloat((value >> 8) & 255) / 255,
                blue: CGFloat(value & 255) / 255, alpha: 1)
    }
}
