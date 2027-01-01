import CoreGraphics

nonisolated struct B50ExportCanvas {
    let context: CGContext
    let document: B50ExportDocument
    let avatar: CGImage?
    let palette: B50ExportPalette
    var typography = B50ExportTypography()

    mutating func draw() {
        context.setFillColor(palette.background)
        context.fill(CGRect(x: 0, y: 0, width: B50ExportLayout.width, height: document.height))
        drawHeader()
        drawFilterSummary()
        drawHeaderRings()
        var top = document.sectionTop
        if !document.recent.isEmpty {
            drawSection(document.recent, title: L10n.text("新曲"), isNew: true, top: top)
            top += B50ExportLayout.sectionHeight(document.recent.count)
        }
        if !document.old.isEmpty {
            drawSection(document.old, title: L10n.text("旧曲"), isNew: false, top: top)
            top += B50ExportLayout.sectionHeight(document.old.count)
        }
        if !document.platinum.isEmpty {
            drawSection(document.platinum, title: L10n.text("白金分"), isNew: false, top: top)
        }
        if document.entries.isEmpty {
            text(document.labels.noScores, x: 730, baseline: top + 90, size: 25, color: palette.secondary,
                 weight: 600, alignment: .center)
            text(document.labels.emptyDescription, x: 730, baseline: top + 128, size: 14, color: palette.secondary,
                 alignment: .center, maxWidth: B50ExportLayout.width - 88)
        }
        drawFooter(top: document.height - 78)
    }
}
