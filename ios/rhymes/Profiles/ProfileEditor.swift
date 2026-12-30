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
    @State private var version: String?
    @State private var avatar: String?
    @State private var cropped: UIImage?
    @State private var loading = false
    @State private var saving = false
    @State private var failure: String?

    private let importGame: Game?
    private let importServer: Server?
    private let prepare: (Shared.Library) -> Shared.Library
    private let saved: () -> Void

    init(_ original: Profile? = nil, importGame: Game? = nil, importServer: Server? = nil,
         prepare: @escaping (Shared.Library) -> Shared.Library = { $0 }, saved: @escaping () -> Void = {}) {
        self.importGame = importGame
        self.importServer = importServer
        self.prepare = prepare
        self.saved = saved
        self.original = original
        _name = State(initialValue: original?.name ?? "")
        _title = State(initialValue: original?.title ?? "")
        _game = State(initialValue: original?.game ?? importGame ?? .maimai)
        _server = State(initialValue: original?.server ?? importServer ?? .cn)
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
                            ForEach(Game.entries, id: \.self) { Text($0.label).tag($0) }
                        }.onChange(of: game) { version = nil }
                    } else {
                        LabeledContent(L10n.text("游戏"), value: game.label)
                    }
                    if let importServer {
                        LabeledContent(L10n.text("服务器"), value: importServer.label)
                    } else {
                        Picker("服务器", selection: $server) {
                            ForEach([Server.jp, .intl, .cn], id: \.self) { Text($0.label).tag($0) }
                        }
                    }
                    let index = store.state(game).versions
                    let options = index.options(game: game)
                    Picker("版本", selection: $version) {
                        Text(L10n.format("自动 · @1", "\(index.badge(game: game, version: index.current(game, server)))")).tag(String?.none)
                        if let version, !options.contains(version) { Text(version).tag(Optional(version)) }
                        ForEach(options, id: \.self) { Text(index.badge(game: game, version: $0)).tag(Optional($0)) }
                    }
                }.tint(.secondary)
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
        let profile = Profile(id: original?.id ?? UUID().uuidString, name: trimmed, game: game, server: server,
                              title: title.trimmingCharacters(in: .whitespacesAndNewlines), gameVersion: version,
                              avatarFile: bytes == nil ? avatar : UUID().uuidString, sourceId: original?.sourceId,
                              createdAt: original?.createdAt ?? Int64(Date.now.timeIntervalSince1970 * 1000), trophyId: nil, previewAppearance: nil)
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
