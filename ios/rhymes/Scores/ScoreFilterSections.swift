import Shared
import SwiftUI

extension ScoreDimension {
    static func tabs(_ game: Game) -> [ScoreDimension] {
        [.rank, game == .maimai ? .stars : .clear, .combo, .sync]
    }

    func title(_ game: Game, filter: Bool = false) -> String {
        if self == .rank { return L10n.text("评级") }
        if self == .stars { return filter ? L10n.text("DX 星") : L10n.text("星数") }
        if self == .clear { return "CLEAR" }
        if game == .maimai {
            return self == .combo ? (filter ? "FC" : L10n.text("连击")) : (filter ? "FS" : L10n.text("同步"))
        }
        return self == .combo ? "Full Combo" : "Full Chain"
    }

    func color(_ value: String, game: Game) -> Color {
        if self == .rank { return scoreRankColor(value) }
        if self == .stars {
            return Color(hex: ThemeUtils.dxStarBadgeHex(Int(value.dropLast()) ?? 0, highContrastOnLight: true))
        }
        if self == .combo {
            return game == .maimai ? ThemeUtils.fcColor(value) : (value == "FC" ? .green : .orange)
        }
        if self == .sync {
            return game == .maimai ? ThemeUtils.fsColor(value) : ScoreStatusBadges.chainColor(value)
        }
        return .blue
    }
}

struct ScoreFilterSections: View {
    let game: Game
    @Binding var choices: [String: Set<String>]

    var body: some View {
        ForEach(ScoreDimension.tabs(game), id: \.name) { dimension in
            Section(dimension.title(game, filter: true)) {
                FilterChoices(options: dimension.options(game: game).filter { $0 != "无" && $0 != "SYNC" },
                              selection: selection(dimension.name),
                              tint: { ChartInk(level: $0, base: dimension.color($0, game: game)) })
            }
        }
    }

    private func selection(_ key: String) -> Binding<Set<String>> {
        Binding { choices[key] ?? [] } set: { choices[key] = $0.isEmpty ? nil : $0 }
    }
}
