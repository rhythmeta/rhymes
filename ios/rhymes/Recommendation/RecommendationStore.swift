import Foundation
import Shared

@MainActor @Observable
final class RecommendationStore {
    struct Request: Equatable {
        let player: Profile
        let catalog: InstalledCatalog
        let library: Library
        let automatic: String
        let old: Int32
        let recent: Int32

        init(player: Profile, catalog: InstalledCatalog, library: Library) {
            self.player = player
            self.catalog = catalog
            self.library = library
            automatic = catalog.versions.current(player.game, player.server)
            let options = BestOptions(player: player)
            old = Int32(options.old)
            recent = Int32(options.recent)
        }
    }

    private var loaded: Request?
    private var revision = 0
    private(set) var recent: [Recommendation] = []
    private(set) var old: [Recommendation] = []
    private(set) var error: String?
    var visibleRecent = 10
    var visibleOld = 10

    func ready(for request: Request) -> Bool { loaded == request }

    func load(_ request: Request, bridge: IosLibrary, refresh: Bool = false) async {
        guard refresh || !ready(for: request) else { return }
        revision += 1
        let current = revision
        error = nil
        do {
            let result = try await bridge.recommendations(
                catalog: request.catalog, profile: request.player, library: request.library,
                automatic: request.automatic, oldSlots: request.old, newSlots: request.recent)
            guard !Task.isCancelled, revision == current else { return }
            recent = result.recent
            old = result.old
            visibleRecent = 10
            visibleOld = 10
            loaded = request
        } catch {
            if !Task.isCancelled && revision == current { self.error = error.localizedDescription }
        }
    }
}
