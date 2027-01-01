import Shared
import SwiftUI

struct ScoreTile: View {
    let entry: QueryScore
    let game: Game
    let catalog: InstalledCatalog
    let size: CGFloat
    let compact: Bool
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let play = entry.play
        let rank = ChartDetailsKt.rank(play.result).name
        let radius: CGFloat = compact ? 10 : 14
        Jacket(song: entry.song, catalog: catalog, game: game, size: size, radius: radius)
            .overlay(alignment: .bottomTrailing) {
                FilterFlowLayout(spacing: 3, rowSpacing: 1, alignsTrailing: true) {
                    Text(rank).foregroundStyle(scoreRankColor(rank))
                    if game == .ongeki && entry.stars >= 0 {
                        PlatinumStars(level: Int(entry.stars))
                            .foregroundStyle(ScoreDimension.stars.color("\(min(5, entry.stars))★", game: game))
                    }
                    if let combo = play.combo {
                        Text(combo).foregroundStyle(ScoreDimension.combo.color(combo, game: game))
                    }
                    if let sync = play.sync {
                        Text(L10n.gameLabel(sync)).foregroundStyle(ScoreDimension.sync.color(sync, game: game))
                    }
                    if game == .maimai, let count = play.playCount {
                        Text("PC: \(count.intValue)").foregroundStyle(.teal)
                    }
                }
                .font(.system(size: compact ? 8 : 10, weight: .bold))
                .padding(.horizontal, 5).padding(.vertical, 3)
                .background(Color(.secondarySystemGroupedBackground).opacity(0.96), in: .rect(cornerRadius: 7))
            }
            .overlay {
                ChartInk.chart(play.difficulty, game: game, scheme: scheme)
                    .mask(RoundedRectangle(cornerRadius: radius).strokeBorder(lineWidth: 2))
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel([entry.song.displayTitle(game: game), play.difficulty, play.result.scoreText, rank,
                                 play.clear, play.combo, play.sync].compactMap { $0 }.joined(separator: "，"))
    }
}
