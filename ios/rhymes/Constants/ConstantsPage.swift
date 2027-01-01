import Shared
import SwiftUI

struct ConstantsPage: View {
    let player: Profile
    @Environment(AppStore.self) private var store

    var body: some View {
        Group {
            if let catalog = store.state(player.game).catalog {
                ConstantsContent(player: player, catalog: catalog).id(ObjectIdentifier(catalog))
            } else {
                MissingCatalog(game: player.game)
            }
        }
        .navigationTitle("定数表")
        .navigationBarTitleDisplayMode(.large)
    }
}

struct ConstantOptions: Hashable, Codable {
    var filters: SongFilters
    var scores = false
    var special = false
}

private struct ConstantRequest: Equatable {
    let table: ConstantTable?
    let options: ConstantOptions
    let favorites: Set<String>
}

private struct ConstantsContent: View {
    let player: Profile
    let catalog: InstalledCatalog
    let maximum: Double
    let preferences: String
    @Environment(AppStore.self) private var store
    @Environment(\.colorScheme) private var scheme
    @State private var options: ConstantOptions
    @State private var lower: Double
    @State private var upper: Double
    @State private var table: ConstantTable?
    @State private var selection: ConstantSelection?
    @State private var sections: [ConstantSection] = []
    @State private var filtering = false
    @State private var updating = true
    @State private var failed = false
    @State private var action: BestImageExport?
    @State private var share: BestShare?
    @State private var toast = DetailToast()
    private var game: Game { player.game }
    private var mai: Bool { game == .maimai }
    private var filtered: Bool { options.filters != SongFilters(game: game) }

    init(player: Profile, catalog: InstalledCatalog) {
        self.player = player
        self.catalog = catalog
        let key = "constants.\(player.game.name)."
        preferences = key
        let defaults = SongFilters(game: player.game)
        maximum = ConstantTable.companion.maximum(game: player.game, catalog: catalog)
        let saved = UserDefaults.standard
        let restored = saved.data(forKey: key + "options").flatMap { try? JSONDecoder().decode(ConstantOptions.self, from: $0) }
        var initial = restored ?? ConstantOptions(filters: defaults)
        if player.game == .maimai { initial.filters.mapVersions(in: catalog) }
        if player.game == .ongeki { initial.special = false }
        _options = State(initialValue: initial)
        _lower = State(initialValue: min(maximum, saved.object(forKey: key + "lower") as? Double ?? maximum - 1))
        _upper = State(initialValue: min(maximum, saved.object(forKey: key + "upper") as? Double ?? maximum))
    }

    var body: some View {
        let request = ConstantRequest(table: table, options: options, favorites: store.favorites(game))
        List {
            Section("定数区间") {
                LevelRangeSlider(lower: bound(true), upper: bound(false), range: 1...maximum, spacing: 12)
                    .disabled(options.special || selection == nil)
            }
            Section {
                Toggle(isOn: $options.scores) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(mai ? L10n.text("包含成绩") : L10n.text("显示成绩徽标"))
                        Text(mai ? L10n.text("显示达成率、评级、FC 和同步状态")
                             : game == .ongeki ? L10n.text("在曲绘上显示 Rank、FC/AB/AB+ 和 FB")
                             : L10n.text("在曲绘上显示 Rank、FC/AJ/AJC 和 FULL CHAIN"))
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
                if game != .ongeki {
                    Picker("谱面类型", selection: $options.special) {
                        Text("普通谱面").tag(false)
                        Text(mai ? L10n.text("宴谱面") : L10n.text("WE 谱面")).tag(true)
                    }
                    .tint(.secondary)
                }
            } header: {
                Text("导出设置")
            } footer: {
                Text(summary).font(.footnote).foregroundStyle(.secondary)
            }
            Section {
                HStack(spacing: 12) {
                    exportButton(.save, L10n.text("保存到相册"), "arrow.down.to.line").buttonStyle(.bordered)
                    exportButton(.share, L10n.text("分享"), "square.and.arrow.up").buttonStyle(.borderedProminent)
                }
                .controlSize(.large)
                .disabled(updating || action != nil || sections.isEmpty)
                .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
            }
            if failed {
                ContentUnavailableView(L10n.text("无法读取定数表"), systemImage: "exclamationmark.triangle")
            } else if sections.isEmpty {
                if updating { ProgressView().frame(maxWidth: .infinity) }
                else { ContentUnavailableView(L10n.text("当前范围暂无谱面"), systemImage: "music.note.list") }
            } else {
                ForEach(sections.enumerated(), id: \.element.tick) { index, section in
                    ConstantGroup(section: section, index: index, player: player, catalog: catalog, scores: options.scores)
                        .listRowInsets(EdgeInsets()).listRowBackground(Color.clear).listRowSeparator(.hidden)
                }
            }
        }
        .listStyle(.insetGrouped)
        .disabled(action != nil)
        .toolbar {
            Button("筛选", systemImage: filtered ? "line.3.horizontal.decrease.circle.fill" : "line.3.horizontal.decrease.circle") {
                filtering = true
            }
            .tint(.primary)
            .disabled(action != nil)
        }
        .sheet(isPresented: $filtering) {
            CatalogFilterSheet(filters: $options.filters, catalog: catalog, game: game, includeChartFilters: false)
        }
        .sheet(item: $share) { $0 }
        .modifier(DetailToastModifier(toast: toast))
        .onChange(of: options) {
            UserDefaults.standard.set(try? JSONEncoder().encode(options), forKey: preferences + "options")
        }
        .onDisappear { persistRange() }
        .task(id: store.library) {
            guard let library = store.library else { return }
            updating = true
            failed = false
            do {
                let result = try await IosConstants.shared.load(catalog: catalog, profile: player, library: library)
                if !Task.isCancelled { table = result }
            } catch { if !Task.isCancelled { failed = true } }
        }
        .task(id: request) { await select(request) }
        .task(id: [lower, upper]) {
            guard selection != nil else { return }
            updating = true
            try? await Task.sleep(for: .milliseconds(180))
            if !Task.isCancelled, let selection { refresh(selection) }
        }
        .task(id: action) {
            if let action { await export(action) }
        }
    }

