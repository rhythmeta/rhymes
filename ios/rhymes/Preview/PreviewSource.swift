import Foundation
import Shared

// Kotlin models are immutable snapshots. ChartPreviews serializes its mutable caches.
nonisolated struct PreviewSource: @unchecked Sendable {
    let repository: IosPreviews
    let song: CatalogSong
    let game: Game
    let type: String
    let initial: String
    let jacket: URL?
    let profile: Profile
    let player: String
    let playerTitle: String
    let rating: Double

    @MainActor init(detail: DetailSong, type: String, store: AppStore, initial: String) {
        let profile = detail.context.profile
        let data = store.state(profile.game)
        repository = IosPreviews(repository: store.updates.previews)
        song = detail.raw
        game = profile.game
        self.type = type
        self.initial = initial
        jacket = detail.url
        self.profile = profile
        player = profile.name
        playerTitle = profile.chuniPreviewTitle()
        rating = store.library?.best(profile: profile, catalog: data.catalog,
            automaticVersion: data.versions.current(profile.game, profile.server))?.rating ?? 0
    }

    @MainActor func options() async throws -> [PreviewChoice] {
        try await repository.options(game: game, song: song, type: type)
    }
}
