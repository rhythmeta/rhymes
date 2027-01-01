import CoreGraphics
import Foundation
import Shared

nonisolated extension B50ExportCanvas {
    private static let stripeStops: [CGFloat] = [0, 0.2, 0.43, 0.55, 0.64, 0.83, 1]
    private static let stripeColors = ["09090c", "09090c", "e32655", "e32655", "09090c", "09090c", "e32655"]
        .map(B50ExportPalette.color)

    func stripe(_ rect: CGRect, radius: CGFloat) {
        guard let gradient = CGGradient(colorsSpace: B50ExportPalette.colorSpace,
            colors: Self.stripeColors as CFArray, locations: Self.stripeStops) else { return }
        context.saveGState()
        context.addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
        context.clip()
        context.drawLinearGradient(gradient, start: CGPoint(x: rect.minX, y: rect.maxY),
            end: CGPoint(x: rect.minX + max(rect.width, rect.height), y: rect.minY), options: [])
        context.restoreGState()
    }

    mutating func constantBadge(_ entry: BestPosterEntry, x: CGFloat, baseline: CGFloat, color: CGColor) -> CGFloat {
        let value = number(entry.constant, decimals: 1)
        guard entry.difficulty == "ultima" else {
            return badge(value, x: x, baseline: baseline, foreground: color, background: alpha(color, 0.106))
        }
        let width = measure(value, size: 8, weight: 700) + 10
        stripe(CGRect(x: x, y: baseline - 10, width: width, height: 14), radius: 3)
        text(value, x: x + 5, baseline: baseline, size: 8, color: B50ExportPalette.color("ffffff"), weight: 700)
        return width
    }

    mutating func drawChuniFilters() {
        let options = document.options
        if document.ongeki {
            guard document.headerBottom > 228 else { return }
            line(from: CGPoint(x: 44, y: 228), to: CGPoint(x: 1416, y: 228), color: alpha(palette.accent, 0.17))
            let title = options.theoretical ? L10n.text("理论 B110") : L10n.text("筛选成绩")
            text(title, x: 58, baseline: document.ongekiFilters.isEmpty ? 264 : 251, size: 12, color: palette.primary, weight: 650)
            text(document.ongekiFilters, x: 58, baseline: 276, size: 11, color: palette.primary, weight: 500, maxWidth: 1358)
            return
        }
        guard !options.difficulties.isEmpty else { return }
        line(from: CGPoint(x: 44, y: 228), to: CGPoint(x: 1416, y: 228), color: alpha(palette.accent, 0.17))
        text(L10n.text("筛选成绩"), x: 58, baseline: 251, size: 12, color: palette.primary, weight: 650)
        text(L10n.text("难度"), x: 58, baseline: 276, size: 9.5, color: palette.secondary, weight: 500)
        var x = 66 + measure(L10n.text("难度"), size: 9.5, weight: 500)
        let levels = ["BAS", "ADV", "EXP", "MAS", "ULT"].filter(options.difficulties.contains)
        for (index, level) in levels.enumerated() {
            if index > 0 {
                text(" / ", x: x, baseline: 276, size: 11, color: palette.primary, weight: 500)
                x += measure(" / ", size: 11, weight: 500)
            }
            let name = BestPosterKt.posterDifficulty(value: level).uppercased()
            text(name, x: x, baseline: 276, size: 11, color: B50ExportPalette.difficulty(name),
                 weight: 500, gradient: level == "ULT" ? Self.stripeColors : nil, stops: Self.stripeStops)
            x += measure(name, size: 11, weight: 500)
        }
        if options.lower > 1 || options.upper < CatalogFilters.companion.defaults(game: .chunithm).maxLevel {
            x += 20
            text(L10n.text("定数"), x: x, baseline: 276, size: 9.5, color: palette.secondary, weight: 500)
            x += measure(L10n.text("定数"), size: 9.5, weight: 500) + 8
            text(String(format: "%.1f – %.1f", options.lower, options.upper), x: x, baseline: 276,
                 size: 11, color: palette.primary, weight: 500)
        }
    }

    private static let tones = [
        "CATASTROPHY": ("a97cc4", "b48ccb"), "ABSOLUTE": ("7f9bc9", "87a3cf"),
        "BRAVE": ("7fa87f", "87af87"), "HARD": ("bd9455", "c39a63"),
        "CLEAR": ("86b2c0", "8cb6c3"), "FAILED": ("c98a86", "c9938f"),
        "AB+": ("c2682f", "ca763c"), "AB": ("b89b3c", "c0a44e"),
        "AJC": ("c2682f", "ca763c"), "AJ": ("b89b3c", "c0a44e"), "FC": ("6fa578", "7cab84")
    ]

    mutating func drawChuniBadges(_ entry: BestPosterEntry, left: CGFloat, baseline: CGFloat) {
        var x = left
        for label in [entry.play.clear, entry.play.combo].compactMap({ $0 }) {
            guard let tone = Self.tones[label] else { continue }
            x += badge(label, x: x, baseline: baseline, foreground: B50ExportPalette.color(tone.0),
                       background: alpha(B50ExportPalette.color(tone.1), 0.094)) + 4
        }
        guard let chain = entry.play.sync,
              let hex = ["FB": "659fbb", "彩 FC": "aa78cc", "铂 FC": "93a3b6", "金 FC": "b09155"][chain] else { return }
        let color = B50ExportPalette.color(hex)
        let rect = CGRect(x: x + 0.5, y: baseline - 9.5, width: measure(L10n.gameLabel(chain), size: 8, weight: 700) + 9, height: 13)
        context.setLineWidth(0.8)
        context.setStrokeColor(alpha(color, 0.42))
        context.addPath(CGPath(roundedRect: rect, cornerWidth: 3, cornerHeight: 3, transform: nil))
        context.strokePath()
        text(L10n.gameLabel(chain), x: x + 5, baseline: baseline, size: 8, color: color, weight: 700)
    }
}
