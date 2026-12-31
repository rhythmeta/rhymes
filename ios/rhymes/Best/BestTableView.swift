import Shared
import SwiftUI

struct BestTableView: View {
    let player: Profile
    @Environment(AppStore.self) private var store
    @Environment(\.colorScheme) private var scheme
    @State private var options: BestOptions
    @State private var group = 0
    @State private var showingRecent = true
    @State private var showingSettings = false
    @State private var loadedRequest: Request?
    @State private var result: BestPoster?
    @State private var error: String?
    @State private var exportAction: BestImageExport?
    @State private var share: BestShare?
    @State private var toast = DetailToast()
    private var game: Game { player.game }

    init(player: Profile) {
        self.player = player
        _options = State(initialValue: BestOptions(player: player))
    }

    private struct Request: Equatable {
        let player: Profile
        let library: Library?
        let catalog: InstalledCatalog?
        let options: BestOptions
    }

    var body: some View {
        let data = store.state(game)
        let request = Request(player: player, library: store.library, catalog: data.catalog, options: options)
        Group {
            if data.catalog == nil && (game != .chunithm || options.theoretical) {
                MissingCatalog(game: game)
            } else if let error {
                ContentUnavailableView(L10n.text("无法计算 Best 表"), systemImage: "exclamationmark.circle", description: Text(error))
            } else if let result {
                let settings = request.options.settings
                List {
                    Section {
                        BestSummary(table: result, game: game, settings: settings)
                            .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: PageTabLayout.spacing, trailing: 0))
                            .listRowSeparator(.hidden).listRowBackground(Color.clear)
                        if game == .ongeki {
                            Picker("曲目分组", selection: $group) {
                                Text("新曲").tag(0)
                                Text("旧曲").tag(1)
                                Text("白金分").tag(2)
                            }
                            .songGroupPickerRow()
                        } else {
                            SongGroupPicker(showingRecent: $showingRecent)
                        }
                    }
                    if game == .ongeki {
                        ranking(["N10", "B50", "P50"][group],
                                entries: [result.recent, result.old, result.platinum][group], catalog: data.catalog)
                    } else {
                        ranking(showingRecent ? settings.recentTitle(game) : settings.oldTitle,
                                entries: showingRecent ? result.recent : result.old, catalog: data.catalog)
                    }
                }
                .listStyle(.insetGrouped)
                .listSectionSpacing(PageTabLayout.spacing)
            } else {
                ProgressView(L10n.text("正在计算 Best 表…"))
            }
        }
        .navigationTitle("Best 表")
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("Best 表设置", systemImage: "slider.horizontal.3") { showingSettings = true }
                    .labelStyle(.iconOnly).tint(options == BestOptions(game: game) ? Color.primary : .orange)
                    .disabled(exportAction != nil)
            }
            if game != .ongeki {
                ToolbarItem(placement: .topBarTrailing) {
                    if exportAction != nil {
                        ProgressView().controlSize(.small).accessibilityLabel("正在导出图片")
                    } else {
                        Menu(L10n.text("导出图片"), systemImage: "square.and.arrow.up") {
                            Button("保存到相册", systemImage: "arrow.down.to.line") { exportAction = .save }
                            Button("分享", systemImage: "square.and.arrow.up") { exportAction = .share }
                        }
                        .tint(.primary)
                        .disabled(result == nil || loadedRequest != request)
                    }
                }
            }
        }
        .sheet(isPresented: $showingSettings) {
            BestSettingsSheet(player: player, data: data, options: $options)
        }
        .sheet(item: $share) { item in item }
        .modifier(DetailToastModifier(toast: toast))
        .onChange(of: options) { options.persist(for: player) }
        .task(id: request) { await load(request, versions: data.versions) }
        .task(id: exportAction) {
            guard let exportAction else { return }
            defer { self.exportAction = nil }
            guard let result, loadedRequest == request else { return }
            let version = request.options.version ?? player.gameVersion ?? data.versions.current(game, player.server)
            let document = B50ExportDocument(player: player, table: result, options: request.options,
                version: data.versions.badge(game: game, version: version), dark: scheme == .dark)
            await export(document, action: exportAction)
        }
    }

    private func export(_ document: B50ExportDocument, action: BestImageExport) async {
        do {
            let url = try await BestImageExport.file(for: document)
            guard !Task.isCancelled else { try? FileManager.default.removeItem(at: url); return }
            switch action {
            case .share:
                share = BestShare(url: url)
            case .save:
                defer { try? FileManager.default.removeItem(at: url) }
                do {
                    try await BestImageExport.saveToAlbum(url)
                    toast.show(L10n.text("图片已保存到相册"))
                } catch {
                    if !Task.isCancelled { toast.show(L10n.text("保存失败")) }
                }
            }
        } catch {
            if !Task.isCancelled { toast.show(L10n.text("导出图片失败")) }
        }
    }

    private func load(_ request: Request, versions: VersionIndex) async {
        guard request != loadedRequest else { return }
        loadedRequest = nil
        result = nil
        error = nil
        guard let library = request.library else { error = L10n.text("无法读取玩家档案"); return }
        if request.catalog == nil && (game != .chunithm || request.options.theoretical) { return }
        do {
            if showingSettings { try await Task.sleep(for: .milliseconds(180)) }
            let table = try await store.bridge.bestTable(library: library, profile: request.player, catalog: request.catalog,
                automatic: versions.current(game, player.server), settings: request.options.settings)
            try Task.checkCancellation()
            if table != nil { loadedRequest = request }
            result = table
            if table == nil { error = L10n.text("请检查曲库和游戏版本。") }
        } catch {
            if !Task.isCancelled { self.error = error.localizedDescription }
        }
    }

    private func ranking(_ title: String, entries: [BestPosterEntry], catalog: InstalledCatalog?) -> some View {
        Section {
            if entries.isEmpty {
                Text(L10n.format("暂无可计入 @1 的成绩", "\(title)")).foregroundStyle(.secondary)
            }
            ForEach(entries, id: \.play.chart) { entry in
                let row = BestRow(play: entry.play, song: entry.song, title: entry.title,
                                  maxDxScore: entry.maxDxScore, game: game, catalog: catalog, entry: entry)
                if let catalog, let song = entry.song {
                    let type = song.charts.first {
                        $0.level() == entry.play.difficulty && $0.scoreType(game: game) == entry.play.chartType
                    }?.type
                    SongDetailLink(player: player, song: song, catalog: catalog, preferredType: type) { row }
                } else {
                    row
                }
            }
        }
    }
}
