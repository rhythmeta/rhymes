import Shared
import SwiftUI

struct ScoreEntryRow<Badges: View, Value: View>: View {
    let game: Game
    let catalog: InstalledCatalog?
    let song: CatalogSong?
    let title: String
    let level: String
    let current: (any ResultValue)?
    let missingScore: String
    var platinumLevel: Int? = nil
    @ViewBuilder let badges: () -> Badges
    @ViewBuilder let value: () -> Value
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let ink = ChartInk.chart(level, game: game, scheme: scheme, detail: true)
        HStack(spacing: 12) {
            ink.bar.frame(width: 4, height: 40)
            if let song, let catalog {
                Jacket(song: song, catalog: catalog, game: game, size: 56, radius: 10)
            } else {
                Image(systemName: "music.note").frame(width: 56, height: 56)
                    .background(.quaternary, in: .rect(cornerRadius: 10))
            }
            VStack(alignment: .leading, spacing: 3) {
                if reduceMotion {
                    Text(title).font(.subheadline.bold()).lineLimit(1)
                } else {
                    MarqueeText(text: title, font: .system(size: 15), fontWeight: .bold).frame(height: 20)
                }
                HStack(spacing: 6) {
                    Text(current?.scoreText ?? missingScore)
                        .font(.subheadline.monospacedDigit()).foregroundStyle(.secondary)
                    if let current {
                        ScoreRankBadge(rank: ChartDetailsKt.rank(current).name)
                    } else if let platinumLevel {
                        PlatinumStarBadge(level: platinumLevel)
                    }
                }.lineLimit(1).minimumScaleFactor(0.75)
                badges()
            }.frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 2) {
                value()
            }.fixedSize()
        }
        .padding(.vertical, 6).contentShape(.rect)
        .accessibilityElement(children: .combine)
        .accessibilityHint(BestPosterKt.posterDifficulty(value: level).uppercased())
    }
}
