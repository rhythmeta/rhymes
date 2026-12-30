import SwiftUI
import Shared

struct SettingsPage: View {
    @Environment(AppStore.self) private var store
    @AppStorage("appearance") private var appearance = "system"
    @AppStorage("scanner.showBoundingBoxes") private var showBoxes = false
    @State private var replay = false
    @State private var pending: String?
    @State private var healthy: Bool?
    let player: Profile

    private var mai: Bool { player.game == .maimai }
    private var version: String {
        let info = Bundle.main.infoDictionary
        let release = info?["CFBundleShortVersionString"] as? String ?? "—"
        let build = info?["CFBundleVersion"] as? String ?? "—"
        return "\(release) (\(build))"
    }

    var body: some View {
        List {
            Section {
                NavigationLink { Profiles() } label: {
                    SettingsRowLabel(title: "用户档案", icon: "person.2.fill", color: .purple)
                }
            } header: { Text("用户管理") } footer: {
                Text("管理多个用户档案，支持不同服务器。")
            }
            Section {
                NavigationLink { StaticDataPage() } label: {
                    SettingsRowLabel(title: "静态数据", icon: "arrow.down.circle.fill", color: .blue)
                }
                NavigationLink { CloudAccountView() } label: {
                    SettingsRowLabel(title: "云端账户", icon: "cloud.fill", color: .indigo)
                }
            } header: { Text("数据同步") } footer: {
                Text("登录 Rhythmeta、管理备份")
            }
            imports
            Section("外观") {
                Picker(selection: $appearance) {
                    Text("跟随系统").tag("system")
                    Text("浅色").tag("light")
                    Text("深色").tag("dark")
                } label: {
                    SettingsRowLabel(title: "主题", icon: "moon.fill", color: .indigo)
                }.tint(.secondary)
                Toggle(isOn: $showBoxes) {
                    SettingsRowLabel(title: "显示识别框", icon: "viewfinder", color: .teal)
                }
            }
            Section("关于") {
                LabeledContent {
                    Text(healthy.map { $0 ? "可用" : "不可用" } ?? "检查中…")
                } label: {
                    SettingsRowLabel(title: "后端状态", icon: "server.rack", color: healthy.map { $0 ? .green : .red } ?? .gray)
                }
                LabeledContent {
                    Text(version)
                } label: {
                    SettingsRowLabel(title: "版本", icon: "info.circle.fill", color: .gray)
                }
                Button { replay = true } label: {
                    SettingsRowLabel(title: "重新查看引导", icon: "sparkles", color: .indigo)
                }.buttonStyle(.plain)
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("设置")
        .fullScreenCover(isPresented: $replay) { Onboarding() }
        .alert(pending ?? "", isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } })) {
            Button("好") {}
        } message: { Text("此功能尚未接入 rhymes。") }
        .task {
            guard let url = URL(string: "https://api.rhythmeta.org/health") else { return }
            healthy = nil
            var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 10)
            request.setValue("application/json", forHTTPHeaderField: "Accept")
            let response = try? await URLSession.shared.data(for: request).1 as? HTTPURLResponse
            guard !Task.isCancelled else { return }
            healthy = (200...299).contains(response?.statusCode ?? 0)
        }
    }

    private var imports: some View {
        Section {
            NavigationLink { ScoreImportPage(session: store.fishImport) } label: {
                SettingsRowLabel(title: "从 Diving Fish 导入成绩", icon: "fish.fill", color: .blue)
            }
            NavigationLink { ScoreImportPage(session: store.lxnsImport) } label: {
                SettingsRowLabel(title: "从 LXNS 导入成绩", icon: "snowflake", color: .cyan)
            }
            if mai {
                NavigationLink { ScoreImportPage(session: store.astroImport) } label: {
                    SettingsRowLabel(title: "从 AstroDX 导入成绩", icon: "externaldrive.fill", color: .teal)
                }
                if player.server == .cn {
                    NavigationLink { ScoreImportPage(session: store.sgwcmaidImport) } label: {
                        SettingsRowLabel(title: cabinetText("title"), icon: "qrcode", color: .green)
                    }
                }
                if player.server == .intl { pendingRow("通过 SDGA 导入", "globe.asia.australia.fill", .indigo) }
            }
            if player.server == .jp {
                NavigationLink { ScoreImportPage(session: store.otogameImport) } label: {
                    SettingsRowLabel(title: "从 Otogame 导入成绩", icon: store.otogameImport.source.symbol, color: .orange)
                }
            }
            if !mai {
                NavigationLink { ScoreImportPage(session: store.archiveImport) } label: {
                    SettingsRowLabel(title: "存档导入", icon: store.archiveImport.source.symbol, color: .teal)
                }
            }
        } header: { Text("成绩同步") }
    }

    private func pendingRow(_ title: String, _ symbol: String, _ color: Color) -> some View {
        Button { pending = title } label: {
            HStack {
                SettingsRowLabel(title: title, icon: symbol, color: color)
                Spacer()
                Image(systemName: "chevron.right").font(.footnote.bold()).foregroundStyle(.tertiary)
            }.contentShape(.rect)
        }.buttonStyle(.plain)
    }
}
