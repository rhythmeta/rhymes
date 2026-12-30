import Shared
import SwiftUI

struct OverPowerScoreRow: View {
    let player: Profile
    let catalog: InstalledCatalog
    let chart: OverPowerChart
    let points: OverPowerPoints
    var songTotal = false
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let difficulty = chart.difficulty.uppercased()
        let level = String(difficulty.prefix(3))
        let tint = ChartInk.chart(level, game: player.game, scheme: scheme).base
        SongDetailLink(player: player, song: chart.song, catalog: catalog, preferredType: "STD") {
            ScoreEntryRow(game: player.game, catalog: catalog, song: chart.song,
                          title: chart.song.displayTitle(game: player.game), level: level,
                          current: chart.best?.result, missingScore: L10n.text("未记录")) {
                FilterFlowLayout(spacing: 4) {
                    ScoreTintBadge(text: songTotal && chart.recorded ? L10n.format("@1 计入", "\(difficulty)") : difficulty,
                                   tint: tint, font: .caption2.bold())
                    if let combo = chart.best?.combo {
                        ScoreTintBadge(text: combo, tint: ScoreDimension.combo.color(combo, game: player.game),
                                       font: .caption2.bold())
                    }
                }
            } value: {
                Text(overPowerNumber(points.earned))
                    .font(.system(size: 18, weight: .black, design: .rounded))
                    .foregroundStyle(points.tierStyle)
                Text("/ " + overPowerNumber(points.maximum) + " OP").font(.caption).foregroundStyle(.secondary)
            }
        }
    }
}
