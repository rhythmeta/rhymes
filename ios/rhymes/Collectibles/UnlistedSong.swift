import Shared
import SwiftUI

struct UnlistedSongLabel: View {
    let ref: CollectibleSong
    var body: some View {
        let id = ref.id.map { "ID \($0)" }
        VStack(alignment: .leading, spacing: 4) {
            Text(ref.title.isEmpty ? id ?? L10n.text("未命名") : ref.title)
            Text([id, L10n.text("当前曲库暂未收录")].compactMap { $0 }.joined(separator: " · "))
                .font(.footnote).foregroundStyle(.secondary)
        }
    }
}

struct UnlistedSongCard: View {
    let ref: CollectibleSong

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: "music.note")
                .font(.title2).foregroundStyle(.secondary)
                .frame(width: 52, height: 52)
                .background(.quaternary, in: .rect(cornerRadius: 12))
                .accessibilityHidden(true)
            UnlistedSongLabel(ref: ref)
                .font(.system(size: 15, weight: .semibold))
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: "chevron.right")
                .font(.footnote.bold()).foregroundStyle(.tertiary)
                .accessibilityHidden(true)
        }
        .padding(.vertical, 12).padding(.horizontal, 14)
        .background(.ultraThinMaterial, in: .rect(cornerRadius: 14))
        .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(.secondary.opacity(0.12)) }
        .contentShape(.rect)
    }
}

struct UnlistedSong: View {
    let player: Profile
    @Environment(AppStore.self) private var store
    let catalog: InstalledCatalog?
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
                                if item.isTitle { TitleRibbon(game: player.game, item: item) } else { Text(item.displayName) }
                                Text(verbatim: "ID \(item.id)").font(.footnote).foregroundStyle(.secondary)
                                if item.kind != "trophy", let text = item.condition, !text.isEmpty {
                                    Text(text)
                                    if let translated = item.translations[L10n.language]?.condition,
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
        .task { linked = (try? await IosCollectibles.shared.linked(catalog: catalog, index: player.game == .chunithm ? store.chuniCollection.index : nil, ref: ref)) ?? [] }
    }
}
