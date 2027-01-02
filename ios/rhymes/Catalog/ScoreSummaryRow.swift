import Shared
import SwiftUI

struct ScoreSummaryRow<Badges: View>: View {
    let game: Game
    let catalog: InstalledCatalog?
    let song: CatalogSong?
    let title: String
    let level: String
    let current: (any ResultValue)?
    let rating: Double
    let constant: Double
    var gain: Double? = nil
    var valueBadge: String? = nil
    @ViewBuilder let badges: () -> Badges

    var body: some View {
        ScoreEntryRow(game: game, catalog: catalog, song: song, title: title, level: level,
                      current: current, missingScore: L10n.text("未游玩"), badges: badges) {
            RatingValue(game: game, value: rating, size: 18, single: true, gain: gain)
            Text(L10n.format("定数 @1", String(format: "%.1f", constant))).font(.system(size: 11)).foregroundStyle(.secondary)
            if let valueBadge {
                ScoreTintBadge(text: valueBadge, tint: .accentColor, font: .caption2.bold())
            }
        }
    }
}
