import Shared
import SwiftUI

extension ScoreDimension {
    static func tabs(_ game: Game) -> [ScoreDimension] {
        [.rank, game == .chunithm ? .clear : .stars, .combo, .sync]
    }

    func title(_ game: Game, filter: Bool = false) -> String {
        if self == .rank { return L10n.text("评级") }
        if game == .ongeki {
            if self == .stars { return L10n.text("白金星") }
            return self == .combo ? "COMBO" : (filter ? "FULL BELL" : "FB")
        }
        if self == .stars { return filter ? L10n.text("DX 星") : L10n.text("星数") }
        if self == .clear { return "CLEAR" }
        if game == .maimai {
            return self == .combo ? (filter ? "FC" : L10n.text("连击")) : (filter ? "FS" : L10n.text("同步"))
        }
        return self == .combo ? "Full Combo" : "Full Chain"
    }

    func color(_ value: String, game: Game) -> Color {
        if self == .rank { return scoreRankColor(value) }
        if game == .ongeki {
            if value == "无" || value == "—" { return .secondary }
            if value == "🌈5★" { return Color(hex: ThemeUtils.dxStarBadgeHex(5, highContrastOnLight: true)) }
            if self == .sync { return scoreRankColor("AA") }
            if self == .combo { return scoreRankColor(value == "FC" ? "A" : "S") }
        }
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
                FilterChoices(options: dimension.options(game: game).filter { (game == .ongeki || $0 != "无") && $0 != "SYNC" },
                              selection: selection(dimension.name),
                              tint: { ChartInk(level: $0, base: dimension.color($0, game: game)) },
                              rainbowFiveKey: game == .ongeki && dimension == .stars ? "🌈5★" : nil)
            }
        }
    }

    private func selection(_ key: String) -> Binding<Set<String>> {
        Binding { choices[key] ?? [] } set: { choices[key] = $0.isEmpty ? nil : $0 }
    }
}
