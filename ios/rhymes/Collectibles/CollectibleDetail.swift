import Shared
import SwiftUI

struct CollectibleDetail: View {
    @Environment(AppStore.self) private var store
    let player: Profile
    let catalog: InstalledCatalog
    let item: Collectible
    @Environment(\.scenePhase) private var phase
    @State private var audio = PartnerVoice()
    @State private var toast = DetailToast()
    @State private var busy = false
    @State private var songs: [IosRelatedSong] = []
    @State private var related: [Collectible] = []
    @State private var artwork: URL?
    @State private var plays: [String: [Play]] = [:]

    private var isTitle: Bool { item.kind == "title" }
    private var owner: Profile? { store.library?.profiles.first { $0.id == player.id && $0.game == .maimai } }
    private var selected: Bool {
        if isTitle { return owner?.title == item.name }
        return MaiPresetAvatar.shared.fromFile(name: owner?.avatarFile)?.int32Value == item.id
    }
    private var field: String { isTitle ? "称号" : "头像" }

    var body: some View {
        let translation = item.translations["zh-Hans"]
        List {
            Section {
                VStack(spacing: 12) {
                    if isTitle {
                        Button { copy(item.name) } label: { TitleRibbon(item: item) }
                    } else {
                        CollectibleArtwork(item: item)
                            .frame(maxWidth: ["plate", "frame"].contains(item.kind) ? .infinity : 210)
                            .contextMenu { imageMenu }
                        Button(item.displayName) { copy(item.displayName) }.font(.headline)
                    }
                    Button("ID " + String(item.id)) { copy(String(item.id)) }.font(.subheadline).foregroundStyle(.secondary)
                }.buttonStyle(.plain).frame(maxWidth: .infinity)
            }
            if item.kind == "partner" {
                PartnerSection(id: item.id, store: store.updates.partners, audio: audio)
            }
            if isTitle || item.kind == "icon" {
                Button {
                    busy = true
                    Task { await apply() }
                } label: {
                    HStack {
                        if busy { ProgressView() }
                        Text((selected ? "当前" : "设为当前") + field)
                    }.frame(maxWidth: .infinity)
                }.disabled(selected || busy || owner == nil)
            }
            if isTitle { info("原文", item.name, translation?.name, allowBlank: true) }
            info("说明", item.descriptionText(translation: nil), item.descriptionText(translation: translation))
            info("获取条件", item.condition, translation?.condition)
            associated("partner", "关联搭档")
            associated("chara", "关联旅行伙伴")
            if !songs.isEmpty {
                Section("关联歌曲") {
                    ForEach(songs.indices, id: \.self) { index in
                        let match = songs[index]
                        if let song = match.song {
                            SongDetailLink(player: owner ?? player, song: song, catalog: catalog, preferredType: match.preferredType) {
                                SongRow(song: song,
                                        catalog: catalog, game: .maimai, plays: plays[song.id] ?? [], scrollsText: true)
                            }
                        } else {
                            NavigationLink {
                                UnlistedSong(player: player, catalog: catalog, ref: match.ref)
                            } label: { UnlistedSongLabel(ref: match.ref) }
                        }
                    }
                }
            }
        }
        .navigationTitle("收藏品详情")
        .navigationBarTitleDisplayMode(.large)
        .modifier(DetailToastModifier(toast: toast))
        .task(id: audio.playbackID) {
            await audio.playback(store: store.updates.partners, toast: toast)
        }
        .onChange(of: phase) { if phase != .active { audio.play(nil) } }
        .onDisappear { audio.play(nil) }
        .task {
            if let path = item.imageUrl, let url = URL(string: path) {
                artwork = try? await CollectibleImages.shared.file(url)
            }
        }
        .task {
            related = item.relatedItems(all: catalog.collectibles)
            songs = (try? await IosCollectibles.shared.songs(catalog: catalog, server: player.server, item: item)) ?? []
            if !songs.isEmpty {
                let history = store.library?.plays.filter { $0.profileId == player.id && $0.songId != nil } ?? []
                plays = Dictionary(grouping: history) { $0.songId ?? "" }
            }
        }
    }

    @ViewBuilder private var imageMenu: some View {
        if let artwork, let image = UIImage(contentsOfFile: artwork.path(percentEncoded: false)) {
            Button("复制图片", systemImage: "doc.on.doc") {
                UIPasteboard.general.image = image
                toast.show("已复制")
            }
            Button("保存图片", systemImage: "square.and.arrow.down") {
                Task {
                    do {
                        try await BestImageExport.saveToAlbum(artwork)
                        toast.show("已保存到相册")
                    } catch { toast.show("无法保存图片") }
                }
            }
            ShareLink(item: artwork) { Label("分享图片", systemImage: "square.and.arrow.up") }
        }
    }

    @ViewBuilder private func associated(_ kind: String, _ label: String) -> some View {
        let matches = related.filter { $0.kind == kind }
        if !matches.isEmpty {
            Section(label) {
                ForEach(matches, id: \.key) { other in
                    NavigationLink {
                        CollectibleDetail(player: player, catalog: catalog, item: other)
                    } label: {
                        HStack {
                            CollectibleArtwork(item: other).frame(width: kind == "partner" ? 72 : 56)
                            VStack(alignment: .leading) {
                                Text(other.displayName)
                                Text(verbatim: "ID \(other.id)").font(.footnote).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder private func info(_ label: String, _ original: String?, _ translated: String?, allowBlank: Bool = false) -> some View {
        if let original, allowBlank || !original.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            Section(label) {
                VStack(alignment: .leading, spacing: 8) {
                    Button(original) { copy(original) }
                    if let translated, !translated.isEmpty, translated != original {
                        Button(translated) { copy(translated) }.foregroundStyle(.secondary)
                    }
                }.buttonStyle(.plain).multilineTextAlignment(.leading)
            }
        }
    }

    private func copy(_ value: String) {
        UIPasteboard.general.string = value
        toast.show("已复制")
    }

    private func apply() async {
        defer { busy = false }
        do {
            var file: String?
            var bytes: Data?
            if !isTitle {
                guard let path = item.imageUrl, let url = URL(string: path) else { throw URLError(.badURL) }
                let local = try await CollectibleImages.shared.file(url)
                bytes = try Data(contentsOf: local)
                file = "icon-\(item.id)-\(UUID()).png"
            }
            guard let owner else { return }
            let updated = IosCollectibles.shared.applying(item: item, profile: owner, file: file)
            try store.commit(updated, original: owner, image: bytes)
            toast.show("已更新" + field)
        } catch { toast.show("无法更新" + field) }
    }
}
