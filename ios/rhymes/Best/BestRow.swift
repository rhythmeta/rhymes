import Shared
import SwiftUI

struct BestRow: View {
    let play: Play
    let song: CatalogSong?
    let title: String
    let maxDxScore: Int32
    let game: Game
    let catalog: InstalledCatalog?
    var entry: BestPosterEntry? = nil
    var queryStars: Int? = nil

    var body: some View {
        if let result = play.result as? ResultValueOngeki {
            let ps = entry?.isPlatinum == true
            let points = result.platinum?.int32Value ?? 0
            let maximum = entry?.platinumMaximum ?? 0
            ScoreEntryRow(game: game, catalog: catalog, song: song, title: title, level: play.difficulty,
                          current: ps ? nil : result, missingScore: "\(points) / \(maximum)",
                          platinumLevel: ps ? Int(OngekiRating.shared.platinumLevel(score: points, maximum: maximum)) : nil) {
                if ps {
                    Text(String(format: "%.2f%%", 100 * Double(points) / Double(max(1, maximum))))
                        .font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
                } else if play.combo != nil || play.sync != nil || (queryStars ?? -1) >= 0 {
                    OngekiScoreBadges(combo: play.combo, bell: play.sync, stars: queryStars ?? -1, font: .caption2.bold())
                }
            } value: {
                RatingValue(game: game, value: entry?.rating ?? play.rating, size: 18, single: true, colorRating: entry?.colorRating)
                Text(L10n.format("定数 @1", String(format: "%.1f", play.constant))).font(.caption2).foregroundStyle(.secondary)
            }
        } else {
            standardRow
        }
    }

    private var standardRow: some View {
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
