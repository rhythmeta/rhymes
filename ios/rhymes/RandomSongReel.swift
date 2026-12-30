import Shared
import SwiftUI

struct RandomSongReel: View {
    let catalog: InstalledCatalog?
    let game: Game
    let target: CatalogSong?
    let fillers: [Int]
    let artwork: [UIImage]
    let start: Date?
    let index: Int
    let compact: Bool

    private static let curve = UnitCurve.bezier(startControlPoint: .init(x: 0.4, y: 0),
                                               endControlPoint: .init(x: 0.2, y: 1))

    static func duration(_ index: Int) -> TimeInterval { 2 + Double(index) * 0.4 }

    var body: some View {
        GeometryReader { proxy in
            let size = min(compact ? 70 : 85, max(1, proxy.size.width - 6))
            if let target, let catalog {
                TimelineView(.animation(paused: start == nil)) { clock in
                    let elapsed = start.map { clock.date.timeIntervalSince($0) } ?? 0
                    let progress = min(1, max(0, elapsed / Self.duration(index)))
                    let position = Self.curve.value(at: progress) * Double(fillers.count)
                    let first = Int(position)
                    ZStack {
                        // Keep the winner mounted. Skipping drops the fillers in the same frame.
                        Jacket(song: target, catalog: catalog, game: game, size: size, radius: 12)
                            .id(target.id)
                            .offset(y: (Double(fillers.count) - position) * proxy.size.height)
                        ForEach(first..<min(first + 3, fillers.count), id: \.self) { row in
                            Group {
                                if artwork.isEmpty {
                                    Image(systemName: "questionmark.circle.fill")
                                        .font(.system(size: 40)).foregroundStyle(.gray.opacity(0.3))
                                } else {
                                    Image(uiImage: artwork[fillers[row] % artwork.count]).resizable().scaledToFill()
                                }
                            }
                                .frame(width: size, height: size)
                                .clipShape(.rect(cornerRadius: 12))
                                .offset(y: (Double(row) - position) * proxy.size.height)
                        }
                    }
                    .shadow(color: .black.opacity(0.15), radius: 4)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            } else {
                VStack(spacing: 4) {
                    Image(systemName: "questionmark.circle.fill")
                        .font(.system(size: 40)).foregroundStyle(.gray.opacity(0.3))
                    Text("准备好了吗？").font(.caption.bold()).foregroundStyle(.secondary)
                        .lineLimit(1).minimumScaleFactor(0.65)
                }.frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .background(.primary.opacity(0.03))
        .clipShape(.rect(cornerRadius: compact ? 14 : 20))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(fillers.isEmpty ? (target?.displayTitle(game: game) ?? L10n.text("准备好了吗？")) : L10n.text("随机歌曲"))
    }

    @concurrent static func thumbnail(_ path: String) async -> UIImage? {
        guard !Task.isCancelled else { return nil }
        let image: UIImage?
        if path.hasPrefix("/") {
            image = UIImage(contentsOfFile: path)
        } else if let url = URL(string: path), url.scheme == "https",
                  let (data, _) = try? await URLSession.shared.data(from: url) {
            image = UIImage(data: data)
        } else { return nil }
        return await image?.byPreparingThumbnail(ofSize: CGSize(width: 255, height: 255))
    }
}
