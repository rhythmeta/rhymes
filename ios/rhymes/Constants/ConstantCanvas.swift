import CoreGraphics
import Foundation
import Shared

nonisolated struct ConstantCanvas: PosterDrawing {
    let context: CGContext
    let document: ConstantPoster
    let palette: B50ExportPalette
    var typography = B50ExportTypography()
    typealias Cell = ConstantPoster.Cell
    var isMai: Bool { document.mai }
    var utage: Bool { isMai && document.special }
    var we: Bool { !isMai && document.special }
    var baseWeight: Int { isMai ? 500 : 400 }
    var accent: CGColor { utage ? color(document.dark ? "dba9bf" : "ab6c87") : palette.accent }
    var green: CGColor { color(document.dark ? "91b39f" : "75a18e") }
    var pink: CGColor { color(document.dark ? "e295ba" : "be658f") }

    func color(_ hex: String) -> CGColor { B50ExportPalette.color(hex) }

    // The Android maimai renderer adds spacing between glyphs, CHUNITHM also
    // includes a trailing advance when it positions centered and right-aligned runs.
    mutating func tracked(_ value: String, x: CGFloat, baseline: CGFloat, size: CGFloat, color: CGColor,
                          weight: Int, alignment: B50ExportTextAlignment = .left, tracking: CGFloat) {
        let gaps = max(0, value.utf16.count - (isMai ? 1 : 0))
        let width = measure(value, size: size, weight: weight) + CGFloat(gaps) * tracking
        var cursor = switch alignment {
        case .left: x
        case .right: x - width
        case .center: x - width / 2
        }
        for character in value {
            let glyph = String(character)
            text(glyph, x: cursor, baseline: baseline, size: size, color: color, weight: weight)
            cursor += measure(glyph, size: size, weight: weight) + tracking
        }
    }

    func alpha(_ color: CGColor, _ opacity: CGFloat) -> CGColor {
        color.copy(alpha: (opacity * 255).rounded() / 255) ?? color
    }

    func separator(_ x: CGFloat, _ y: CGFloat, _ end: CGFloat, _ bottom: CGFloat) {
        line(from: CGPoint(x: x, y: y), to: CGPoint(x: end, y: bottom), color: palette.line, width: 0.8)
    }

    func clip(_ rect: CGRect, radius: CGFloat) {
        context.addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
        context.clip()
    }

    func mark(_ rect: CGRect, radius: CGFloat) {
        guard we else {
            roundedRect(rect, color: utage ? pink : green, radius: radius)
            return
        }
        let colors = ["65b94a", "e6bd31", "e34a47", "9a50c9", "5d5d66", "4aa8c2"].map(color)
        guard let gradient = CGGradient(colorsSpace: B50ExportPalette.colorSpace, colors: colors as CFArray, locations: nil) else { return }
        context.saveGState()
        clip(rect, radius: rect.width == rect.height ? radius : 0)
        context.drawLinearGradient(gradient, start: rect.origin, end: CGPoint(x: rect.maxX, y: rect.maxY), options: [])
        context.restoreGState()
    }

    mutating func draw(height: CGFloat, frames: [CGRect], layout: ConstantFilterLayout) throws {
        context.setFillColor(palette.background)
        context.fill(context.boundingBoxOfClipPath)
        header(layout)
        for (index, group) in document.groups.enumerated() {
            let frame = frames[index]
            let top = frame.minY
            if frame.minX == 0 { separator(44, top, 1416, top) }
            context.saveGState()
            context.translateBy(x: frame.minX, y: 0)
            mark(CGRect(x: 44, y: top + 23, width: 3, height: 36), radius: 1.5)
            tracked(group.label, x: 57, baseline: top + 53, size: 35, color: palette.primary, weight: 750, tracking: -1.4)
            text(L10n.format("@1 张谱面", "\(group.cells.count)"), x: 58, baseline: top + 76, size: 10, color: palette.secondary,
                 weight: baseWeight, maxWidth: 100)
            if document.scores { ranks(group.cells, top: top, height: frame.height) }
            for (i, cell) in group.cells.enumerated() {
                try Task.checkCancellation()
                autoreleasepool {
                    drawCell(cell, x: 172 + CGFloat(i % 12) * 104.5,
                             y: top + 22 + CGFloat(i / 12) * document.rowHeight)
                }
            }
            context.restoreGState()
        }
        let top = height - 88
        separator(44, top + 5, 1416, top + 5)
        tracked("made with rhymes", x: 44, baseline: top + 41, size: 12, color: accent, weight: 650, tracking: 0.2)
        tracked("DESIGNED BY SHIKOCHIN", x: 44, baseline: top + 59, size: 7.5, color: palette.secondary, weight: 500, tracking: 2)
        text(document.version, x: 1416, baseline: top + 40, size: 9, color: palette.secondary, weight: 500, alignment: .right)
        tracked(document.date, x: 1416, baseline: top + 58, size: 8, color: palette.subtle, weight: 500, alignment: .right, tracking: 0.8)
    }

    private mutating func header(_ layout: ConstantFilterLayout) {
        let entries = document.groups.flatMap(\.cells)
        let played = entries.compactMap(\.rank).count
        let glow = utage ? (document.dark ? "392731" : "f2dfe7") : (document.dark ? "252b33" : "e8e8e8")
        context.saveGState()
        context.clip(to: CGRect(x: 0, y: 0, width: 1460, height: layout.headerHeight))
        if let gradient = CGGradient(colorsSpace: B50ExportPalette.colorSpace,
                                     colors: [color(glow), palette.header] as CFArray, locations: nil) {
            let center = CGPoint(x: 1212, y: 116)
            context.drawRadialGradient(gradient, startCenter: center, startRadius: 0, endCenter: center, endRadius: 1000,
                                       options: [.drawsAfterEndLocation])
        }
        tracked(String(entries.count), x: 1414, baseline: 181, size: 205, color: alpha(accent, 0.045),
             weight: 800, alignment: .right, tracking: -14)
        context.restoreGState()
        context.setLineWidth(0.8)
        for (r, opacity) in [(CGFloat(230), CGFloat(0.15)), (271, 0.10), (315, 0.06)] {
            context.setStrokeColor(alpha(accent, opacity))
            context.strokeEllipse(in: CGRect(x: 1288 - r, y: 80 - r, width: 2 * r, height: 2 * r))
        }
        tracked(document.title, x: 43, baseline: 112, size: 64, color: palette.primary, weight: 750, tracking: -2)
        text(document.version, x: 44, baseline: 140, size: 10, color: palette.secondary, weight: baseWeight, maxWidth: 900)
        tracked(we ? "WORLD'S END" : utage ? "UTAGE CHART CONSTANT" : "CHART CONSTANT",
             x: 1415, baseline: 47, size: 10, color: accent, weight: 600, alignment: .right, tracking: 2.5)
        let size = min(94, 600 / max(1, measure(document.range, size: 94, weight: 800)) * 94)
        tracked(document.range, x: 1415, baseline: 135, size: size, color: palette.primary, weight: 800,
             alignment: .right, tracking: isMai ? -3 : -6)
        separator(44, 165, 1416, 165)
        mark(CGRect(x: 45.5, y: 194.5, width: 7, height: 7), radius: 3.5)
        metric(String(entries.count), L10n.text("谱面总数"), x: 62, width: 135)
        separator(200, 187, 200, 227)
        metric(String(format: "%02d", document.groups.count), we ? L10n.text("星级组") : L10n.text("定数组"), x: 231, width: 105)
        separator(340, 187, 340, 227)
        if document.scores {
            let percentage = number(Double(played) * 100 / Double(max(1, entries.count)), decimals: 1)
            metric(percentage + "%", L10n.format("已游玩 @1 / @2", "\(played)", "\(entries.count)"), x: 372, width: 195)
        } else {
            metric(String(Set(entries.map(\.id)).count), L10n.text("收录歌曲"), x: 372, width: 195)
            separator(514, 187, 514, 227)
            tracked(document.date, x: 546, baseline: 206, size: 30, color: palette.primary, weight: 750, tracking: -0.8)
            text(L10n.text("生成日期"), x: 546, baseline: 226, size: 9, color: palette.secondary, weight: baseWeight)
        }
        distributions(entries)
        if !layout.lines.isEmpty {
            separator(44, 248, 1416, 248)
            text(L10n.text("筛选谱面"), x: 44, baseline: 280, size: 11, color: palette.primary, weight: 650, maxWidth: 150)
            for (i, row) in layout.lines.enumerated() {
                for run in row {
                    text(run.text, x: run.x, baseline: 280 + CGFloat(i) * 19, size: 10,
                         color: run.weight == 600 ? palette.primary : palette.secondary, weight: run.weight, maxWidth: 1416 - run.x)
                }
            }
        }
    }

    private mutating func metric(_ value: String, _ label: String, x: CGFloat, width: CGFloat) {
        tracked(value, x: x, baseline: 206, size: 30, color: palette.primary, weight: 750, tracking: -1.2)
        text(label, x: x, baseline: 226, size: 9, color: palette.secondary, weight: baseWeight, maxWidth: width)
    }
}
