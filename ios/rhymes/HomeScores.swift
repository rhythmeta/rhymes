import Shared
import SwiftUI

struct HomeScores: View {
    @Environment(AppStore.self) private var store
    let player: Profile
    @AppStorage private var grid: Bool
    @AppStorage private var columns: Int
    @AppStorage private var tab: Int
    @AppStorage private var order: Int
    @AppStorage private var ascending: Bool
    @State private var filters: ScoreCriteria
    @State private var filtering = false
    @State private var text = ""
    @State private var source: Source?
    @State private var index: IosScores?
    @State private var criteria: Criteria?
    @State private var browsing: IosScoreResults?
    @State private var results: Matches?

    private struct Matches {
        let data: IosScoreResults
        let entries: [QueryScore]

        init(_ data: IosScoreResults) {
            self.data = data
            entries = data.entries
        }
    }
    @State private var failure: String?

    private var game: Game { player.game }
    private var defaults: ScoreCriteria { ScoreCriteria(game: game) }
    private var filterKey: String { "scores.\(game.name).filters" }

    init(player: Profile) {
        self.player = player
        let prefix = "scores.\(player.game.name)."
        _grid = AppStorage(wrappedValue: true, prefix + "grid")
        _columns = AppStorage(wrappedValue: 5, prefix + "columns")
        _tab = AppStorage(wrappedValue: 0, prefix + "tab")
        _order = AppStorage(wrappedValue: 0, prefix + "order")
        _ascending = AppStorage(wrappedValue: false, prefix + "ascending")
        let saved = UserDefaults.standard.data(forKey: prefix + "filters")
        _filters = State(initialValue: saved.flatMap { try? JSONDecoder().decode(ScoreCriteria.self, from: $0) }
                         ?? ScoreCriteria(game: player.game))
    }

    private struct Source: Equatable {
        let player: Profile
        let library: Library
        let catalog: InstalledCatalog
        let aliases: IosAliasIndex?
    }

    private struct Criteria: Equatable {
        let filters: ScoreCriteria
        let favorites: Set<String>
        let order: Int
        let ascending: Bool
    }

    private struct Request: Equatable {
        let source: Source
        let criteria: Criteria
        let text: String
    }

    var body: some View {
        Group {
            if let catalog = store.state(game).catalog, let library = store.library {
                let request = Request(source: Source(player: player, library: library, catalog: catalog,
                                                     aliases: game == .ongeki ? nil : store.cloud.aliases(game).index),
                                      criteria: Criteria(filters: filters, favorites: store.favorites(game),
                                                         order: order, ascending: ascending), text: text)
                // Keep the navigation bar and search field attached to one stable page.
                ScrollViewReader { proxy in
                    content(catalog)
                        .scrollDismissesKeyboard(.interactively)
                        .onChange(of: request) { old, new in
                            if old.text != new.text || old.criteria != new.criteria {
                                proxy.scrollTo(Anchor.summary, anchor: .top)
                            }
                        }
                }
                .background(Color(.systemGroupedBackground))
                .navigationTitle("成绩查询")
                .navigationBarTitleDisplayMode(.large)
                .toolbar { controls }
                .searchable(text: $text, placement: .navigationBarDrawer(displayMode: .always),
                            prompt: L10n.text("搜索歌曲、艺术家、别名…"))
                .sheet(isPresented: $filtering) {
                    CatalogFilterSheet(filters: $filters.songs, catalog: catalog, game: game,
                                       queryTypes: index?.types ?? [], scoreChoices: $filters.choices)
                }
                .task(id: request) { await load(request) }
            } else {
                MissingCatalog(game: game)
                    .navigationTitle("成绩查询")
                    .navigationBarTitleDisplayMode(.large)
            }
        }
        .onChange(of: store.state(game).catalog?.filterVersions, initial: true) {
            if game == .maimai, let catalog = store.state(game).catalog {
                filters.songs.mapVersions(in: catalog)
            }
        }
        .onChange(of: filters) {
            UserDefaults.standard.set(try? JSONEncoder().encode(filters), forKey: filterKey)
        }
    }

    private enum Anchor { case summary }

