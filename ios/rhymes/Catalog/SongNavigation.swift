import Shared
import SwiftUI

@MainActor @Observable
final class SongNavigation {
    struct Selection: Identifiable {
        let id: UUID
        let player: Profile
        let song: CatalogSong
        let catalog: InstalledCatalog
        var preferredType: String? = nil
    }

    var selection: Selection?
    // SwiftUI clears the binding before the reverse zoom has finished.
    private(set) var presenting = false

    func open(_ item: Selection) {
        guard !presenting else { return }
        presenting = true
        selection = item
    }

    func finishDismissal() {
        presenting = false
    }
}

extension EnvironmentValues {
    @Entry var songTransitionNamespace: Namespace.ID?
}
