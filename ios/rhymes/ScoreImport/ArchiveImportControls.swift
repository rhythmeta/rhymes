import Shared
import SwiftUI
import UniformTypeIdentifiers

struct ArchiveImportControls: View {
    let session: ScoreImportSession
    let player: Profile
    let catalog: InstalledCatalog?
    @Environment(AppStore.self) private var store
    @State private var picking = false
    @State private var selected: URL?
    @State private var failed = false

    var body: some View {
        let ready = catalog?.songs[player.server]?.isEmpty == false
        Section("步骤 1 · 选择 JSON 文件") {
            if let selected {
                Label(selected.lastPathComponent, systemImage: "doc.fill")
                    .font(.subheadline).foregroundStyle(.secondary).lineLimit(1).truncationMode(.middle)
            }
            ImportActionRow(title: L10n.text("选择 JSON 文件"), symbol: "folder.fill", tint: .teal) { picking = true }
                .disabled(session.busy)
                .fileImporter(isPresented: $picking, allowedContentTypes: [.data]) { result in
                    guard store.library?.active?.id == player.id else { return }
                    session.clearNotice()
                    switch result {
                    case .success(let url): selected = url
                    case .failure:
                        selected = nil
                        failed = true
                    }
                }
                .alert("无法读取文件，请重新选择存档。", isPresented: $failed) {
                    Button("好", role: .cancel) {}
                }
        }
        Section("步骤 2 · 导入") {
            if !ready {
                NavigationLink { StaticDataPage() } label: {
                    SettingsRowLabel(title: L10n.text("请先下载歌曲数据"), icon: "arrow.down.circle.fill", color: .blue)
                }
            }
            Button {
                guard let selected, let catalog else { return }
                session.importArchive(selected, profile: player, catalog: catalog, store: store)
            } label: {
                Text(session.busy ? L10n.text("正在导入") : L10n.text("导入成绩")).bold().frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent).controlSize(.large)
            .disabled(!ready || selected == nil || session.busy).padding(.vertical, 6)
        }
    }
}
