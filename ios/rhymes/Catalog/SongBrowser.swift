import SwiftUI
import Shared

private struct Search: Equatable {
    let catalog: InstalledCatalog?
    let profile: Profile
    let text: String
    let community: IosAliasIndex?
    let filters: SongFilters
    let favorites: Set<String>
    let sort: String
    let ascending: Bool
    let folderData: Shared.Library?
}

struct PreparedSongs {
    struct Key: Equatable {
        let catalog: InstalledCatalog?
        let server: Server
        let sort: String
        let ascending: Bool

        init(catalog: InstalledCatalog?, player: Profile) {
            self.catalog = catalog
            server = player.server
            let prefix = "catalog.\(player.game.name)."
            sort = UserDefaults.standard.string(forKey: prefix + "sort") ?? "versionDate"
            ascending = UserDefaults.standard.object(forKey: prefix + "ascending") as? Bool ?? false
        }
    }

    let key: Key
    let rows: [CatalogSong]

    fileprivate func matching(_ search: Search) -> [CatalogSong]? {
        guard key.catalog === search.catalog, key.server == search.profile.server,
              key.sort == search.sort, key.ascending == search.ascending,
              search.text.isEmpty, search.filters == SongFilters(game: search.profile.game) else { return nil }
        return rows
    }
}

struct SongBrowser: View {
    @Environment(AppStore.self) private var store
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let player: Profile
    let folderID: String?
    @State private var actions = FolderActions()
    @State private var folderRows: [IosFolderRow]?
    private var folder: BackupCollection? {
        guard let folderID else { return nil }
        return store.library?.collections[player.game]?.first { $0.id == folderID }
    }
    let prepared: PreparedSongs?
    @AppStorage private var columns: Int
    @AppStorage private var grid: Bool
    private let filterKey: String
    @AppStorage private var sort: String
    @AppStorage private var ascending: Bool
    @State private var text = ""
    @State private var filters: SongFilters
    @State private var results: [CatalogSong]?
    @State private var filtering = false
    @State private var plays: [String: [Play]] = [:]
    @Environment(SongNavigation.self) private var navigation

    init(player: Profile, folderID: String? = nil, prepared: PreparedSongs? = nil) {
        self.prepared = prepared
        self.player = player
        self.folderID = folderID
        let prefix = folderID != nil ? "collections.\(player.game.name)." : "catalog.\(player.game.name)."
        filterKey = prefix + "filters"
        let defaults = UserDefaults.standard
        var saved = defaults.data(forKey: filterKey).flatMap { try? JSONDecoder().decode(SongFilters.self, from: $0) }
        let initial = SongFilters(game: player.game)
        if player.game == .ongeki, saved?.upper == 16 { saved?.upper = initial.upper }
        _filters = State(initialValue: saved ?? initial)
        _grid = AppStorage(wrappedValue: defaults.bool(forKey: "catalog.grid"), prefix + "grid")
        _columns = AppStorage(wrappedValue: defaults.object(forKey: "catalog.gridColumns") as? Int ?? 5, prefix + "columns")
        _sort = AppStorage(wrappedValue: folderID != nil ? "default" : "versionDate", prefix + "sort")
        _ascending = AppStorage(wrappedValue: folderID != nil, prefix + "ascending")
    }

    private var mai: Bool { player.game == .maimai }

    var body: some View {
        let search = Search(catalog: store.state(player.game).catalog, profile: player, text: text,
                            community: text.isEmpty || player.game == .ongeki ? nil : store.cloud.aliases(player.game).index,
                            filters: filters, favorites: store.favorites(player.game), sort: sort, ascending: ascending,
                            folderData: folderID == nil ? nil : store.library)
        let initial = prepared?.matching(search)
        Group {
            if let catalog = search.catalog {
                Group {
                    if let folder {
                        FolderContents(player: player, folder: folder, catalog: catalog, rows: folderRows,
                            plays: plays, actions: actions, grid: grid, columns: $columns) {
                                filters = SongFilters(game: player.game)
                                text = ""
                            }
                    } else if folderID == nil {
                        content(catalog, rows: results ?? initial)
                    }
                }
                .searchable(text: $text, placement: .navigationBarDrawer(displayMode: .always),
                            prompt: L10n.text("搜索歌曲、艺术家、别名…"))
                .scrollDismissesKeyboard(.interactively)
                .sheet(isPresented: $filtering) {
                    CatalogFilterSheet(filters: $filters, catalog: catalog, game: player.game)
                }
            } else {
                MissingCatalog(game: player.game)
            }
        }
        .toolbar {
            if search.catalog != nil {
                controls
            } else {
                ToolbarItem(placement: .topBarTrailing) { folderMenu }
            }
        }
        .background(.background)
        .navigationTitle(folder?.name ?? L10n.text("歌曲"))
        .modifier(FolderDialogs(actions: actions, game: player.game, inFolder: true))
        .navigationBarTitleDisplayMode(.large)
        .task { store.cloud.syncAliases() }
        .onChange(of: search.catalog?.filterVersions, initial: true) {
            if player.game == .maimai, let catalog = search.catalog {
                filters.mapVersions(in: catalog)
            }
        }
        .onChange(of: filters) {
            UserDefaults.standard.set(try? JSONEncoder().encode(filters), forKey: filterKey)
        }
        .task(id: store.cloud.user?.id) {
            guard player.game != .ongeki, store.cloud.user != nil else { return }
            _ = try? await store.cloud.aliases(player.game).refreshPersonal(store.cloud)
        }
        // Keep the tapped row in place even if it is unfavorited while viewing details.
        .task(id: navigation.presenting ? nil : search) {
            guard !navigation.presenting, let catalog = search.catalog else { return }
            if let initial {
                results = initial
                return
            }
            if !search.text.isEmpty { try? await Task.sleep(for: .milliseconds(200)) }
            guard !Task.isCancelled else { return }
            if let folderID, let data = search.folderData {
                let rows = try? await IosCollections.shared.browse(data: data, profile: player, folderId: folderID,
                    catalog: catalog, text: search.text, filters: search.filters.shared, sort: search.sort,
                    ascending: search.ascending, community: search.community)
                if !Task.isCancelled { folderRows = rows ?? [] }
                return
            }
            let rows = try? await store.bridge.browse(catalog: catalog, profile: search.profile,
                text: search.text, filters: search.filters.shared, favorites: search.favorites,
                sort: search.sort, ascending: search.ascending, community: search.community)
            if !Task.isCancelled { results = rows ?? [] }
        }
        .task(id: store.library) {
            guard let library = store.library else { plays = [:]; return }
            let history = try? await store.bridge.songHistory(library: library, profile: player)
            if !Task.isCancelled { plays = history ?? [:] }
        }
    }

