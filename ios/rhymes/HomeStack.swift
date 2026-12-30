import Shared
import SwiftUI

struct HomeStack: View {
    let player: Profile
    @Environment(AppStore.self) private var store
    @State private var report: OverPowerReport?
    @State private var failed = false
    @State private var loaded: Request?

    private struct Request: Equatable {
        let player: Profile
        let catalog: InstalledCatalog
        let library: Library
        let latest: String
    }

    private var request: Request? {
        guard player.game == .chunithm, let catalog = store.state(player.game).catalog,
              let library = store.library else { return nil }
        return Request(player: player, catalog: catalog, library: library,
                       latest: catalog.versions.current(player.game, player.server))
    }

    var body: some View {
        let key = request
        NavigationStack {
            Home(player: player, overPower: loaded == key ? report : nil, overPowerFailed: loaded == key && failed)
        }
        .task(id: key) {
            guard let key else {
                loaded = nil
                report = nil
                failed = false
                return
            }
            guard loaded != key || failed else { return }
            do {
                let result = try await IosOverPower.shared.load(catalog: key.catalog, profile: player,
                                                                library: key.library, latest: key.latest)
                try Task.checkCancellation()
                report = result
                failed = false
            } catch {
                guard !Task.isCancelled else { return }
                report = nil
                failed = true
            }
            loaded = key
        }
    }
}
