import SwiftUI
import Shared

// Only local files use this cache. Remote images keep their existing loaders.
struct LocalThumbnail: View {
    let path: String
    let size: CGFloat
    var revision = ""
    var placeholder: Image? = nil
    @Environment(\.displayScale) private var scale
    @State private var loaded: (key: String, image: UIImage)?

    private static let cache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.totalCostLimit = 32 * 1024 * 1024
        cache.countLimit = 256
        return cache
    }()

    var body: some View {
        let pixels = max(1, Int(ceil(size * scale)))
        let key = "\(pixels):\(revision):\(path)"
        let image = loaded?.key == key ? loaded?.image : Self.cache.object(forKey: key as NSString)
        Color.clear.overlay {
            if let image {
                Image(uiImage: image).resizable().scaledToFill()
            } else {
                placeholder
            }
        }
        .task(id: key) {
            if let image {
                if loaded?.key != key { loaded = (key, image) }
                return
            }
            guard !Task.isCancelled,
                  let image = await Task.detached(priority: .utility, operation: {
                      UIImage(contentsOfFile: path)
                  }).value, !Task.isCancelled else { return }
            let target = CGSize(width: pixels, height: pixels)
            let ready = await image.byPreparingThumbnail(ofSize: target) ?? image
            guard !Task.isCancelled else { return }
            let cost = ready.cgImage.map { $0.bytesPerRow * $0.height } ?? pixels * pixels * 4
            Self.cache.setObject(ready, forKey: key as NSString, cost: cost)
            loaded = (key, ready)
        }
    }
}

struct Jacket: View {
    @Environment(AppStore.self) private var store
    let song: CatalogSong
    let catalog: InstalledCatalog
    let game: Game
    var size: CGFloat = 64
    var radius: CGFloat? = nil

    var body: some View {
        let _ = store.state(game).covers?.saved
        let path = store.bridge.cover(catalog: catalog, song: song)
        RoundedRectangle(cornerRadius: radius ?? size * 0.14).fill(game.color.opacity(0.12))
            .frame(width: size, height: size)
            .overlay {
                if let path, path.hasPrefix("/") {
                    LocalThumbnail(path: path, size: size, revision: catalog.manifest.digest ?? catalog.manifest.version,
                                   placeholder: Image(systemName: "music.note")).foregroundStyle(game.color)
                } else {
                    Image(systemName: "music.note").foregroundStyle(game.color)
                    if let path, path.hasPrefix("https://") {
                        AsyncImage(url: URL(string: path)) { $0.image?.resizable().scaledToFill() }
                    }
                }
            }
            .clipShape(.rect(cornerRadius: radius ?? size * 0.14)).accessibilityHidden(true)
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
            .task(id: player.game) { if player.game != .ongeki { try? await detail.aliasesStore.refresh(store.cloud) } }
            .task(id: store.cloud.user?.id) { if player.game != .ongeki { await community.load(detail, cloud: store.cloud) } }
    }
}
