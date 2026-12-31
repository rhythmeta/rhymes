import Shared
import SwiftUI

struct BestFilters: View {
    let game: Game
    let catalog: InstalledCatalog?
    let categories: [String]
    @Binding var options: BestOptions
    private var mai: Bool { game == .maimai }

    private var ongeki: Bool { game == .ongeki }
    private var levels: [String] {
        BestSettings.companion.difficultyOptions(game: game)
    }

    var body: some View {
        Section {
            FilterChoices(options: levels,
                          selection: $options.difficulties, displayValue: { level in
                level == "Re:M" ? "Re:MASTER" : BestPosterKt.posterDifficulty(value: level).uppercased()
            }, tint: { ChartInk.filter(BestPosterKt.posterDifficulty(value: $0)) })
            CatalogLevelRange(game: game, catalog: catalog, lower: $options.lower, upper: $options.upper)
                .disabled(options.difficulties.isEmpty)
        } header: {
            Text("难度等级")
        } footer: {
            Text(LevelRangeSlider.guidance)
        }
        if !categories.isEmpty {
            Section("分类") {
                FilterChoices(options: categories, selection: $options.categories)
            }
        }
        if mai {
            Section("类型") {
                FilterChoices(options: ["DX", "标准"], selection: $options.types,
                    displayValue: { $0 == "标准" ? "STD" : $0 },
                    tint: { .filter($0 == "标准" ? "std" : "dx") })
            }
        }
        Section(mai ? L10n.text("评级") : "Rank") {
            FilterChoices(options: (ongeki ? OngekiRating.shared.ranks : ChartDetailsKt.chartRanks).map(\.name), selection: $options.ranks,
                tint: { ChartInk(level: $0, base: scoreRankColor($0)) })
        }
        if mai {
            Section("DX 星") {
                FilterChoices(options: DXScoreStars.levels.map(String.init), selection: $options.stars,
                    displayValue: { $0 + "★" },
                    tint: { ChartInk(level: $0, base: Color(hex: ThemeUtils.dxStarBadgeHex(Int($0) ?? 0, highContrastOnLight: true))) })
            }
        } else if ongeki {
            Section("白金星") {
                FilterChoices(options: (0...5).map(String.init), selection: $options.stars, displayValue: { $0 + "★" })
            }
        } else {
            Section("CLEAR") {
                FilterChoices(options: ["CATASTROPHY", "ABSOLUTE", "BRAVE", "HARD", "CLEAR", "FAILED"],
                              selection: $options.clear)
            }
        }
        Section(mai ? "FC" : ongeki ? "COMBO" : "FULL COMBO") {
            FilterChoices(options: mai ? ["AP+", "AP", "FC+", "FC"] : ongeki ? ["AB+", "AB", "FC"] : ["AJC", "AJ", "FC"],
                          selection: $options.combo, tint: { ChartInk(level: $0, base: mai ? ThemeUtils.fcColor($0) : ($0.hasPrefix("FC") ? .green : .orange)) })
        }
        Section(mai ? "FS" : ongeki ? "FULL BELL" : "FULL CHAIN") {
            FilterChoices(options: mai ? ["FDX+", "FDX", "FS+", "FS", "SYNC"] : ongeki ? ["FB"] : ["金 FC", "铂 FC", "彩 FC"],
                          selection: $options.sync, tint: { status in
                ChartInk(level: status, base: mai ? ThemeUtils.fsColor(status) : ScoreStatusBadges.chainColor(status))
            })
        }
    }
}
