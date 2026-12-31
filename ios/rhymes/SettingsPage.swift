import SwiftUI
import Shared

struct SettingsPage: View {
    @Environment(AppStore.self) private var store
    @AppStorage("appearance") private var appearance = "system"
    @AppStorage("scanner.showBoundingBoxes") private var showBoxes = false
    let player: Profile

    private var mai: Bool { player.game == .maimai }

    var body: some View {
        List {
            Section {
                NavigationLink { Profiles() } label: {
                    SettingsRowLabel(title: L10n.text("用户档案"), icon: "person.2.fill", color: .purple)
                }
            } header: { Text("用户管理") } footer: {
                Text("管理多个用户档案，支持不同服务器。")
            }
            Section {
                NavigationLink { StaticDataPage() } label: {
                    SettingsRowLabel(title: L10n.text("静态数据"), icon: "arrow.down.circle.fill", color: .blue)
                }
                NavigationLink { CloudAccountView() } label: {
                    SettingsRowLabel(title: L10n.text("云端账户"), icon: "cloud.fill", color: .indigo)
                }
            } header: { Text("数据同步") } footer: {
                Text("登录 Rhythmeta、管理备份")
            }
            if player.game != .ongeki { imports }
            Section("外观") {
                Picker(selection: $appearance) {
                    Text("跟随系统").tag("system")
                    Text("浅色").tag("light")
                    Text("深色").tag("dark")
                } label: {
                    SettingsRowLabel(title: L10n.text("主题"), icon: "moon.fill", color: .indigo)
                }.tint(.secondary)
                Toggle(isOn: $showBoxes) {
                    SettingsRowLabel(title: L10n.text("显示识别框"), icon: "viewfinder", color: .teal)
                }
            }
            Section("关于") {
                NavigationLink { AboutPage() } label: {
                    SettingsRowLabel(title: L10n.text("关于"), icon: "info.circle.fill", color: .indigo,
                                     subtitle: L10n.text("版本、更新记录、开发者与鸣谢"))
                }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("设置")
    }

    private var imports: some View {
        Section {
            NavigationLink { ScoreImportPage(session: store.fishImport) } label: {
                SettingsRowLabel(title: L10n.text("从 Diving Fish 导入成绩"), icon: "fish.fill", color: .blue)
            }
            NavigationLink { ScoreImportPage(session: store.lxnsImport) } label: {
                SettingsRowLabel(title: L10n.text("从 LXNS 导入成绩"), icon: "snowflake", color: .cyan)
            }
            if mai {
                if player.server == .cn {
                    NavigationLink { ScoreImportPage(session: store.sgwcmaidImport) } label: {
                        SettingsRowLabel(title: cabinetText("title"), icon: "qrcode", color: .green)
                    }
                }
                if player.server == .intl {
                    NavigationLink { ScoreImportPage(session: store.sdgaImport) } label: {
                        SettingsRowLabel(title: L10n.text("通过 SDGA 导入"), icon: store.sdgaImport.source.symbol, color: .indigo)
                    }
                }
                NavigationLink { ScoreImportPage(session: store.astroImport) } label: {
                    SettingsRowLabel(title: L10n.text("从 AstroDX 导入成绩"), icon: "externaldrive.fill", color: .teal)
                }
            }
            if player.server == .jp {
                NavigationLink { ScoreImportPage(session: store.otogameImport) } label: {
                    SettingsRowLabel(title: L10n.text("从 Otogame 导入成绩"), icon: store.otogameImport.source.symbol, color: .orange)
                }
            }
            if !mai {
                NavigationLink { ScoreImportPage(session: store.archiveImport) } label: {
                    SettingsRowLabel(title: L10n.text("存档导入"), icon: store.archiveImport.source.symbol, color: .teal)
                }
            }
        } header: { Text("成绩同步") }
    }
}
