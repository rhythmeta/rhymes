import Shared
import SwiftUI

struct CollectibleDetail: View {
    @Environment(AppStore.self) private var store
    let player: Profile
    let catalog: InstalledCatalog?
    let item: Collectible
    @Environment(\.scenePhase) private var phase
    @State private var audio = CollectibleVoicePlayer()
    @State private var voicePage = 1
    @State private var toast = DetailToast()
    @State private var busy = false
    @AppStorage("ongeki.collectibles.printMode") private var printMode = 1
    @AppStorage("ongeki.collectibles.appearance.0") private var original = Int(CardAppearance.companion.defaults(mode: 0).value)
    @AppStorage("ongeki.collectibles.appearance.1") private var standard = Int(CardAppearance.companion.defaults(mode: 1).value)
    @AppStorage("ongeki.collectibles.appearance.2") private var holographic = Int(CardAppearance.companion.defaults(mode: 2).value)
    @State private var customizing = false
    @State private var patches: [CardPatch] = []

    private var appearance: Binding<Int> {
        switch printMode {
        case 0: $original
        case 2: $holographic
        default: $standard
        }
    }

    @State private var songs: [IosRelatedSong] = []
    @State private var unlistedSong: CollectibleSong?
    @State private var related: [Collectible] = []
    @State private var plays: [String: [Play]] = [:]

    private var isTitle: Bool { item.isTitle }
    private var owner: Profile? { store.library?.profiles.first { $0.id == player.id && $0.game == player.game } }
    private var field: String {
        switch item.kind {
        case "characters": L10n.text("预览角色")
        case "namePlate": L10n.text("预览姓名框")
        case "icon": L10n.text("头像")
        default: L10n.text("称号")
        }
    }

    private func selection(_ variant: ChuniIllustration? = nil) -> some View {
        let selected = owner.map { profile in
            if profile.game == .chunithm {
                return IosCollectibles.shared.selected(item: item, profile: profile, variant: variant)
            }
            if isTitle { return profile.title == item.name }
            return MaiPresetAvatar.shared.fromFile(name: profile.avatarFile)?.int32Value == item.id
        } ?? false
        return Button {
            busy = true
            Task { await apply(variant) }
        } label: {
            HStack {
                if busy { ProgressView() }
                Text(L10n.format(selected ? "当前@1" : "设为当前@1", field))
            }.frame(maxWidth: .infinity)
        }.disabled(selected || busy || owner == nil)
    }

    var body: some View {
        Group {
            if let card = item.card {
                cardPage(card)
            } else {
                itemList
            }
        }
        .navigationDestination(item: $unlistedSong) { ref in
            UnlistedSong(player: player, catalog: catalog, ref: ref)
        }
        .navigationTitle("收藏品详情")
        .navigationBarTitleDisplayMode(.large)
        .modifier(DetailToastModifier(toast: toast))
        .task(id: audio.playbackID) {
            await audio.playback(store: store.updates, toast: toast)
        }
        .onChange(of: phase) { if phase != .active { audio.play(nil) } }
        .onDisappear { audio.play(nil) }
        .task {
            related = IosCollectibles.shared.related(catalog: catalog, item: item)
            songs = (try? await IosCollectibles.shared.songs(catalog: catalog, server: player.server, item: item)) ?? []
            if !songs.isEmpty {
                guard let library = store.library else { plays = [:]; return }
                let history = try? await store.bridge.songHistory(library: library, profile: player)
                if !Task.isCancelled { plays = history ?? [:] }
            }
        }
    }

