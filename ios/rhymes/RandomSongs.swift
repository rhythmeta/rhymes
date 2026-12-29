import Shared
import SwiftUI

struct RandomSongs: View {
    @Environment(AppStore.self) private var store
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let player: Profile
    @State private var loadedCatalog: InstalledCatalog?
    @State private var pool: [CatalogSong] = []
    @State private var results: [CatalogSong] = []
    @State private var spinning = false

    var body: some View {
        let catalog = store.state(player.game).catalog
        Group {
            if let catalog {
                List {
                    Section {
                        ForEach(Array(results.enumerated()), id: \.offset) { _, song in
                            SongDetailLink(player: player, song: song, catalog: catalog) {
                                SongRow(song: song, favorite: store.favorites(player.game).contains(song.id),
                                        catalog: catalog, game: player.game)
                            }
                        }
                    }.disabled(spinning)
                    Button("立刻随机抽取", systemImage: "dice.fill") { spinning = true }
                        .disabled(pool.isEmpty || spinning)
                }
                .task(id: catalog) {
                    guard loadedCatalog !== catalog else { return }
                    guard let songs = try? await store.bridge.browse(catalog: catalog, profile: player, text: "",
                        filters: CatalogFilters.companion.defaults(game: player.game), favorites: [],
                        sort: "default", ascending: true, community: nil), !Task.isCancelled else { return }
                    loadedCatalog = catalog
                    pool = songs
                    results = draw()
                }
                .task(id: spinning) {
                    guard spinning else { return }
                    defer { spinning = false }
                    for tick in 0..<(reduceMotion ? 1 : 10) {
                        if tick > 0 { try? await Task.sleep(for: .milliseconds(50 + tick * 12)) }
                        guard !Task.isCancelled else { return }
                        let next = draw()
                        for index in results.indices where tick <= 5 + index * 2 {
                            results[index] = next[index]
                        }
                    }
                }
            } else {
                MissingCatalog(game: player.game)
            }
        }.navigationTitle("随机歌曲")
    }

    private func draw() -> [CatalogSong] {
        (0..<3).compactMap { _ in pool.randomElement() }
    }
}
