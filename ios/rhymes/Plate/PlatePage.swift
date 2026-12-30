import Shared
import SwiftUI

struct PlatePage: View {
    @Environment(AppStore.self) private var store
    let player: Profile

    var body: some View {
        Group {
            if let catalog = store.state(player.game).catalog {
                PlateContent(player: player, catalog: catalog).id(ObjectIdentifier(catalog))
            } else {
                MissingCatalog(game: player.game)
            }
        }
        .task {
            if player.game == .chunithm { await store.chuniCollection.load(store.updates.chuniCollectibles) }
        }
        .navigationTitle("牌子进度")
        .navigationBarTitleDisplayMode(.large)
    }
}

private struct PlateContent: View {
    private struct Request: Equatable {
        let group: PlateGroup?
        let difficulty: String
        let goal: PlateGoal
        let remaining: Bool
    }

    let player: Profile
    let catalog: InstalledCatalog
    private let key: String
    @Environment(AppStore.self) private var store
    @State private var selection: PlateSelection
    @State private var groups: [PlateGroup]?
    @State private var progress: IosPlateProgress?
    @State private var filtering = false
    @State private var failed = false

    init(player: Profile, catalog: InstalledCatalog) {
        self.player = player
        self.catalog = catalog
        let key = "plate.\(player.game.name).\(player.id)"
        self.key = key
        let saved = UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(PlateSelection.self, from: $0) }
        _selection = State(initialValue: saved ?? PlateSelection(game: player.game))
    }

    var body: some View {
        let group = groups?.first { $0.name == selection.version }
        let request = Request(group: group, difficulty: selection.difficulty, goal: selection.goal, remaining: selection.remaining)
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 20) {
                    if failed {
                        ContentUnavailableView(L10n.text("无法读取牌子进度"), systemImage: "exclamationmark.triangle")
                    } else if groups?.isEmpty == true {
                        ContentUnavailableView(L10n.text("当前服务器暂无可用谱面"), systemImage: "music.note.list")
                    } else if let group, let progress {
                        PlateSummary(player: player, catalog: catalog, group: group, selection: selection, progress: progress)
                            .id("summary")
                        if progress.levels.isEmpty {
                            ContentUnavailableView(progress.hasCharts ? L10n.text("当前范围已全部完成") : L10n.text("当前难度暂无谱面"),
                                                   systemImage: progress.hasCharts ? "checkmark.circle" : "music.note.list")
                        } else {
                            ForEach(progress.levels, id: \.level) { level in
                                PlateLevelSection(player: player, catalog: catalog, level: level, goal: selection.goal)
                            }
                        }
                    } else {
                        ProgressView(L10n.text("正在读取牌子进度")).frame(maxWidth: .infinity, minHeight: 240)
                    }
                }.padding(16)
            }
            .onChange(of: selection) { previous, next in
                guard previous.version != next.version || previous.goal != next.goal ||
                        previous.difficulty != next.difficulty || previous.remaining != next.remaining else { return }
                proxy.scrollTo("summary", anchor: .top)
            }
        }
        .background(Color(.systemGroupedBackground))
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                let filtered = groups.map {
                    selection != PlateSelection(game: player.game).resolved(in: $0, game: player.game)
                } ?? false
                Button("筛选牌子", systemImage: filtered ? "line.3.horizontal.decrease.circle.fill" : "line.3.horizontal.decrease.circle") {
                    filtering = true
                }
                .tint(.primary)
                .disabled(group == nil)
            }
        }
        .sheet(isPresented: $filtering) {
            if let groups { PlateFilterSheet(game: player.game, groups: groups, selection: $selection) }
        }
        .onChange(of: selection) {
            UserDefaults.standard.set(try? JSONEncoder().encode(selection), forKey: key)
        }
        .task(id: store.library) {
            guard let library = store.library else { return }
            failed = false
            do {
                let result = try await IosPlates.shared.load(catalog: catalog, profile: player, library: library)
                try Task.checkCancellation()
                selection = selection.resolved(in: result, game: player.game)
                groups = result
            } catch { if !Task.isCancelled { failed = true } }
        }
        .task(id: request) {
            guard let group = request.group else { return }
            failed = false
            do {
                let value = try await IosPlates.shared.progress(catalog: catalog, group: group, goal: request.goal,
                    difficulty: request.difficulty, remaining: request.remaining)
                if !Task.isCancelled { progress = value }
            } catch { if !Task.isCancelled { failed = true } }
        }
    }
}