    // The rotating card and its shadow need to extend beyond the row bounds.
    private func cardPage(_ card: OngekiCard) -> some View {
        let translated = item.translations[L10n.language]?.card
        return ScrollView {
            VStack(spacing: 20) {
                if item.imageUrl != nil {
                    PrintedCard(item: item, card: card, printed: printMode != 0, foil: printMode == 2,
                                settings: CardAppearance(value: Int32(appearance.wrappedValue)).forArtwork(layered: !patches.isEmpty),
                                patches: patches, toast: toast)
                        .frame(maxWidth: 480)
                }
                header
                    .padding(16)
                    .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 24))
                cardInfo(L10n.text("最大攻击力"), card.powerText)
                cardInfo(L10n.text("技能"), card.skill.summary, translated?.skill?.summary)
                cardInfo(L10n.text("超解花技能"), card.enhanced.summary, translated?.enhanced?.summary)
            }
            .padding(.horizontal, 20)
            .padding(.bottom, 20)
        }
        .background(Color(.systemGroupedBackground))
        .task(id: item.id) {
            patches = []
            let loaded = await CardPatch.load(item.id)
            if !Task.isCancelled { patches = loaded }
        }
        .sheet(isPresented: $customizing) {
            CardCustomization(mode: printMode, patches: patches, value: appearance)
        }
    }

    private func cardInfo(_ label: String, _ value: String, _ translated: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(label).font(.subheadline.weight(.medium)).foregroundStyle(.secondary).padding(.leading, 16)
            VStack(alignment: .leading, spacing: 8) {
                Button { copy(value) } label: { Text(verbatim: value) }
                if let translated, !translated.isEmpty, translated != value {
                    Button { copy(translated) } label: { Text(verbatim: translated).foregroundStyle(.secondary) }
                }
            }
            .buttonStyle(.plain).multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading).padding(16)
            .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 20))
        }
    }

    private var header: some View {
        let translation = item.translations[L10n.language]
        return VStack(spacing: 12) {
            if isTitle {
                Button { copy(item.name) } label: { TitleRibbon(game: player.game, item: item) }
            } else {
                if item.card != nil, item.imageUrl != nil {
                    Picker(L10n.text("印刷预览"), selection: $printMode) {
                        Text(L10n.text("原图")).tag(0)
                        Text(L10n.text("普通印刷")).tag(1)
                        Text(L10n.text("镭射印刷")).tag(2)
                    }.pickerStyle(.segmented)
                    Button("自定义卡面", systemImage: "slider.horizontal.3") { customizing = true }
                        .buttonStyle(.bordered)
                } else if !item.textOnly {
                    CollectibleArtwork(item: item)
                        .frame(maxWidth: ["plate", "frame", "namePlate", "uiframe", "card", "ogPlate"].contains(item.kind) ? .infinity : 210)
                        .modifier(ArtworkActions(path: item.imageUrl, toast: toast))
                }
                Button(item.displayName) { copy(item.displayName) }.font(.headline)
                if let name = translation?.name, !name.isEmpty, name != item.name {
                    Button(name) { copy(name) }.font(.subheadline).foregroundStyle(.secondary)
                }
            }
            Button(item.idLabel) { copy(String(item.id)) }.font(.subheadline).foregroundStyle(.secondary)
        }.buttonStyle(.plain).frame(maxWidth: .infinity)
    }

    private var itemList: some View {
        let translation = item.translations[L10n.language]
        return List {
            Section { header }
            if item.kind == "partner" {
                PartnerSection(id: item.id, store: store.updates.partners, audio: audio)
            }
            if isTitle || ["icon", "characters", "namePlate"].contains(item.kind) { selection() }
            if !item.voices.isEmpty {
                VoiceSection(title: item.kind == "profileVoice" ? L10n.text("资料语音") : L10n.text("系统语音"),
                             voices: item.voices.map(CollectibleVoice.system), labels: item.voiceLabels,
                             audio: audio, page: $voicePage)
            }
            if let extra = item.chuni {
                info(L10n.text("画师"), extra.illustrator, translation?.illustrator)
                ForEach(extra.variants, id: \.self) { variant in
                    if let path = variant.url, let url = URL(string: path) {
                        Section("Rank \(variant.rank) · \(variant.charaName)") {
                            CollectibleImage(url: url) { Text("暂无图片") }.frame(maxHeight: 300)
                                .modifier(ArtworkActions(path: path, toast: toast))
                            selection(variant)
                        }
                    }
                }
                if let path = extra.texture, let url = URL(string: path) {
                    Section("贴图") {
                        CollectibleImage(url: url) { Text("暂无图片") }.frame(maxHeight: 320)
                            .modifier(ArtworkActions(path: path, toast: toast))
                    }
                }
                if !extra.voices.isEmpty {
                    VoiceSection(title: L10n.text("系统语音"), voices: extra.voices.map(CollectibleVoice.system),
                                 labels: extra.labels, audio: audio, page: $voicePage)
                }
            }
            if isTitle { info(L10n.text("原文"), item.name, translation?.name, allowBlank: true) }
            info(L10n.text("说明"), item.descriptionText(translation: nil), item.descriptionText(translation: translation))
            info(L10n.text("获取条件"), item.condition, translation?.condition)
            associated("characters", L10n.text("关联角色"))
            associated("systemVoice", L10n.text("关联系统语音"))
            associated("mapIcon", L10n.text("关联地图图标"))
            associated("partner", L10n.text("关联搭档"))
            associated("chara", L10n.text("关联旅行伙伴"))
            if !songs.isEmpty {
                Section {
                    ForEach(songs.indices, id: \.self) { index in
                        relatedSong(songs[index])
                            .padding(.horizontal, 20)
                            .padding(.vertical, 6)
                    }
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } header: {
                    Text("关联歌曲").padding(.horizontal, 20)
                }
                // Keep the grouped list's corner mask outside the first and last song cards.
                .listSectionMargins(.horizontal, 0)
            }
        }
    }

    @ViewBuilder private func relatedSong(_ match: IosRelatedSong) -> some View {
        if let catalog, let song = match.song {
            SongDetailLink(player: owner ?? player, song: song, catalog: catalog, preferredType: match.preferredType) {
                SongRow(song: song, catalog: catalog, game: player.game,
                        plays: plays[song.id] ?? [], scrollsText: true)
            }
        } else {
            Button { unlistedSong = match.ref } label: {
                UnlistedSongCard(ref: match.ref)
            }.buttonStyle(.plain)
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
        toast.show(L10n.text("已复制"))
    }

    private func apply(_ variant: ChuniIllustration?) async {
        defer { busy = false }
        do {
            var file: String?
            var bytes: Data?
            if item.kind == "icon" {
                guard let path = item.imageUrl, let url = URL(string: path) else { throw URLError(.badURL) }
                let local = try await CollectibleImages.shared.file(url)
                bytes = try Data(contentsOf: local)
                file = "icon-\(item.id)-\(UUID()).png"
            }
            guard let owner else { return }
            let updated = IosCollectibles.shared.applying(item: item, profile: owner, file: file, variant: variant)
            if let appearance = updated.previewAppearance, ["characters", "namePlate"].contains(item.kind) {
                let path = item.kind == "characters" ? appearance.characterUrl : appearance.namePlateUrl
                if let path, let url = URL(string: path) { _ = try await CollectibleImages.shared.file(url) }
            }
            try await store.commit(updated, original: owner, image: bytes)
            toast.show(L10n.format("已更新@1", field))
        } catch { toast.show(L10n.format("无法更新@1", field)) }
    }
}
