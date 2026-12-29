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
                toast.show("分享失败，请检查收藏夹大小后重试。")
                return
            }
            if copy {
                UIPasteboard.general.string = code
                toast.show("已复制分享码")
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
            .alert(actions.original == nil ? "新建收藏夹" : "重命名收藏夹", isPresented: $actions.editing) {
                TextField("收藏夹名称", text: $actions.draft)
                Button("取消", role: .cancel) {}
                Button(initialChart == nil ? "完成" : "新建并加入") {
                    guard let data = store.library else { return }
                    if let initialChart {
                        let folder = SharedFolder(game: game, name: name, entries: [initialChart])
                        let next = IosCollections.shared.add(data: data, source: folder, folderId: UUID().uuidString)
                        if store.save(next) { actions.toast.show("已新建收藏夹并加入谱面") }
                        else { actions.toast.show("无法保存收藏夹，请稍后重试。") }
                        return
                    }
                    guard let next = try? IosCollections.shared.name(data: data, game: game,
                              folderId: actions.original?.id, text: name) else {
                        actions.toast.show("无法保存收藏夹，请检查名称。")
                        return
                    }
                    store.save(next)
                }.disabled(name.isEmpty || name.utf16.count > 200 || duplicate)
            } message: {
                if duplicate { Text("该名称已被使用") }
                else if name.utf16.count > 200 { Text("名称不能超过 200 字") }
            }
            .alert(actions.removal == nil ? "删除收藏夹？" : "移出收藏夹？", isPresented: $actions.deleting) {
                Button("取消", role: .cancel) {}
                Button(actions.removal == nil ? "删除" : "移出", role: .destructive) {
                    guard let data = store.library, let target = actions.target else { return }
                    let next = IosCollections.shared.remove(data: data, game: game, folderId: target.id,
                                                            itemId: actions.removal?.id)
                    if store.save(next), inFolder, actions.removal == nil { dismiss() }
                }
            } message: {
                let name = actions.target?.name ?? ""
                if actions.removal == nil { Text("将删除「\(name)」及其中的全部收藏记录。") }
                else { Text("将这张谱面从「\(name)」中移出。") }
            }
    }
}
