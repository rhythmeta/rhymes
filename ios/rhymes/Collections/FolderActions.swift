import Shared
import SwiftUI

@Observable final class FolderActions {
    var editing = false
    var original: BackupCollection?
    var draft = ""
    var deleting = false
    var target: BackupCollection?
    var removal: BackupCollectionItem?
    var share: BestShare?
    var busy = false
    let toast = DetailToast()

    func edit(_ folder: BackupCollection? = nil) {
        original = folder
        draft = folder?.name ?? ""
        editing = true
    }

    func delete(_ folder: BackupCollection, item: BackupCollectionItem? = nil) {
        target = folder
        removal = item
        deleting = true
    }

    func export(_ folder: BackupCollection, store: AppStore, game: Game, copy: Bool) {
        guard !busy, let data = store.library else { return }
        busy = true
        Task {
            defer { busy = false }
            guard let code = try? await IosCollections.shared.share(data: data, game: game, folder: folder),
                  let url = URL(string: "https://dash.rhythmeta.org/collection/" + code) else {
                toast.show(L10n.text("分享失败，请检查收藏夹大小后重试。"))
                return
            }
            if copy {
                UIPasteboard.general.string = code
                toast.show(L10n.text("已复制分享码"))
            } else {
                share = BestShare(url: url)
            }
        }
    }
}

struct FolderDialogs: ViewModifier {
    @Environment(AppStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @Bindable var actions: FolderActions
    let game: Game
    var inFolder = false
    var initialChart: SharedChart?

    func body(content: Content) -> some View {
        let name = actions.draft.trimmingCharacters(in: .whitespacesAndNewlines)
        let duplicate = store.library?.collections[game]?.contains {
            $0.id != actions.original?.id && $0.name == name
        } == true
        content
            .modifier(DetailToastModifier(toast: actions.toast))
            .sheet(item: $actions.share) { $0 }
            .alert(actions.original == nil ? L10n.text("新建收藏夹") : L10n.text("重命名收藏夹"), isPresented: $actions.editing) {
                TextField(L10n.text("收藏夹名称"), text: $actions.draft)
                Button("取消", role: .cancel) {}
                Button(initialChart == nil ? L10n.text("完成") : L10n.text("新建并加入")) {
                    let original = actions.original?.id
                    Task {
                        if let initialChart {
                            let folder = SharedFolder(game: game, name: name, entries: [initialChart])
                            let saved = await store.save {
                                IosCollections.shared.add(data: $0, source: folder, folderId: UUID().uuidString)
                            }
                            actions.toast.show(saved ? L10n.text("已新建收藏夹并加入谱面") : L10n.text("无法保存收藏夹，请稍后重试。"))
                        } else {
                            await store.save { data in
                                do { return try IosCollections.shared.name(data: data, game: game, folderId: original, text: name) }
                                catch { actions.toast.show(L10n.text("无法保存收藏夹，请检查名称。")); return nil }
                            }
                        }
                    }
                }.disabled(name.isEmpty || name.utf16.count > 200 || duplicate)
            } message: {
                if duplicate { Text("该名称已被使用") }
                else if name.utf16.count > 200 { Text("名称不能超过 200 字") }
            }
            .alert(actions.removal == nil ? L10n.text("删除收藏夹？") : L10n.text("移出收藏夹？"), isPresented: $actions.deleting) {
                Button("取消", role: .cancel) {}
                Button(actions.removal == nil ? L10n.text("删除") : L10n.text("移出"), role: .destructive) {
                    guard let target = actions.target else { return }
                    let itemID = actions.removal?.id
                    Task {
                        let saved = await store.save {
                            IosCollections.shared.remove(data: $0, game: game, folderId: target.id, itemId: itemID)
                        }
                        if saved, inFolder, itemID == nil { dismiss() }
                    }
                }
            } message: {
                let name = actions.target?.name ?? ""
                if actions.removal == nil { Text(L10n.format("将删除「@1」及其中的全部收藏记录。", "\(name)")) }
                else { Text(L10n.format("将这张谱面从「@1」中移出。", "\(name)")) }
            }
    }
}
