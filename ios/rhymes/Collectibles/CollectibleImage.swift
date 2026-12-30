import SwiftUI
import Shared

actor CollectibleImages {
    static let shared = CollectibleImages()
    private var pending: [URL: Task<URL, Error>] = [:]

    func file(_ url: URL) async throws -> URL {
        if let task = pending[url] { return try await task.value }
        if url.absoluteString == "asset:///collectibles/114514.png" {
            guard let file = Bundle.main.url(forResource: "114514", withExtension: "png") else { throw URLError(.fileDoesNotExist) }
            return file
        }
        let game = url.host == "chusandump.rhythmeta.org" ? "chunithm" : "maimai"
        let folder = URL.applicationSupportDirectory.appending(path: "rhymes/catalogs/\(game)/collectible-images")
            .appending(path: url.deletingLastPathComponent().lastPathComponent)
        let file = folder.appending(path: url.lastPathComponent)
        if UIImage(contentsOfFile: file.path(percentEncoded: false)) != nil { return file }
        let task = Task {
            let (bytes, response) = try await URLSession.shared.data(from: url)
            guard (response as? HTTPURLResponse)?.statusCode == 200, UIImage(data: bytes) != nil else {
                throw URLError(.cannotDecodeContentData)
            }
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try bytes.write(to: file, options: .atomic)
            return file
        }
        pending[url] = task
        defer { pending[url] = nil }
        return try await task.value
    }
}

struct CollectibleImage<Placeholder: View>: View {
    let url: URL
    var fill = false
    @ViewBuilder var placeholder: () -> Placeholder
    @State private var image: UIImage?
    @State private var failed = false

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image).resizable().aspectRatio(contentMode: fill ? .fill : .fit)
            } else if failed || fill {
                placeholder()
            } else {
                ProgressView()
            }
        }
        .task(id: url) {
            image = nil
            failed = false
            let result = try? await CollectibleImages.shared.file(url)
            guard !Task.isCancelled else { return }
            image = result.flatMap { UIImage(contentsOfFile: $0.path(percentEncoded: false)) }
            failed = image == nil
        }
    }
}

struct CollectibleArtwork: View {
    let item: Collectible
    private var ratio: CGFloat {
        switch item.kind {
        case "uiframe": 764 / 140
        case "namePlate": 576 / 228
        case "plate": 720 / 116
        case "frame": 1080 / 452
        default: 1
        }
    }
    private var missing: some View { Text("暂无图片").font(.footnote).foregroundStyle(.secondary) }

    var body: some View {
        Color.clear.aspectRatio(ratio, contentMode: .fit).overlay {
            if let path = item.imageUrl, let url = URL(string: path) {
                CollectibleImage(url: url) { missing }
            } else { missing }
        }.accessibilityHidden(true)
    }
}

struct ArtworkActions: ViewModifier {
    let path: String?
    let toast: DetailToast
    @State private var artwork: URL?

    func body(content: Content) -> some View {
        content.contextMenu { imageMenu }
            .task(id: path) {
                artwork = nil
                guard let path, let url = URL(string: path) else { return }
                let file = try? await CollectibleImages.shared.file(url)
                if !Task.isCancelled { artwork = file }
            }
    }

    @ViewBuilder private var imageMenu: some View {
        if let artwork, let image = UIImage(contentsOfFile: artwork.path(percentEncoded: false)) {
            Button("复制图片", systemImage: "doc.on.doc") {
                UIPasteboard.general.image = image
                toast.show(L10n.text("已复制"))
            }
            Button("保存图片", systemImage: "square.and.arrow.down") {
                Task {
                    do {
                        try await BestImageExport.saveToAlbum(artwork)
                        toast.show(L10n.text("已保存到相册"))
                    } catch { toast.show(L10n.text("无法保存图片")) }
                }
            }
            ShareLink(item: artwork) { Label("分享图片", systemImage: "square.and.arrow.up") }
        }
    }
}
