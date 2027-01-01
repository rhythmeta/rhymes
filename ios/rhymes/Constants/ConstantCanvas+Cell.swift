import CoreGraphics
import Foundation
import ImageIO

nonisolated extension ConstantCanvas {
    mutating func drawCell(_ cell: Cell, x: CGFloat, y: CGFloat) {
        let rect = CGRect(x: x, y: y, width: 94, height: 94)
        context.saveGState()
        clip(rect, radius: 6)
        roundedRect(rect, color: palette.wash)
        if let image = cover(cell.path) {
            context.translateBy(x: x, y: y + 94)
            context.scaleBy(x: 1, y: -1)
            context.interpolationQuality = .low
            context.draw(image, in: CGRect(origin: .zero, size: rect.size))
        } else {
            text("♪", x: x + 47, baseline: y + 58, size: 25, color: palette.subtle, weight: 500, alignment: .center)
        }
        context.restoreGState()
        if let rank = cell.rank {
            context.saveGState()
            clip(rect, radius: 6)
            roundedRect(CGRect(x: x, y: y + 75, width: 94, height: 19), color: alpha(color("17191d"), 0.84))
            tracked(rank, x: x + 47, baseline: y + 88.5, size: 12, color: color("f3ddb0"), weight: 800,
                 alignment: .center, tracking: 0.5)
            context.restoreGState()
        }
        if utage {
            context.setLineWidth(1.5)
            context.setStrokeColor(pink)
            context.addPath(CGPath(roundedRect: rect, cornerWidth: 6, cornerHeight: 6, transform: nil))
            context.strokePath()
        }
        chartBadge(cell.badge, right: x + 90, top: y + 4)
        text(cell.title, x: x, baseline: y + 110, size: 10.2, color: palette.primary, weight: 600, maxWidth: 94)
        guard document.scores else { return }
        guard let score = cell.score else {
            text(L10n.text("未游玩"), x: x, baseline: y + 129, size: 11, color: palette.subtle, weight: 500, maxWidth: 94)
            return
        }
        tracked(score, x: x, baseline: y + 129, size: 13.3, color: palette.primary, weight: 750, tracking: -0.35)
        if isMai {
            let advance = measure(score, size: 13.3, weight: 750) - 0.35 * CGFloat(score.count - 1)
            text("%", x: x + advance, baseline: y + 129, size: 8.5, color: palette.secondary, weight: 500)
        }
        var cursor = x
        if let combo = cell.combo, !combo.isEmpty {
            let tone = combo.hasPrefix("AP") || ["AJC", "AB+"].contains(combo) ? color("bf9b58") : ["AJ", "AB"].contains(combo) ? color("b89b3c") : green
            cursor += badge(combo, x: cursor, baseline: y + 145, ink: tone) + 4
        }
        if let sync = cell.sync, !sync.isEmpty {
            let tone: CGColor
            if sync.hasPrefix("FDX") || sync == "金 FC" { tone = color(document.dark ? "e8a957" : "c6802e") }
            else if sync == "彩 FC" { tone = color(document.dark ? "c99cf2" : "ad78d4") }
            else { tone = color("879fbd") }
            _ = badge(L10n.gameLabel(sync), x: cursor, baseline: y + 145, ink: tone)
        }
    }

    // Match the power-of-two sample and integer center crop used by decodePosterCover.
    private func cover(_ path: String?) -> CGImage? {
        guard let path, let source = CGImageSourceCreateWithURL(URL(filePath: path) as CFURL, nil),
              let info = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let width = info[kCGImagePropertyPixelWidth] as? Int, let height = info[kCGImagePropertyPixelHeight] as? Int
        else { return nil }
        let target = 94 * (isMai ? 3840 / 1460 : abs(context.ctm.a))
        var sample = 1
        while CGFloat(min(width, height) / (sample * 2)) >= target { sample *= 2 }
        let image: CGImage?
        if sample == 1 {
            image = CGImageSourceCreateImageAtIndex(source, 0, nil)
        } else {
            image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceThumbnailMaxPixelSize: max(width, height) / sample
            ] as CFDictionary)
        }
        guard let image else { return nil }
        let side = min(image.width, image.height)
        return image.cropping(to: CGRect(x: (image.width - side) / 2, y: (image.height - side) / 2, width: side, height: side))
    }

    private mutating func chartBadge(_ name: String, right: CGFloat, top: CGFloat) {
        let background = alpha(color("17191d"), 0.86)
        if isMai {
            var label = name
            if inkBounds(label, size: 7.4, weight: 800).width > 75 {
                while !label.isEmpty && measure(label + "…", size: 7.4, weight: 800) > 75 { label.removeLast() }
                label += "…"
            }
            let ink = inkBounds(label, size: 7.4, weight: 800).integral
            let left = right - ink.width - 10
            roundedRect(CGRect(x: left, y: top, width: ink.width + 10, height: ink.height + 6),
                        color: utage ? alpha(color("351f2b"), 0.91) : background, radius: 3)
            text(label, x: left + 5 - ink.minX, baseline: top + 3 + ink.maxY, size: 7.4,
                 color: color(utage ? "f7c0dc" : name == "DX" ? "f3d298" : "b6d3e1"), weight: 800)
        } else {
            let size: CGFloat = we ? 7 : 6.4
            let names = ["BASIC": "BSC", "ADVANCED": "ADV", "EXPERT": "EXP", "MASTER": "MAS", "ULTIMA": "ULT", "LUNATIC": "LUN"]
            let inks = ["BASIC": "9fdcb1", "ADVANCED": "f2c879", "EXPERT": "f4a3ab", "MASTER": "c9adea", "ULTIMA": "f08c9d", "LUNATIC": "e2e8f0"]
            let label = we || measure(name, size: size, weight: 800) <= 30 ? name : names[name] ?? String(name.prefix(3))
            let width = measure(label, size: size, weight: 800) + 9
            roundedRect(CGRect(x: right - width, y: top, width: width, height: 14), color: background, radius: 3)
            tracked(label, x: right - width / 2, baseline: top + 10.2, size: size,
                 color: we ? color("e6a3c2") : inks[name].map(color) ?? palette.primary,
                 weight: 800, alignment: .center, tracking: 0.2)
        }
    }

    private mutating func badge(_ label: String, x: CGFloat, baseline: CGFloat, ink: CGColor) -> CGFloat {
        let width = measure(label, size: 8, weight: 700) + 9
        roundedRect(CGRect(x: x, y: baseline - 10, width: width, height: 14), color: alpha(ink, 0.10), radius: 3)
        text(label, x: x + 4.5, baseline: baseline, size: 8, color: ink, weight: 700)
        return width
    }
}
