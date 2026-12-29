import Shared
import SwiftUI

struct SongDetailLink<Label: View>: View {
    @Environment(SongNavigation.self) private var navigation
    @Environment(\.songTransitionNamespace) private var namespace
    @State private var sourceID = UUID()
    let player: Profile
    let song: CatalogSong
    let catalog: InstalledCatalog
    var preferredType: String? = nil
    @ViewBuilder let label: () -> Label

    var body: some View {
        let button = Button {
            navigation.open(.init(id: sourceID, player: player, song: song, catalog: catalog, preferredType: preferredType))
        } label: {
            label()
        }
        .buttonStyle(.plain)

        if let namespace {
            button.matchedTransitionSource(id: sourceID, in: namespace)
        } else {
            button
        }
    }
}
