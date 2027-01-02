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
        let order: Int

        init(player: Profile, catalog: InstalledCatalog, library: Library, order: Int) {
            self.order = order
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
    private(set) var platinum: [Recommendation] = []
    private(set) var missingPlatinum: [Recommendation] = []
    private(set) var progress: RecommendationProgress?
    var visible = [10, 10, 10, 10]

    func ready(for request: Request) -> Bool { loaded == request }

    func load(_ request: Request, bridge: IosLibrary, refresh: Bool = false) async {
        guard refresh || !ready(for: request) else { return }
        revision += 1
        let current = revision
        error = nil
        do {
            let result = try await bridge.recommendations(
                catalog: request.catalog, profile: request.player, library: request.library,
                automatic: request.automatic, oldSlots: request.old, newSlots: request.recent,
                orderBy: RecommendationOrder.entries[request.order])
            guard !Task.isCancelled, revision == current else { return }
            recent = result.recent
            old = result.old
            platinum = result.platinum
            missingPlatinum = result.missingPlatinum
            progress = result.progress
            visible = [10, 10, 10, 10]
            loaded = request
        } catch {
            if !Task.isCancelled && revision == current { self.error = error.localizedDescription }
        }
    }
}
