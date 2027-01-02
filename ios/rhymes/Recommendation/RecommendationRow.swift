import Shared
import SwiftUI

struct RecommendationRow: View {
    let entry: Recommendation
    let game: Game
    let catalog: InstalledCatalog

    private var targetLabel: String {
        let name = Int(entry.targetName)?.formatted() ?? entry.targetName
        return L10n.format("目标：@1", name)
    }

    var body: some View {
        if let goal = entry.goal {
            ongekiRow(goal)
        } else {
            standardRow
        }
    }

    private func ongekiRow(_ goal: OngekiGoal) -> some View {
        let percent = goal.currentPercent.map { String(format: "%.2f%%", $0.doubleValue) }
        return ScoreEntryRow(game: game, catalog: catalog, song: entry.song, title: entry.song.displayTitle(game: game),
                             level: entry.chart.level(), current: goal.platinum ? nil : entry.current,
                             missingScore: goal.platinum ? (percent ?? L10n.text("未录入")) : L10n.text("未游玩"),
                             platinumLevel: goal.currentStars >= 0 ? Int(goal.currentStars) : nil) {
            FilterFlowLayout(spacing: 4) {
                if let combo = goal.combo {
                    ScoreRankBadge(rank: combo == "FC" ? "A" : "S", label: combo, font: .caption2.bold())
                }
                if goal.fullBell { ScoreRankBadge(rank: "AA", label: "FB", font: .caption2.bold()) }
                if goal.platinum {
                    ScoreTintBadge(text: targetLabel, tint: Color(hex: ThemeUtils.dxStarBadgeHex(Int(goal.targetStars),
                        highContrastOnLight: scheme == .light)), font: .caption2.bold())
                } else {
                    ScoreRankBadge(rank: goal.colorRank, label: targetLabel, font: .caption2.bold())
                }
                if let gap = goal.gap {
                    ScoreTintBadge(text: "+" + gap.intValue.formatted(), tint: .secondary, font: .caption2.bold())
                } else if goal.platinum, let points = goal.targetScore {
                    ScoreTintBadge(text: String(points.intValue), tint: .secondary, font: .caption2.bold())
                }
            }
        } value: {
            RatingValue(game: game, value: entry.targetRating, size: 18, single: true, gain: entry.gain,
                        colorRating: entry.colorRating)
            Text(L10n.format("定数 @1", String(format: "%.1f", entry.constant))).font(.caption2).foregroundStyle(.secondary)
            if entry.direct {
                ScoreTintBadge(text: L10n.text("直接涨分"), tint: .accentColor, font: .caption2.bold())
            }
        }
    }

    @Environment(\.colorScheme) private var scheme

    private var standardRow: some View {
        ScoreSummaryRow(game: game, catalog: catalog, song: entry.song, title: entry.song.displayTitle(game: game),
                        level: entry.chart.level(), current: entry.current, rating: entry.targetRating,
                        constant: entry.constant, gain: entry.gain,
                        valueBadge: entry.direct ? L10n.text("直接涨分") : nil) {
            FilterFlowLayout(spacing: 4) {
                if game == .maimai {
                    let dx = entry.chart.scoreType(game: game) == "DX"
                    ScoreTintBadge(text: dx ? "DX" : "STD", tint: dx ? .orange : .blue, font: .caption2.bold())
                }
                ScoreRankBadge(rank: entry.colorRank, label: targetLabel, font: .caption2.bold())
                if let gap = entry.chuniTarget?.gap {
                    ScoreTintBadge(text: "+" + gap.intValue.formatted(), tint: .secondary, font: .caption2.bold())
                }
            }
        }
    }
}