    private var summary: String {
        if updating { return L10n.text("正在更新定数表…") }
        let total = sections.reduce(0) { $0 + $1.charts.count }
        let text = !mai && options.special ? L10n.format("@1 张 WE 谱面 · @2 个星级组", "\(total)", "\(sections.count)")
            : L10n.format("@1 张谱面 · @2 个定数", "\(total)", "\(sections.count)")
        return text + (filtered ? L10n.text(" · 已筛选") : "")
    }

    private func range(_ low: Double, _ high: Double) -> CatalogFilters {
        var value = options.filters
        value.lower = low
        value.upper = high
        return value.shared
    }

    private func bound(_ minimum: Bool) -> Binding<Double> {
        Binding(get: { minimum ? lower : upper }, set: { value in
            guard let selection else { return }
            let request = range(minimum ? value : min(value, lower), minimum ? max(value, upper) : value)
            let result = selection.constrain(request: request, previous: range(lower, upper))
            guard lower != result.minLevel || upper != result.maxLevel else { return }
            updating = true
            lower = result.minLevel
            upper = result.maxLevel
        })
    }

    private func select(_ request: ConstantRequest) async {
        guard let table = request.table else { return }
        updating = true
        failed = false
        selection = nil
        do {
            let result = try await IosConstants.shared.select(table: table, filters: request.options.filters.shared,
                favorites: request.favorites, special: request.options.special, scores: request.options.scores)
            try Task.checkCancellation()
            selection = result
            let current = range(lower, upper)
            let adjusted = result.constrain(request: current, previous: current)
            lower = adjusted.minLevel
            upper = adjusted.maxLevel
            refresh(result)
        } catch { if !Task.isCancelled { failed = true } }
    }

    private func refresh(_ result: ConstantSelection) {
        sections = result.sections(filter: range(lower, upper))
        updating = false
        persistRange()
    }

    private func persistRange() {
        UserDefaults.standard.set(lower, forKey: preferences + "lower")
        UserDefaults.standard.set(upper, forKey: preferences + "upper")
    }

    private func exportButton(_ mode: BestImageExport, _ title: String, _ symbol: String) -> some View {
        Button { action = mode } label: {
            HStack(spacing: 6) {
                if action == mode { ProgressView().controlSize(.small) }
                else { Image(systemName: symbol) }
                Text(title).lineLimit(1).minimumScaleFactor(0.75)
            }.frame(maxWidth: .infinity)
        }
    }

    private func export(_ mode: BestImageExport) async {
        defer { action = nil }
        let document = ConstantPoster(player: player, catalog: catalog, bridge: store.bridge, sections: sections,
            filters: options.filters, special: options.special, scores: options.scores, dark: scheme == .dark,
            lower: lower, upper: upper)
        do {
            let url = try await document.file()
            switch mode {
            case .save:
                defer { try? FileManager.default.removeItem(at: url) }
                try await BestImageExport.saveToAlbum(url)
                toast.show(L10n.text("图片已保存到相册"))
            case .share:
                share = BestShare(url: url)
            }
        } catch {
            if !Task.isCancelled { toast.show(mode == .save ? L10n.text("保存失败") : L10n.text("分享失败")) }
        }
    }
}