    @ViewBuilder private func content(_ catalog: InstalledCatalog, rows: [CatalogSong]?) -> some View {
        if let results = rows {
            if results.isEmpty {
                ContentUnavailableView {
                    Label("没有符合条件的歌曲", systemImage: "magnifyingglass")
                } actions: {
                    Button("清除筛选") { filters = SongFilters(game: player.game); text = "" }
                }
            } else if grid {
                CoverGrid(items: results, key: \.id, cover: \.self, catalog: catalog, game: player.game,
                          header: { EmptyView() }, tile: { song, size, _ in
                    link(song, catalog: catalog, size: size)
                }, savedColumns: $columns).id(filters)
            } else {
                ScrollView {
                    LazyVStack(spacing: mai ? 8 : 10) {
                        ForEach(results, id: \.id) { song in
                            link(song, catalog: catalog)
                        }
                    }.padding(.horizontal, mai ? 0 : 16).padding(.vertical, mai ? 12 : 8)
                }
            }
        } else {
            DelayedFeedback(active: true) { if $0 { ProgressView() } }
        }
    }

    private func link(_ song: CatalogSong, catalog: InstalledCatalog, size: CGFloat? = nil) -> some View {
        SongDetailLink(player: player, song: song, catalog: catalog) {
            SongRow(song: song, catalog: catalog, game: player.game,
                    plays: plays[song.id] ?? [], gridSize: size, scrollsText: mai)
                .padding(.horizontal, mai && size == nil ? 16 : 0)
        }
    }

    @ToolbarContentBuilder private var controls: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) {
            Button {
                withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.25)) { grid.toggle() }
            } label: {
                Label(grid ? L10n.text("列表") : L10n.text("网格"), systemImage: grid ? "list.bullet" : "square.grid.2x2")
                    .contentTransition(.symbolEffect(.replace))
            }.tint(.primary)
        }
        ToolbarItemGroup(placement: .topBarTrailing) {
            Menu(L10n.text("排序"), systemImage: "arrow.up.arrow.down") {
                Picker("排序方式", selection: $sort) {
                    Text("默认顺序").tag("default")
                    Text("时间").tag("versionDate")
                    Text("曲名").tag("title")
                    Text(folderID == nil ? L10n.text("最高定数") : L10n.text("定数")).tag("difficulty")
                }
                Divider()
                Button { ascending.toggle() } label: {
                    Label(ascending ? L10n.text("升序") : L10n.text("降序"), systemImage: ascending ? "arrow.up" : "arrow.down")
                }
            }.tint(.primary)
            Button("筛选", systemImage: "line.3.horizontal.decrease.circle") { filtering = true }
                .tint(filters == SongFilters(game: player.game) ? Color.primary : .blue)
            folderMenu
        }
    }

    @ViewBuilder private var folderMenu: some View {
        if let folder {
            Menu(L10n.text("管理收藏夹"), systemImage: "ellipsis") {
                Button("分享链接", systemImage: "square.and.arrow.up") {
                    actions.export(folder, store: store, game: player.game, copy: false)
                }
                Button("复制分享码", systemImage: "doc.on.doc") {
                    actions.export(folder, store: store, game: player.game, copy: true)
                }
                Button("重命名", systemImage: "pencil") { actions.edit(folder) }
                Divider()
                Button("删除收藏夹", systemImage: "trash") { actions.delete(folder) }
            }.tint(.primary).disabled(actions.busy)
        }
    }
}

struct MissingCatalog: View {
    @Environment(AppStore.self) private var store
    let game: Game

    var body: some View {
        let status = store.state(game).status
        if status == nil || status?.stage == .restoring {
            DelayedFeedback(active: true) { if $0 { ProgressView(L10n.text("正在读取曲库")) } }
        } else {
            ContentUnavailableView {
                Label("尚未下载曲库", systemImage: "music.note.list")
            } description: {
                if status?.busy == true {
                    Text("曲库正在准备中")
                    ProgressView(value: status?.progress?.doubleValue)
                } else {
                    Text(status?.error ?? L10n.text("请先下载当前游戏的曲库。"))
                }
            } actions: {
                if game != .maimai && status?.busy == false {
                    Button("下载歌曲资源", systemImage: "arrow.down.circle") {
                        store.updates.update(game: game, reinstall: false)
                    }.buttonStyle(.borderedProminent)
                } else {
                    NavigationLink(L10n.text("静态数据")) { StaticDataPage() }.buttonStyle(.borderedProminent)
                }
            }
        }
    }
}
