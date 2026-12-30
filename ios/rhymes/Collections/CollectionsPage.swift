import Shared
import SwiftUI

struct CollectionsPage: View {
    @Environment(AppStore.self) private var store
    @State private var summaries: [IosFolderSummary]?
    @State private var actions = FolderActions()
    @State private var incoming: Import?
    @State private var destination: String?
    @State private var pending: String?

    private struct Import: Identifiable {
        let id = UUID().uuidString
        let folder: SharedFolder
        func add(to data: Shared.Library) -> Shared.Library {
            IosCollections.shared.add(data: data, source: folder, folderId: id)
        }
    }

    private struct Source: Equatable {
        let data: Shared.Library
        let player: Profile
        let catalog: InstalledCatalog?
    }

    var body: some View {
        if let data = store.library, let player = data.active {
            let catalog = store.state(player.game).catalog
            List {
                ForEach(summaries ?? [], id: \.folder.id) { summary in
                    row(summary, game: player.game, catalog: catalog)
                }
            }
            .overlay {
                if summaries == nil { ProgressView() }
                else if summaries?.isEmpty == true {
                    ContentUnavailableView {
                        Label("还没有收藏夹", systemImage: "folder")
                    } description: {
                        Text("新建收藏夹后，可在歌曲详情中添加谱面。")
                    } actions: {
                        VStack(spacing: 10) {
                            Button("新建收藏夹") { actions.edit() }.buttonStyle(.borderedProminent)
                            Button("从剪贴板导入", action: paste).buttonStyle(.bordered)
                        }.disabled(actions.busy)
                    }
                }
            }
            .navigationTitle("收藏夹")
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu(L10n.text("添加收藏夹"), systemImage: "plus") {
                        Button("从剪贴板导入", systemImage: "doc.on.clipboard", action: paste)
                        Button("新建收藏夹", systemImage: "plus") { actions.edit() }
                    }.tint(.primary).disabled(actions.busy)
                }
            }
            .navigationDestination(item: $destination) { id in
                SongBrowser(player: player, folderID: id).id(id)
            }
            .modifier(FolderDialogs(actions: actions, game: player.game))
            .task(id: Source(data: data, player: player, catalog: catalog)) {
                let result = try? await IosCollections.shared.summaries(data: data, profile: player, catalog: catalog)
                if !Task.isCancelled { summaries = result ?? [] }
            }
            .sheet(item: $incoming, onDismiss: {
                if let pending { destination = pending; self.pending = nil }
            }) { transfer in
                chooseProfile(transfer)
            }
        }
    }

    private func row(_ summary: IosFolderSummary, game: Game, catalog: InstalledCatalog?) -> some View {
        let folder = summary.folder
        return Button { destination = folder.id } label: {
            HStack(spacing: 12) {
                FolderPreview(rows: summary.previews, catalog: catalog, game: game)
                VStack(alignment: .leading, spacing: 4) {
                    Text(folder.name).font(.headline).lineLimit(2)
                    Text(L10n.format("@1 张谱面", "\(summary.count)")).font(.caption).foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.caption.bold()).foregroundStyle(.tertiary)
            }.contentShape(.rect)
        }
        .buttonStyle(.plain)
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            Button("删除", systemImage: "trash") { actions.delete(folder) }.tint(.red)
            Button("重命名", systemImage: "pencil") { actions.edit(folder) }.tint(.indigo)
        }
        .swipeActions(edge: .leading, allowsFullSwipe: false) {
            Button("分享", systemImage: "square.and.arrow.up") {
                actions.export(folder, store: store, game: game, copy: false)
            }.tint(.blue)
            Button("复制", systemImage: "doc.on.doc") {
                actions.export(folder, store: store, game: game, copy: true)
            }.tint(.teal)
        }
    }

    private func paste() {
        guard let text = UIPasteboard.general.string, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            actions.toast.show(L10n.text("剪贴板中没有收藏夹链接或分享码"))
            return
        }
        guard !actions.busy else { return }
        actions.busy = true
        Task {
            defer { actions.busy = false }
            guard let source = try? await IosCollections.shared.decode(text: text), let data = store.library else {
                actions.toast.show(L10n.text("导入失败，请检查收藏夹链接或分享码。"))
                return
            }
            let transfer = Import(folder: source)
            if source.game != data.active?.game { incoming = transfer }
            else if await store.save(transfer.add) { destination = transfer.id }
        }
    }

    @ViewBuilder private func chooseProfile(_ transfer: Import) -> some View {
        let game = transfer.folder.game
        let profiles = store.library?.profiles.filter { $0.game == game } ?? []
        if profiles.isEmpty {
            ProfileEditor(importGame: game, prepare: transfer.add) { pending = transfer.id }
        } else {
            NavigationStack {
                List {
                    Section(L10n.format("选择档案并导入「@1」", "\(transfer.folder.name)")) {
                        ForEach(profiles, id: \.id) { profile in
                            Button {
                                guard !actions.busy else { return }
                                actions.busy = true
                                Task {
                                    defer { actions.busy = false }
                                    let saved = await store.save { data in
                                        guard data.profiles.contains(profile) else { return nil }
                                        return transfer.add(to: data.select(id: profile.id))
                                    }
                                    if saved { pending = transfer.id; incoming = nil }
                                }
                            } label: {
                                HStack(spacing: 12) {
                                    Avatar(game: game, file: profile.avatarFile, size: 44)
                                    VStack(alignment: .leading) {
                                        Text(profile.name).font(.headline)
                                        Text(store.subtitle(profile)).font(.caption).foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    Text(profile.server.label).font(.caption).foregroundStyle(profile.server.color)
                                }.contentShape(.rect)
                            }.buttonStyle(.plain)
                        }
                    }
                }
                .navigationTitle(L10n.format("切换到 @1", "\(game.label)"))
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("取消") { incoming = nil } }
                }
            }.presentationDetents([.medium, .large])
        }
    }
}
