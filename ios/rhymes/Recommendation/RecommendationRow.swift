import Shared
import SwiftUI

struct RecommendationRow: View {
    let entry: Recommendation
    let game: Game
    let catalog: InstalledCatalog

    var body: some View {
        let rank = entry.target.name
        ScoreSummaryRow(game: game, catalog: catalog, song: entry.song, title: entry.song.displayTitle(game: game),
                        level: entry.chart.level(), current: entry.current, rating: entry.targetRating,
                        constant: entry.constant, gain: entry.gain) {
            FilterFlowLayout(spacing: 4) {
                if game == .maimai {
                    let dx = entry.chart.scoreType(game: game) == "DX"
                    ScoreTintBadge(text: dx ? "DX" : "STD", tint: dx ? .orange : .blue, font: .caption2.bold())
                }
                ScoreRankBadge(rank: rank, label: L10n.format("目标：@1", "\(rank)"), font: .caption2.bold())
            }
        }
    }
}
