import Shared
import SwiftUI

struct RandomSongs: View {
    @Environment(AppStore.self) private var store
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let player: Profile

    @State private var count = 3
    @State private var filters: SongFilters
    @State private var showingFilters = false
    @State private var pool: IosRandomPool?
    @State private var results: [CatalogSong] = []
    @State private var showResults = false
    @State private var artwork: [UIImage] = []
    @State private var reelImages: [UIImage] = []
    @State private var reels: [[Int]] = []
    @State private var start: Date?
    @State private var feedback = 0
    @State private var plays: [String: [Play]] = [:]

    private var spinning: Bool { start != nil }
    private var game: Game { player.game }
    private static func scopeKey(_ game: Game) -> String { "random.\(game.name).scope" }

    init(player: Profile) {
        self.player = player
        var initial = SongFilters(game: player.game)
        let saved = UserDefaults.standard.string(forKey: Self.scopeKey(player.game))
        initial.scope = saved.flatMap(SongScope.init(rawValue:)) ??
            (UserDefaults.standard.bool(forKey: "random.\(player.game.name).unavailable") ? .all : .current)
        _filters = State(initialValue: initial)
    }

    private struct Query: Equatable {
        let catalog: InstalledCatalog?
        let filters: SongFilters
        let favorites: Set<String>
    }

    private struct History: Equatable {
        let library: Library?
        let ids: Set<String>
    }

    var body: some View {
        Group {
            let data = store.state(game)
            if data.catalog != nil || data.status == nil || data.status?.stage == .restoring {
                content(data.catalog)
            } else {
                MissingCatalog(game: game)
            }
        }
        .navigationTitle("随机歌曲")
        .navigationBarTitleDisplayMode(.large)
    }

    private func content(_ catalog: InstalledCatalog?) -> some View {
        let query = Query(catalog: catalog, filters: filters, favorites: filters.favorites ? store.favorites(game) : [])
        let history = History(library: results.isEmpty ? nil : store.library, ids: Set(results.map(\.id)))
        return ScrollView {
            VStack(spacing: PageTabLayout.spacing) {
                Picker("曲目数", selection: $count) {
                    Text("一次 3 首").tag(3)
                    Text("一次 4 首").tag(4)
                }
                .pickerStyle(.segmented).padding(.horizontal, 24)

                VStack(spacing: 24) {
                    HStack(spacing: 8) {
                        ForEach(0..<count, id: \.self) { index in
                            RandomSongReel(catalog: catalog, game: game,
                                target: results.indices.contains(index) ? results[index] : nil,
                                fillers: reels.indices.contains(index) ? reels[index] : [],
                                artwork: reelImages, start: start, index: index, compact: count == 4)
                        }
                    }
                    .allowsHitTesting(false)
                    .frame(height: count == 4 ? 84 : 120)
                    .padding(16)
                    .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 24))

                    Button(action: draw) {
                        Label(spinning ? L10n.text("直接跳过") : L10n.text("立刻随机抽取"), systemImage: spinning ? "forward.end.fill" : "dice.fill")
                            .font(.headline.bold()).frame(maxWidth: .infinity).padding(.vertical, 8)
                    }
                    .buttonStyle(.borderedProminent).padding(.horizontal, 24)
                    .disabled(!spinning && pool?.isEmpty != false)

                    if let catalog, showResults && !results.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            Text("抽选结果").font(.footnote.bold()).foregroundStyle(.secondary)
                                .padding(.leading, 8).padding(.bottom, 8)
                            ForEach(results.indices, id: \.self) { index in
                                let song = results[index]
                                SongDetailLink(player: player, song: song, catalog: catalog) {
                                    SongRow(song: song, catalog: catalog,
                                            game: game, plays: plays[song.id] ?? [], scrollsText: true)
                                }
                                .transition(reduceMotion ? .identity : .asymmetric(
                                    insertion: .move(edge: .bottom).combined(with: .opacity)
                                        .animation(.spring(response: 0.4, dampingFraction: 0.8)),
                                    removal: .opacity
                                ))
                            }
                        }
                        .transition(reduceMotion ? .identity : .opacity.animation(.easeInOut(duration: 0.5)))
                    }
                }
            }
            .padding(.horizontal, 16).padding(.top, PageTabLayout.spacing).padding(.bottom, 40)
        }
        .background(Color(.systemGroupedBackground))
        .toolbar {
            Button("筛选", systemImage: "line.3.horizontal.decrease.circle") { showingFilters = true }
                .disabled(catalog == nil)
                .tint(filters == SongFilters(game: game) ? Color.primary : .blue)
        }
        .sheet(isPresented: $showingFilters) {
            if let catalog { CatalogFilterSheet(filters: $filters, catalog: catalog, game: game) }
        }
        .onChange(of: query, initial: true) {
            pool = catalog.map { store.bridge.randomPool(catalog: $0, profile: player,
                                                       filters: query.filters.shared, favorites: query.favorites) }
        }
        .task(id: history) {
            guard let library = history.library else { plays = [:]; return }
            let rows = try? await store.bridge.randomHistory(library: library, profile: player, ids: history.ids)
            if !Task.isCancelled { plays = Dictionary(grouping: rows ?? []) { $0.songId ?? "" } }
        }
        .onChange(of: filters.scope) {
            UserDefaults.standard.set(filters.scope.rawValue, forKey: Self.scopeKey(game))
        }
        .onChange(of: count) { reset() }
        .onChange(of: catalog) { reset(); artwork = [] }
        .onChange(of: reduceMotion) { if reduceMotion && spinning { finish() } }
        .sensoryFeedback(.impact(weight: .medium), trigger: feedback)
        .task(id: results.isEmpty) {
            guard !results.isEmpty, let catalog, !reduceMotion, artwork.isEmpty else { return }
            await prepareArtwork(catalog)
        }
        .task(id: start) {
            guard let started = start else { return }
            try? await Task.sleep(for: .seconds(RandomSongReel.duration(reels.count - 1)))
            if !Task.isCancelled && start == started { finish() }
        }
        .onDisappear { if spinning { reset() } }
    }

    private func prepareArtwork(_ catalog: InstalledCatalog) async {
        guard let paths = try? await store.bridge.reelArtwork(catalog: catalog, profile: player) else { return }
        await withTaskGroup(of: UIImage?.self) { group in
            for path in paths {
                group.addTask { await RandomSongReel.thumbnail(path) }
            }
            for await image in group {
                guard !Task.isCancelled else { return }
                if let image {
                    artwork.append(image)
                    if spinning && artwork.count <= 8 { reelImages = artwork }
                }
            }
        }
    }

    private func draw() {
        if spinning { finish(); return }
        guard let pool, !pool.isEmpty else { return }
        showResults = false
        results = pool.draw(count: Int32(count))
        guard !reduceMotion else { finish(); return }
        reelImages = artwork
        reels = results.map { _ in (0..<20).shuffled() }
        start = .now
    }

    private func finish() {
        start = nil
        reels = []
        reelImages = []
        withAnimation(reduceMotion ? nil : .spring(response: 0.4, dampingFraction: 0.8)) {
            showResults = true
        }
        feedback += 1
    }

    private func reset() {
        start = nil
        reels = []
        reelImages = []
        showResults = false
        results = []
    }
}
