import Shared
import SwiftUI

struct UnlistedSongLabel: View {
    let ref: CollectibleSong
    var body: some View {
        let id = ref.id.map { "ID \($0)" }
        VStack(alignment: .leading, spacing: 4) {
            Text(ref.title.isEmpty ? id ?? "未命名" : ref.title)
            Text([id, "当前曲库暂未收录"].compactMap { $0 }.joined(separator: " · "))
                .font(.footnote).foregroundStyle(.secondary)
        }
    }
}

struct UnlistedSong: View {
    let player: Profile
    let catalog: InstalledCatalog
    let ref: CollectibleSong
    @State private var linked: [Collectible] = []

    var body: some View {
        List {
            UnlistedSongLabel(ref: ref)
            if !linked.isEmpty {
                Section("关联收藏品") {
                    ForEach(linked, id: \.key) { item in
                        NavigationLink {
                            CollectibleDetail(player: player, catalog: catalog, item: item)
                        } label: {
                            VStack(alignment: .leading, spacing: 6) {
                                if item.kind == "title" { TitleRibbon(item: item) } else { Text(item.displayName) }
                                Text(verbatim: "ID \(item.id)").font(.footnote).foregroundStyle(.secondary)
                                if let text = item.condition, !text.isEmpty {
                                    Text(text)
                                    if let translated = item.translations["zh-Hans"]?.condition,
                                       translated != text, !translated.isEmpty {
                                        Text(translated).foregroundStyle(.secondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("歌曲详情")
        .navigationBarTitleDisplayMode(.large)
        .task { linked = (try? await IosCollectibles.shared.linked(catalog: catalog, ref: ref)) ?? [] }
    }
}
