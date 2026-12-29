import CoreGraphics
import Shared

/// Shared logical coordinates for both platforms' 4K export template.
nonisolated enum B50ExportLayout {
    static let width: CGFloat = CGFloat(BestPosterGrid.shared.CANVAS_WIDTH)
    static let outputWidth: CGFloat = CGFloat(BestPosterGrid.shared.OUTPUT_WIDTH)
    static let cardWidth = CGFloat(BestPosterGrid.shared.CARD_WIDTH)
    static let cardHeight: CGFloat = CGFloat(BestPosterGrid.shared.CARD_HEIGHT)
    static let jacketSize: CGFloat = 80
    static let headerHeight: CGFloat = 220
    static let footerHeight: CGFloat = CGFloat(BestPosterGrid.shared.FOOTER_HEIGHT)

    static func sectionHeight(_ count: Int) -> CGFloat {
        guard count > 0 else { return 0 }
        return CGFloat(BestPosterGrid.shared.sectionHeight(count: Int32(count)))
    }
}
