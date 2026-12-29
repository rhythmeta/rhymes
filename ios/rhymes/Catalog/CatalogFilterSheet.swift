import SwiftUI
import Shared

struct SongFilters: Hashable {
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
    private var mai: Bool { game == .maimai }
    private var defaults: SongFilters { SongFilters(game: game) }
    private var rangeEnabled: Bool { filters.difficulties.contains { $0 != "world's end" } }

    var body: some View {
        FilterFormSheet(title: mai ? "筛选选项" : "筛选歌曲", canReset: filters != defaults,
                        reset: { filters = defaults }) {
            Section("快速筛选") {
                toggle(mai ? "仅显示喜爱" : "仅显示喜爱歌曲", "star", $filters.favorites)
                toggle("隐藏删除曲", "eye.slash", $filters.hideDeleted)
                toggle("显示不可玩歌曲", "play.circle", $filters.unavailable)
            }
            Section {
                FilterChoices(options: ["basic", "advanced", "expert", "master"] +
                              (mai ? ["remaster"] : ["ultima", "world's end"]), selection: $filters.difficulties,
                              displayValue: { mai ? ($0 == "remaster" ? "Re:Master" : $0.capitalized) : $0.uppercased() },
                              tint: ChartInk.filter)
                VStack(spacing: 0) {
                    LabeledContent(mai ? "定数区间" : "定数范围") {
                        Text("\(filters.lower, specifier: "%.1f") – \(filters.upper, specifier: "%.1f")")
                            .monospacedDigit().foregroundStyle(rangeEnabled ? Color.accentColor : .secondary)
                    }
                    LevelRangeSlider(lower: $filters.lower, upper: $filters.upper,
                                     active: rangeEnabled, range: 1...defaults.upper)
                        .disabled(!rangeEnabled)
                }
            } header: { Text(mai ? "难度等级" : "难度与定数") } footer: {
                Text(mai ? "必须选择至少一个参考难度。系统将筛选出包含该难度、且该难度定数在下方区间内的歌曲。" : "选择难度后，按该难度的定数范围筛选。")
            }
            Section("分类") {
                FilterChoices(options: catalog.filterCategories, selection: $filters.categories)
            }
            Section("版本") {
                FilterChoices(options: mai ? catalog.filterVersions : Array(catalog.filterVersions.reversed()),
                              selection: $filters.versions, displayValue: { catalog.versions.badge(game: game, version: $0) })
            }
            if mai {
                Section("类型") {
                    FilterChoices(options: ["dx", "std", "utage"], selection: $filters.types,
                                  displayValue: { $0.uppercased() }, tint: ChartInk.filter)
                }
            }
        }
    }

    private func toggle(_ title: String, _ symbol: String, _ binding: Binding<Bool>) -> some View {
        Toggle(isOn: binding) {
            if mai { Text(title) } else { Label(title, systemImage: symbol) }
        }
    }
}
