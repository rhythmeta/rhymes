import SafariServices
import Shared
import SwiftUI

struct AuthorizationPage: Identifiable, UIViewControllerRepresentable {
    let id = UUID()
    let url: URL

    func makeUIViewController(context: Context) -> SFSafariViewController {
        SFSafariViewController(url: url)
    }

    func updateUIViewController(_ controller: SFSafariViewController, context: Context) {}
}

struct ScoreImportPage: View {
    @Environment(AppStore.self) private var store
    @Bindable var session: ScoreImportSession
    @FocusState private var editingCode: Bool
    @State private var confirm = false
    @State private var loginGame: Game?
    @State private var cabinetCode = ""
    @State private var creatingProfile = false

    init(session: ScoreImportSession, initialCode: String = "") {
        self.session = session
        _cabinetCode = State(initialValue: initialCode)
    }

    var body: some View {
        Group {
            if let data = store.library, let player = data.active {
                let profiles = data.profiles.filter { target.accepts(profile: $0) }
                HomeProfileSwitcher(player: player, profiles: profiles, rating: rating, selectProfile: store.select) { card in
                    ScrollViewReader { proxy in
                        List {
                            Section {
                                HStack(spacing: 16) {
                                    Image(systemName: session.source.symbol)
                                        .font(.system(size: 32, weight: .semibold))
                                        .foregroundStyle(.tint)
                                        .frame(width: 48, height: 48).accessibilityHidden(true)
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text(headerTitle).font(.headline)
                                        Text(description(player.game))
                                            .font(.subheadline).foregroundStyle(.secondary)
                                            .fixedSize(horizontal: false, vertical: true)
                                    }
                                }.padding(.vertical, 10)
                            }
                            Section {
                                card.listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
                            } header: { Text(session.source == .sgwcmaid ? cabinetText("target") : "你正在操作：").textCase(nil) }
                            if let notice = session.notice {
                                Section { ImportResultCard(notice: notice, cabinet: session.source == .sgwcmaid || session.source == .sdga) }
                            }
                            let state = store.state(player.game)
                            if !target.accepts(profile: player) {
                                Section {
                                    Text(requirement).foregroundStyle(.secondary)
                                    if profiles.isEmpty {
                                        Button(session.source == .sgwcmaid ? cabinetText("create") : "创建档案") {
                                            creatingProfile = true
                                        }
                                    } else {
                                        Text(session.source == .sgwcmaid ? cabinetText("switch") : "点击上方档案卡片切换。")
                                            .font(.subheadline)
                                    }
                                }
                                if session.busy { progress }
                            } else if session.source == .archive {
                                ArchiveImportControls(session: session, player: player, catalog: state.catalog)
                                    .id(player.id)
                                if session.busy { progress }
                            } else if session.busy {
                                progress
                            } else if let catalog = state.catalog, catalog.songs[player.server]?.isEmpty == false {
                                controls(player, catalog)
                            } else if state.status == nil || state.status?.stage == .restoring {
                                HStack { ProgressView(); Text(session.source == .sgwcmaid ? cabinetText("loading") : "正在读取曲库").foregroundStyle(.secondary) }
                            } else {
                                Section {
                                    NavigationLink { StaticDataPage() } label: {
                                        SettingsRowLabel(title: session.source == .sgwcmaid ? cabinetText("download") : "下载歌曲数据", icon: "arrow.down.circle.fill", color: .blue)
                                    }
                                } footer: { Text(session.source == .sgwcmaid ? cabinetText("needCatalog") : "导入前需要下载当前档案对应的曲库。") }
                            }
                        }
                        .listStyle(.insetGrouped)
                        .scrollDismissesKeyboard(.interactively)
                        .task(id: editingCode) {
                            guard editingCode else { return }
                            try? await Task.sleep(for: .milliseconds(300))
                            if !Task.isCancelled { withAnimation { proxy.scrollTo("lxns-code", anchor: .bottom) } }
                        }
                    }
                }
            }
        }
        .navigationTitle(pageTitle)
        .onChange(of: store.library?.active?.id) {
            if session.source == .archive || session.source == .sdga { session.clearNotice() }
            if session.source == .sdga, let id = store.library?.active?.id {
                session.sdga?.loadSaved(profileID: id)
            }
        }
        .onChange(of: session.busy) { _, busy in
            if !busy, session.source == .sdga, let id = store.library?.active?.id {
                session.sdga?.loadSaved(profileID: id)
            }
        }
        .task(id: store.library?.active?.id) {
            guard session.source == .sdga, let sdga = session.sdga,
                let id = store.library?.active?.id else { return }
            sdga.loadSaved(profileID: id)
            if SdgaConfig.current.isComplete { await sdga.loadEgress(force: true) }
        }
        .navigationBarTitleDisplayMode(.large)
        .onAppear { session.clearNotice(); session.refresh() }
        .onDisappear {
            if session.source == .sgwcmaid || session.source == .sdga { session.cancel() }
            session.clearNotice()
        }
        .sheet(isPresented: $creatingProfile) { ProfileEditor(importGame: target.game, importServer: target.server) }
        .navigationDestination(item: $loginGame) { game in
            if let otogame = session.otogame { OtogameLogin(session: otogame, game: game) }
        }
        .sheet(item: $session.browser) { $0 }
        .alert("解除 \(session.name) 授权？", isPresented: $confirm) {
            Button(session.source == .sgwcmaid ? cabinetText("cancel") : "取消", role: .cancel) {}
            Button("解除授权", role: .destructive) {
                if let player = store.library?.active { session.disconnect(player) }
            }
        } message: { Text("本机所有档案都需要重新授权，已导入的成绩不会被删除。") }
    }

    private var pageTitle: String {
        switch session.source {
        case .archive: session.name
        case .sgwcmaid: cabinetText("title")
        case .sdga: "通过 SDGA 导入"
        default: "从 \(session.name) 导入"
        }
    }

    private var target: ImportTarget {
        switch session.source {
        case .astro: .astro
        case .archive: .archive
        case .otogame: .otogame
        case .sgwcmaid: .sgwcmaid
        case .sdga: .sdga
        case .fish, .lxns: .any
        }
    }

    private var requirement: String {
        if session.source == .sgwcmaid { return cabinetText("choose") }
        if session.source == .sdga { return "请选择 maimai 国际服档案" }
        let name = [target.game?.label, target.server?.label].compactMap { $0 }.joined(separator: " ")
        return "此导入方式需要 \(name) 档案。"
    }

    private var headerTitle: String {
        switch session.source {
        case .fish: "水鱼查分器"
        case .lxns: "落雪咖啡屋"
        case .sgwcmaid: cabinetText("summary.title")
        case .sdga: "SDGA"
        case .archive: "CHUNITHM"
        case .astro: "AstroDX 存档导入"
        case .otogame: "Otogame 游玩记录"
        }
    }

    private func description(_ game: Game) -> String {
        switch session.source {
        case .sgwcmaid: cabinetText("summary.description")
        case .sdga: "输入实体卡 IDm 或 Access Code，更新国际服最佳成绩。"
        case .archive: "将 JSON 存档中的游玩记录和最高成绩合并到当前档案。存档在本机读取，匹配谱面时需要联网获取曲目索引。"
        case .astro: "选择 AstroDX cache 文件，导入最佳成绩。"
        case .otogame: game == .maimai
            ? "同步日服最近四页游玩记录。有 DX Pass 数据时也会更新最佳成绩。"
            : "同步日服最近四页游玩记录，自动跳过重复记录。"
        default: "导入 \(game.label) 成绩，保留已有记录。"
        }
    }

    private func rating(_ player: Profile) -> Double? {
        let state = store.state(player.game)
        return store.library?.best(profile: player, catalog: state.catalog,
            automaticVersion: state.versions.current(player.game, player.server))?.rating
    }

    private var progressTitle: String {
        if session.source == .sdga {
            switch session.phase {
            case .fetching: return "正在导入成绩…"
            case .parsing: return "正在匹配谱面"
            case .saving: return "正在保存成绩"
            default: return session.phase.rawValue
            }
        }
        guard session.source == .sgwcmaid else { return session.phase.rawValue }
        switch session.phase {
        case .saving: return cabinetText("saving")
        case .parsing: return cabinetText("parsing")
        default: return cabinetText("fetching")
        }
    }

    private var progress: some View {
        Section {
            HStack(spacing: 12) {
                ProgressView().frame(width: 32)
                VStack(alignment: .leading, spacing: 4) {
                    Text(progressTitle).font(.headline)
                    if let target = session.target, target.id != store.library?.active?.id {
                        Text("本次任务仍属于 \(target.name) · \(target.game.label) · \(target.server.label)")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }
                Spacer()
                if session.canCancel { Button(session.source == .sgwcmaid ? cabinetText("cancel") : "取消") { session.cancel() }.buttonStyle(.borderless) }
            }.padding(.vertical, 6)
            if let (page, total) = session.pageProgress, session.phase == .fetching {
                ProgressView(value: Double(page), total: Double(total)) {
                    Text("已获取 \(page) / \(total) 页").font(.footnote)
                }
            }
            if !session.deviceCode.isEmpty {
                LabeledContent("设备验证码") {
                    Text(session.deviceCode).font(.body.monospaced().bold()).foregroundStyle(.primary)
                        .textSelection(.enabled)
                }
            }
            if let url = session.deviceURL {
                ImportActionRow(title: "返回授权页面", symbol: "safari.fill", tint: .indigo, opensBrowser: true) {
                    session.browser = AuthorizationPage(url: url)
                }
            }
        } footer: {
            if session.deviceURL != nil { Text("在水鱼查分器确认授权后，成绩会自动导入。") }
        }
    }

    @ViewBuilder private func controls(_ player: Profile, _ catalog: InstalledCatalog) -> some View {
        if session.source == .sdga, let sdga = session.sdga {
            SdgaControls(session: session, player: player, catalog: catalog, model: sdga).id(player.id)
        } else if session.source == .sgwcmaid {
            SgwcmaidControls(session: session, player: player, catalog: catalog, code: $cabinetCode).id(player.id)
        } else if session.source == .astro {
            AstroImportControls(session: session, player: player, catalog: catalog)
        } else if let otogame = session.otogame {
            OtogameControls(session: session, otogame: otogame, player: player, catalog: catalog, loginGame: $loginGame)
        } else if session.connected {
            Section {
                HStack(spacing: 12) {
                    ImportIcon(symbol: "checkmark.shield.fill", tint: .green)
                    LabeledContent("授权状态") { Text("已连接").foregroundStyle(.green) }
                }
                ImportActionRow(title: "快速导入", symbol: "arrow.triangle.2.circlepath", tint: session.fish ? .blue : .cyan) {
                    session.start(player, catalog: catalog, code: nil, store: store)
                }
            } header: { Text("已绑定 \(session.name)").textCase(nil) } footer: {
                Text("本机所有档案共用此授权，成绩只会导入所选档案。")
            }
            Section("账号管理") {
                Button("解除授权", role: .destructive) { confirm = true }
            }
        } else if session.fish {
            Section {
                ImportActionRow(title: "连接并导入", symbol: "person.badge.key", tint: .blue, opensBrowser: true) {
                    session.start(player, catalog: catalog, code: nil, store: store)
                }
            } header: { Text("OAuth 授权").textCase(nil) } footer: {
                Text("在水鱼查分器网页中完成授权，rhymes 不会保存你的密码。本机所有档案共用此授权。")
            }
        } else {
            LXNSAuthorization(editing: $editingCode, authorize: { session.authorize(player) }) { code in
                session.start(player, catalog: catalog, code: code, store: store)
            }
        }
    }
}
