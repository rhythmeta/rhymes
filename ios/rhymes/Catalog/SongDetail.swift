import SwiftUI
import Shared

struct Jacket: View {
    @Environment(AppStore.self) private var store
    let song: CatalogSong
    let catalog: InstalledCatalog
    let game: Game
    var size: CGFloat = 64
    var radius: CGFloat? = nil
    @State private var local: UIImage?

    var body: some View {
        let _ = store.state(game).covers?.saved
        let path = store.bridge.cover(catalog: catalog, song: song)
        RoundedRectangle(cornerRadius: radius ?? size * 0.14).fill(game.color.opacity(0.12))
            .frame(width: size, height: size)
            .overlay {
                if let local {
                    Image(uiImage: local).resizable().scaledToFill()
                } else {
                    Image(systemName: "music.note").foregroundStyle(game.color)
                    if let path, path.hasPrefix("https://") {
                        AsyncImage(url: URL(string: path)) { $0.image?.resizable().scaledToFill() }
                    }
                }
            }
            .clipShape(.rect(cornerRadius: radius ?? size * 0.14)).accessibilityHidden(true)
            .task(id: path) {
                guard let path, path.hasPrefix("/") else { local = nil; return }
                let image = await Task.detached { UIImage(contentsOfFile: path) }.value
                let ready = await image?.byPreparingThumbnail(ofSize: CGSize(width: size * 3, height: size * 3))
                if !Task.isCancelled { local = ready ?? image }
            }
    }
}

struct SongDetail: View {
    @Environment(AppStore.self) private var store
    let player: Profile
    let song: CatalogSong
    let catalog: InstalledCatalog
    var preferredType: String? = nil
    @State private var community = SongCommunity()

    var body: some View {
        let _ = store.state(player.game).covers?.saved
        let detail = DetailSong(context: IosSongDetail(profile: player, song: song, catalog: catalog),
                                community: community, aliasesStore: store.cloud.aliases(player.game), bridge: store.bridge)
        SongDetailPage(song: detail, preferredType: preferredType)
            .task(id: player.game) { try? await detail.aliasesStore.refresh(store.cloud) }
            .task(id: store.cloud.user?.id) { await community.load(detail, cloud: store.cloud) }
    }
}
