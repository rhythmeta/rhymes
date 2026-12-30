import SwiftUI
import Shared

struct SongFilters: Hashable, Codable {
    var unavailable = false
    var favorites = false
    var hideDeleted = false
    var categories: Set<String> = []
    var versions: Set<String> = []
    var difficulties: Set<String> = []
    var types: Set<String> = []
    var lower = 1.0
    var upper: Double

    init(game: Game, favorites: Bool = false) {
        self.favorites = favorites
        upper = CatalogFilters.companion.defaults(game: game).maxLevel
    }

    var shared: CatalogFilters {
        CatalogFilters(categories: categories, versions: versions, difficulties: difficulties,
                       types: types, minLevel: lower, maxLevel: upper, favoritesOnly: favorites,
                       playableOnly: !unavailable, hideDeleted: hideDeleted)
    }
}

struct CatalogFilterSheet: View {
    @Binding var filters: SongFilters
    let catalog: InstalledCatalog
    let game: Game
    var includeChartFilters = true
    var queryTypes: [String]? = nil
    var scoreChoices: Binding<[String: Set<String>]>? = nil
    private var mai: Bool { game == .maimai }
    private var defaults: SongFilters { SongFilters(game: game) }
    private var rangeEnabled: Bool { filters.difficulties.contains { $0 != "world's end" } }

    var body: some View {
        FilterFormSheet(title: L10n.text("筛选"), canReset: filters != defaults || scoreChoices?.wrappedValue.isEmpty == false,
                        reset: { filters = defaults; scoreChoices?.wrappedValue = [:] }) {
            Section("快速筛选") {
                Toggle("仅显示喜爱歌曲", isOn: $filters.favorites)
                Toggle("隐藏删除曲", isOn: $filters.hideDeleted)
                Toggle("显示不可玩歌曲", isOn: $filters.unavailable)
            }
            if includeChartFilters {
                Section {
                    FilterChoices(options: ["basic", "advanced", "expert", "master"] +
                                  (mai ? ["remaster"] : ["ultima", "world's end"]), selection: $filters.difficulties,
                                  displayValue: { $0 == "remaster" ? "Re:Master" : $0.uppercased() },
                                  tint: ChartInk.filter)
                    VStack(spacing: 0) {
                        LabeledContent(L10n.text("定数区间")) {
                            Text("\(filters.lower, specifier: "%.1f") – \(filters.upper, specifier: "%.1f")")
                                .monospacedDigit().foregroundStyle(rangeEnabled ? Color.accentColor : .secondary)
                        }
                        LevelRangeSlider(lower: $filters.lower, upper: $filters.upper,
                                         range: defaults.lower...defaults.upper)
                            .disabled(!rangeEnabled)
                    }
                } header: { Text("难度与定数") } footer: {
                    Text(LevelRangeSlider.guidance)
                }
            }
            Section("分类") {
                FilterChoices(options: catalog.filterCategories, selection: $filters.categories)
            }
            Section("版本") {
                FilterChoices(options: mai ? catalog.filterVersions : Array(catalog.filterVersions.reversed()),
                              selection: $filters.versions, displayValue: { catalog.versions.badge(game: game, version: $0) })
            }
            if includeChartFilters, queryTypes.map({ $0.count > 1 }) ?? mai {
                Section(mai ? L10n.text("类型") : L10n.text("谱面类型")) {
                    FilterChoices(options: queryTypes ?? ["dx", "std", "utage"], selection: $filters.types,
                                  displayValue: { $0.uppercased() }, tint: ChartInk.filter)
                }
            }
            if let scoreChoices {
                ScoreFilterSections(game: game, choices: scoreChoices)
            }
        }
    }
}
