import SwiftUI
import Shared

actor CollectibleImages {
    static let shared = CollectibleImages()
    private var pending: [URL: Task<URL, Error>] = [:]

    func file(_ url: URL) async throws -> URL {
        if let task = pending[url] { return try await task.value }
        let folder = URL.applicationSupportDirectory.appending(path: "rhymes/catalogs/maimai/collectible-images")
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
