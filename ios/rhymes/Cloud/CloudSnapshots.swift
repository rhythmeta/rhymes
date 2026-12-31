import Shared
import SwiftUI

struct CloudSnapshots: View {
    @Environment(AppStore.self) private var store
    @State private var selection = "rhymes"
    @State private var pending: CloudBackup?
    private var cloud: CloudAccount { store.cloud }
    private var client: String { cloud.clients.contains(selection) ? selection : "rhymes" }
    private var entries: [CloudBackup] { cloud.lists[client] ?? [] }
    private var backupGames: [Game] { Array(Game.entries) }
    private var installed: Set<Game> { Set(backupGames.filter { store.state($0).catalog != nil }) }

    private func ready(_ entry: CloudBackup) -> Bool? {
        if entry.game != "rhymes" {
            return installed.contains(entry.game == "maimaid" ? .maimai : .chunithm)
        }
        if installed.isEmpty { return false }
        if installed.count == backupGames.count { return true }
        return cloud.games[entry.sha256].map { installed.isSuperset(of: $0) }
    }

    var body: some View {
        if cloud.clients.count > 1 {
            Picker("备份来源", selection: $selection) {
                ForEach(cloud.clients, id: \.self) { Text($0).tag($0) }
            }
            .pickerStyle(.segmented)
            .disabled(cloud.busy)
            .listRowInsets(EdgeInsets())
            .listRowBackground(Color.clear)
        }
        if client != "rhymes" {
            Section {
                NavigationLink(L10n.text("管理静态曲库")) { StaticDataPage() }
            } footer: {
                Text("引继前请先下载对应游戏的曲库。引继会合并本机数据，保留旧客户端的云端备份。")
            }
        } else if entries.contains(where: { ready($0) == false }) {
            let missing = backupGames.filter { !installed.contains($0) }
            Section {
                NavigationLink(missing.count == 1 ? L10n.format("下载 @1 曲库", "\(missing[0].label)") : L10n.text("下载曲库")) { StaticDataPage() }
            }
        }
        Section(client == "rhymes" ? L10n.text("云端备份") : L10n.format("引继 @1 备份", "\(client)")) {
            if entries.isEmpty && (cloud.lists[client] != nil || !cloud.busy) {
                Text(cloud.lists[client] == nil ? L10n.text("请刷新备份列表。") : L10n.text("暂无云备份。"))
                    .foregroundStyle(.secondary)
            }
            ForEach(entries, id: \.id) { entry in
                let available = ready(entry)
                let inspecting = available == nil && !cloud.busy && !cloud.failed.contains(entry.sha256)
                Button { pending = entry } label: {
                    VStack(alignment: .leading) {
                        CloudBackupRow(backup: entry, loading: inspecting || cloud.operation == .restore(entry.id))
                        if available == nil && cloud.failed.contains(entry.sha256) {
                            Text("请刷新备份列表。").font(.footnote).foregroundStyle(.secondary)
                        }
                    }
                }
                .task(id: inspecting ? entry.downloadUrl : nil) {
                    if inspecting { await cloud.inspect(entry) }
                }
                .buttonStyle(.plain)
                .disabled(available != true || (cloud.busy && cloud.operation != .restore(entry.id)))
            }
        }
        .onChange(of: cloud.clients) { _, clients in
            if !clients.contains(selection) { selection = "rhymes" }
        }
        .alert(client == "rhymes" ? L10n.text("恢复 rhymes 备份？") : L10n.format("引继 @1？", "\(client)"),
               isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } }),
               presenting: pending) { entry in
            Button(entry.game == "rhymes" ? L10n.text("替换并恢复") : L10n.text("合并"),
                   role: entry.game == "rhymes" ? .destructive : nil) {
                Task { await cloud.restore(entry, store: store) }
            }.disabled(ready(entry) != true || cloud.busy)
            Button("取消", role: .cancel) {}
        } message: { entry in
            if entry.game == "rhymes" {
                Text(L10n.text("将替换本地档案、成绩与收藏，并恢复备份中的偏好设置。建议先备份当前数据。"))
            } else {
                Text(L10n.format("下载并校验这份备份，合并档案、成绩和收藏。保留已有记录与当前档案。\n\n@1 只能引继一次。引继成功后将无法再选择其他备份。", "\(entry.game)"))
            }
        }
    }
}
