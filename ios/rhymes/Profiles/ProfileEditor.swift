import SwiftUI
import Shared

struct ProfileEditor: View {
    @Environment(AppStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    let original: Profile?
    @State private var name: String
    @State private var title: String
    @State private var game: Game
    @State private var server: Server
    @State private var showJapaneseVersions: Bool
    @State private var showJapaneseDates: Bool
    @State private var version: String?
    @State private var avatar: String?
    @State private var cropped: UIImage?
    @State private var loading = false
    @State private var saving = false
    @State private var failure: String?

    private let importingScores: Bool
    private let importGame: Game?
    private let importServer: Server?
    private let prepare: (Shared.Library) -> Shared.Library
    private let saved: () -> Void

    init(_ original: Profile? = nil, importGame: Game? = nil, importServer: Server? = nil, importingScores: Bool = false,
         prepare: @escaping (Shared.Library) -> Shared.Library = { $0 }, saved: @escaping () -> Void = {}) {
        self.importingScores = importingScores
        self.importGame = importGame
        self.importServer = importServer
        self.prepare = prepare
        self.saved = saved
        self.original = original
        _name = State(initialValue: original?.name ?? "")
        _title = State(initialValue: original?.title ?? "")
        _game = State(initialValue: original?.game ?? importGame ?? .maimai)
        _server = State(initialValue: original?.server ?? importServer ?? (importGame == .ongeki ? .jp : .cn))
        _showJapaneseDates = State(initialValue: original?.showJapaneseDates ?? false)
        _showJapaneseVersions = State(initialValue: original?.showJapaneseVersions ?? false)
        _version = State(initialValue: original?.gameVersion)
        _avatar = State(initialValue: original?.avatarFile)
    }

    private var trimmed: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        NavigationStack {
            Form {
                ProfileAvatarSection(game: game, file: $avatar, cropped: $cropped,
                                     loading: $loading, failure: $failure)
                Section("基本信息") {
                    TextField(L10n.text("名字"), text: $name)
                        .onChange(of: name) { if name.count > 32 { name = String(name.prefix(32)) } }
                    TextField(L10n.text("称号"), text: $title)
                }
                Section("游戏、服务器与版本") {
                    if original == nil && importGame == nil {
                        Picker("游戏", selection: $game) {
                            ForEach(Game.entries.filter { !importingScores || $0 != .ongeki }, id: \.self) { Text($0.label).tag($0) }
                        }.onChange(of: game) {
                            version = nil
                            if game == .ongeki { server = .jp }
                        }
                    } else {
                        LabeledContent(L10n.text("游戏"), value: game.label)
                    }
                    if game == .ongeki {
                        LabeledContent(L10n.text("服务器"), value: Server.jp.label)
                    } else if let importServer {
                        LabeledContent(L10n.text("服务器"), value: importServer.label)
                    } else {
                        Picker("服务器", selection: $server) {
                            ForEach([Server.jp, .intl, .cn], id: \.self) { Text($0.label).tag($0) }
                        }
                    }
                    let index = store.state(game).versions
                    let options = index.serverOptions(game: game, server: server)
                    Picker("版本", selection: $version) {
                        let current = index.serverBadge(game: game, server: game == .ongeki ? .jp : server, version: index.current(game, server))
                        Text(current.isEmpty ? L10n.text("自动") : L10n.format("自动 · @1", current)).tag(String?.none)
                        if let version, !options.contains(version) { Text(version).tag(Optional(version)) }
                        ForEach(options, id: \.self) { Text(index.serverBadge(game: game, server: game == .ongeki ? .jp : server, version: $0)).tag(Optional($0)) }
                    }
                }.tint(.secondary)
                .onChange(of: server) { old, new in
                    if game == .maimai && (old == .cn) != (new == .cn) { version = nil }
                }
                if server == .cn {
                    Section("显示") {
                        if game == .maimai {
                            Picker("歌曲收录版本", selection: $showJapaneseVersions) {
                                Text(Server.cn.label).tag(false)
                                Text(Server.jp.label).tag(true)
                            }
                        }
                        Picker("歌曲收录日期", selection: $showJapaneseDates) {
                            Text(Server.cn.label).tag(false)
                            Text(Server.jp.label).tag(true)
                        }
                    }.tint(.secondary)
                }
            }
            .navigationTitle(original == nil ? L10n.text("创建档案") : L10n.text("编辑档案"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消", systemImage: "xmark") { dismiss() }
                        .labelStyle(.iconOnly).tint(.primary)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("保存", systemImage: "checkmark", action: save)
                        .labelStyle(.iconOnly).tint(.primary).disabled(trimmed.isEmpty || loading)
                }
            }
            .disabled(saving)
            .interactiveDismissDisabled(saving)
            .alert("操作失败", isPresented: Binding(get: { failure != nil }, set: { if !$0 { failure = nil } })) {
                Button("好") {}
            } message: { Text(failure ?? "") }
        }
    }

    private func save() {
        guard !trimmed.isEmpty, !loading, !saving else { return }
        let bytes = cropped?.jpegData(compressionQuality: 0.9)
        if cropped != nil && bytes == nil {
            failure = L10n.text("无法保存头像，请重新选择。")
            return
        }
        let profile = Profile(id: original?.id ?? UUID().uuidString, name: trimmed, game: game, server: game == .ongeki ? .jp : server,
                              title: title.trimmingCharacters(in: .whitespacesAndNewlines), gameVersion: version,
                              avatarFile: bytes == nil ? avatar : UUID().uuidString, sourceId: original?.sourceId,
                              createdAt: original?.createdAt ?? Int64(Date.now.timeIntervalSince1970 * 1000), trophyId: nil, previewAppearance: nil,
                              showJapaneseVersions: game == .maimai && server == .cn && showJapaneseVersions,
                              showJapaneseDates: server == .cn && showJapaneseDates)
        saving = true
        Task {
            defer { saving = false }
            do {
                try await store.commit(profile, original: original, image: bytes, prepare: prepare)
                saved()
                dismiss()
            } catch { failure = L10n.text("请检查可用存储空间后重试。") }
        }
    }
}
