import Shared
import Foundation
import CoreGraphics

nonisolated extension B50ExportCanvas {
    mutating func drawHeader() {
        drawHeaderBackground()
        drawHeaderPlayer()
        drawHeaderSummary()
        drawDistribution(document.ranks, title: L10n.text("RANK 分布"), x: 558, stars: false, centerY: document.center)
        drawDistribution(document.secondary, title: document.mai ? L10n.text("DX 星级分布") : L10n.text("定数 分布"), x: 1001,
                         stars: document.mai, centerY: document.center)
    }

    private mutating func drawHeaderBackground() {
        let width = B50ExportLayout.width
        let height = document.headerBottom
        let headerRect = CGRect(x: 0, y: 0, width: width, height: height)
        context.saveGState()
        context.clip(to: headerRect)
        if let gradient = CGGradient(colorsSpace: B50ExportPalette.colorSpace, colors: [
            B50ExportPalette.color(palette.dark ? "252b33" : "e8e8e8"), palette.header
        ] as CFArray, locations: nil) {
            let center = CGPoint(x: width * 0.83, y: B50ExportLayout.headerHeight * 0.55)
            context.drawRadialGradient(gradient, startCenter: center, startRadius: 0,
                                       endCenter: center, endRadius: width * 0.7,
                                       options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
        }
        context.restoreGState()

        context.saveGState()
        context.clip(to: headerRect)
        let count = String(format: document.mai ? "%02d" : "%d", document.entries.count)
        text(count, x: width - 73, baseline: 198, size: 218, color: alpha(palette.accent, 0.055),
             weight: 800, alignment: .right, tracking: -18)
        context.restoreGState()
    }

    func drawHeaderRings() {
        // These rings extend past the annotation, behind the first score section.
        for (radius, opacity): (CGFloat, CGFloat) in [(259, 0.25), (298, 0.16), (344, 0.1)] {
            context.setStrokeColor(alpha(palette.accent, opacity))
            context.setLineWidth(0.8)
            context.strokeEllipse(in: CGRect(x: B50ExportLayout.width - 165 - radius, y: 105 - radius,
                                            width: radius * 2, height: radius * 2))
        }
    }

    private mutating func drawHeaderPlayer() {
        let width = B50ExportLayout.width
        text(document.mai ? "DX RATING" : L10n.text("玩家 Rating"), x: width - 49, baseline: 58, size: 12, color: palette.accent,
             weight: 600, alignment: .right, tracking: 2.5)
        drawHeaderAvatar()
        text(document.labels.player, x: 126, baseline: 86, size: 29, color: palette.primary,
             weight: 700, maxWidth: 430)
        text(document.labels.version, x: 126, baseline: 108, size: 11, color: palette.secondary,
             weight: 500, maxWidth: 540)
        let gradient = document.mai ? nil : document.ongeki ? RatingBadgeColors.shared.ongeki(rating: document.rating, darkTheme: palette.dark) : RatingBadgeColors.shared.chunithmPoster(rating: document.rating, darkTheme: palette.dark)
        let colors = gradient?.colors.map { B50ExportPalette.color(rgb: $0.uint32Value) }
            ?? palette.ratingColors(Int(document.rating))
        text(document.ratingLabel, x: width - 42, baseline: 145, size: 94, color: palette.primary,
             weight: 800, alignment: .right, tracking: -5, gradient: colors, vertical: gradient?.vertical ?? false)
        line(from: CGPoint(x: 44, y: 165), to: CGPoint(x: width - 44, y: 165), color: alpha(palette.accent, 0.17))
    }

    private func drawHeaderAvatar() {
        let avatarRect = CGRect(x: 44, y: 54, width: 64, height: 64)
        roundedRect(avatarRect, color: document.mai ? alpha(palette.accent, 0.094) : B50ExportPalette.color("ffffff"), radius: 20)
        if let avatar {
            drawImage(avatar, in: avatarRect, radius: 20)
        } else {
            circle(x: 76, y: 78, radius: 7, color: palette.accent)
            context.setFillColor(palette.accent)
            context.beginPath()
            context.move(to: CGPoint(x: 60, y: 102))
            context.addCurve(
                to: CGPoint(x: 92, y: 102), control1: CGPoint(x: 60, y: 86), control2: CGPoint(x: 92, y: 86)
            )
            context.closePath()
            context.fillPath()
        }
    }

    private mutating func drawHeaderSummary() {
        let newRating = document.ratingText(true)
        let oldRating = document.ratingText(false)
        if document.ongeki {
            let center = document.center
            let baseline = center + inkBounds("N10 3.524", size: 18, weight: 700).midY
            let colors = [B50ExportPalette.newAccent, B50ExportPalette.oldAccent, B50ExportPalette.color("38a9ba")]
            let values = [newRating, oldRating, document.ratingText(false, platinum: true)]
            for (index, label) in ["N10", "B50", "P50"].enumerated() {
                let x = 49 + CGFloat(index) * 166
                circle(x: x, y: center, radius: 3.5, color: colors[index])
                text(label, x: x + 12, baseline: baseline, size: 18, color: colors[index], weight: 700)
                text(values[index], x: x + 61, baseline: baseline, size: 18, color: palette.primary, weight: 700)
            }
            return
        }
        let summary = document.mai ? "\(document.badge(true)) \(newRating) \(document.badge(false)) \(oldRating)" : "N20 16.56"
        let center = document.center
        let baseline = center + inkBounds(summary, size: 20, weight: 700).midY
        circle(x: 49, y: center, radius: 3.5, color: B50ExportPalette.newAccent)
        text(document.badge(true), x: 62, baseline: baseline, size: 20,
             color: B50ExportPalette.newAccent, weight: 700)
        text(newRating, x: 120, baseline: baseline, size: 20, color: palette.primary, weight: 700, tracking: -0.5)
        let dividerTop = center - 10.5
        line(from: CGPoint(x: 234, y: dividerTop), to: CGPoint(x: 234, y: dividerTop + 21),
             color: alpha(palette.accent, 0.17))
        circle(x: 263, y: center, radius: 3.5, color: B50ExportPalette.oldAccent)
        text(document.badge(false), x: 276, baseline: baseline, size: 20,
             color: B50ExportPalette.oldAccent, weight: 700)
        text(oldRating, x: 336, baseline: baseline, size: 20, color: palette.primary, weight: 700, tracking: -0.5)
    }

    mutating func drawFooter(top: CGFloat) {
        let right = B50ExportLayout.width - 44
        line(from: CGPoint(x: 44, y: top), to: CGPoint(x: right, y: top), color: palette.line)
        text(BestPosterGrid.shared.CREDIT, x: 44, baseline: top + 35, size: 12, color: palette.accent,
             weight: 600, tracking: 0.3)
        text("DESIGNED BY SHIKOCHIN", x: 44, baseline: top + 53, size: 7.5, color: palette.secondary,
             weight: 500, tracking: 2)
        text(document.labels.version, x: right, baseline: top + 34, size: 9, color: palette.secondary,
             alignment: .right, maxWidth: 700)
        let format = Date.VerbatimFormatStyle(
            format: "\(year: .defaultDigits).\(month: .twoDigits).\(day: .twoDigits)",
            timeZone: .current, calendar: Calendar(identifier: .gregorian)
        )
        text(document.date.formatted(format), x: right, baseline: top + 52, size: 8, color: palette.subtle,
             alignment: .right, tracking: 0.8)
    }
}