    @ToolbarContentBuilder private var controls: some ToolbarContent {
        ToolbarItemGroup(placement: .topBarTrailing) {
            Button(grid ? L10n.text("列表视图") : L10n.text("网格视图"), systemImage: grid ? "list.bullet" : "square.grid.2x2") {
                grid.toggle()
            }.tint(.primary)
            Menu(L10n.text("排序"), systemImage: "arrow.up.arrow.down") {
                Picker("排序", selection: $order) {
                    Text("Rating").tag(0)
                    Text(game == .maimai ? L10n.text("达成率") : L10n.text("分数")).tag(1)
                    Text("定数").tag(2)
                    if game == .ongeki { Text("白金分").tag(3) }
                }
                Divider()
                Button(ascending ? L10n.text("升序") : L10n.text("降序"), systemImage: ascending ? "arrow.up" : "arrow.down") {
                    ascending.toggle()
                }
            }.tint(.primary)
            Button("筛选", systemImage: "line.3.horizontal.decrease.circle") { filtering = true }
                .tint(filters == defaults ? Color.primary : .orange)
        }
    }

    @ViewBuilder private func content(_ catalog: InstalledCatalog) -> some View {
        if let failure {
            ContentUnavailableView(L10n.text("无法查询成绩"), systemImage: "exclamationmark.circle", description: Text(failure))
        } else if let results {
            let entries = results.entries
            let summary = ScoreStatistics(game: game, results: results.data, tab: $tab)
            if grid && !entries.isEmpty {
                CoverGrid(items: entries, key: \.key, cover: \.song, catalog: catalog, game: game, header: {
                    summary.background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 22))
                        .padding(.vertical, 8).id(Anchor.summary)
                }, tile: { entry, size, columns in
                    SongDetailLink(player: player, song: entry.song, catalog: catalog, preferredType: entry.chart.type) {
                        ScoreTile(entry: entry, game: game, catalog: catalog, size: size, compact: columns == 5)
                    }
                }, savedColumns: $columns)
            } else {
                List {
                    Section { summary.id(Anchor.summary).listRowInsets(EdgeInsets()).listRowSeparator(.hidden) }
                    Section {
                        if entries.isEmpty {
                            empty.listRowBackground(Color.clear)
                        }
                        ForEach(entries, id: \.key) { entry in
                            SongDetailLink(player: player, song: entry.song, catalog: catalog, preferredType: entry.chart.type) {
                                BestRow(play: entry.play, song: entry.song, title: entry.song.displayTitle(game: game),
                                        maxDxScore: entry.maxDx, game: game, catalog: catalog, queryStars: Int(entry.stars))
                            }
                        }
                    }
                }.listStyle(.insetGrouped).listSectionSpacing(8)
            }
        } else {
            ProgressView(L10n.text("正在查询成绩…"))
        }
    }

    private var empty: some View {
        let active = !text.isEmpty || filters != defaults
        return ContentUnavailableView {
            Label(active ? L10n.text("没有符合条件的成绩") : L10n.text("暂无成绩"), systemImage: "list.bullet.rectangle")
        } actions: {
            if active { Button("清除筛选") { filters = defaults; text = "" } }
        }
    }

    private func load(_ request: Request) async {
        let input = request.source
        let options = request.criteria
        let query = request.text.trimmingCharacters(in: .whitespacesAndNewlines)
        failure = nil
        do {
            if source != input {
                let loaded = try await IosScores.companion.load(library: input.library, profile: player,
                    catalog: input.catalog, automatic: input.catalog.versions.current(game, player.server),
                    aliases: input.aliases)
                try Task.checkCancellation()
                index = loaded
                source = input
                browsing = nil
            }
            guard let index else { return }
            if browsing == nil || criteria != options {
                if filtering { try await Task.sleep(for: .milliseconds(150)) }
                let matches = try await index.results(filters: options.filters.shared, favorites: options.favorites,
                    order: ScoreOrder.entries[options.order], ascending: options.ascending)
                try Task.checkCancellation()
                browsing = matches
                criteria = options
            }
            guard let browsing else { return }
            if query.isEmpty {
                if results?.data !== browsing { results = Matches(browsing) }
            } else {
                try await Task.sleep(for: .milliseconds(50))
                let found = try await browsing.search(text: query)
                try Task.checkCancellation()
                results = Matches(found)
            }
        } catch {
            if !Task.isCancelled { failure = error.localizedDescription }
        }
    }
}
