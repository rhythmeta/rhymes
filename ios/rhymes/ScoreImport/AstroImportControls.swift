import Shared
import SwiftUI
import UniformTypeIdentifiers

struct AstroImportControls: View {
    let session: ScoreImportSession
    let player: Profile
    let catalog: InstalledCatalog
    @Environment(AppStore.self) private var store
    @State private var picking = false

    var body: some View {
        Section {
            ImportActionRow(title: L10n.text("选择 AstroDX 存档"), symbol: "folder.fill", tint: .teal) { picking = true }
                .fileImporter(isPresented: $picking, allowedContentTypes: [.data]) { result in
                    session.selectCache(result, profile: player)
                }
            if let cache = session.cache {
                Label(cache.name, systemImage: "doc.fill").font(.subheadline)
                    .foregroundStyle(.secondary).lineLimit(1).truncationMode(.middle)
            }
        } header: { Text("第一步：选择存档") } footer: {
            Text("从「文件」中选择 AstroDX 的 cache 文件，支持 v3 和 v4，最大 16 MB。")
        }
        Section {
            Button { session.start(player, catalog: catalog, store: store) } label: {
                Text("导入 AstroDX 成绩").bold().frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent).controlSize(.large)
            .disabled(session.cache == nil).padding(.vertical, 6)
        } header: { Text("第二步：导入成绩") } footer: {
            Text("仅导入能唯一匹配且音符数一致的官方谱面，保留已有的更好成绩。")
        }
    }
}
