import Shared
import SwiftUI

struct BestRow: View {
    let entry: BestPosterEntry
    let game: Game
    let catalog: InstalledCatalog?

    var body: some View {
        let play = entry.play
        ScoreSummaryRow(game: game, catalog: catalog, song: entry.song, title: entry.title,
                        level: play.difficulty, current: play.result, rating: entry.rating, constant: entry.constant) {
            if game == .maimai {
                SongDetailScoreBadges(dxScore: Int(entry.dxScore), maxDxScore: Int(entry.maxDxScore),
                    fc: play.combo, fs: play.sync, playCount: play.playCount?.intValue, font: .caption2.bold(),
                    chartType: play.chartType)
            } else {
                ScoreStatusBadges(clear: play.clear, combo: play.combo, chain: play.sync,
                    tint: difficultyStyle(entry.difficulty), font: .system(size: 9, weight: .bold))
            }
        }
    }
}
