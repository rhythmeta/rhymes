import Shared
import SwiftUI

struct BestRow: View {
    let play: Play
    let song: CatalogSong?
    let title: String
    let maxDxScore: Int32
    let game: Game
    let catalog: InstalledCatalog?

    var body: some View {
        ScoreSummaryRow(game: game, catalog: catalog, song: song, title: title,
                        level: play.difficulty, current: play.result, rating: play.rating, constant: play.constant) {
            if game == .maimai {
                SongDetailScoreBadges(dxScore: play.dxScore?.intValue ?? 0, maxDxScore: Int(maxDxScore),
                    fc: play.combo, fs: play.sync, playCount: play.playCount?.intValue, font: .caption2.bold(),
                    chartType: play.chartType)
            } else {
                ScoreStatusBadges(clear: play.clear, combo: play.combo, chain: play.sync,
                    tint: difficultyStyle(BestPosterKt.posterDifficulty(value: play.difficulty)), font: .system(size: 9, weight: .bold))
            }
        }
    }
}
