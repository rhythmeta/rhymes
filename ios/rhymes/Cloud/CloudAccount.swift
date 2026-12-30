import AuthenticationServices
import Shared
import SwiftUI

struct CloudFailure: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

private nonisolated func validAvatar(_ path: String) -> KotlinBoolean {
    guard let image = UIImage(contentsOfFile: path)?.cgImage else { return KotlinBoolean(bool: false) }
    return KotlinBoolean(bool: (1...4096).contains(image.width) && (1...4096).contains(image.height))
}

@Observable final class CloudAccount {
    private var api: IosCloud?
    private(set) var user: RhythmetaUser? {
        didSet {
            if user?.id != oldValue?.id { for cache in community.values { cache.clearPersonal() } }
        }
    }
    enum Operation: Equatable {
        case initial, authentication, refresh, backup, restore(String), logout
    }
    private(set) var operation: Operation?
    var busy: Bool { operation != nil }
    private(set) var lists: [String: [CloudBackup]] = [:]
    private(set) var games: [String: Set<Game>] = [:]
    private(set) var failed = Set<String>()
    var notice: String?
    private(set) var isError = false

    var clients: [String] {
        ["rhymes"] + ["maimaid", "chunithmd"].filter { lists[$0]?.isEmpty == false }
    }

    private let community = Dictionary(uniqueKeysWithValues: Game.entries.map { ($0, CommunityAliases(game: $0)) })

    func aliases(_ game: Game) -> CommunityAliases { community[game]! }

    func syncAliases() {
        _ = try? client()
        for cache in community.values {
            Task { try? await cache.refresh(self) }
        }
    }

    func reconcileSession() {
        if user?.id != api?.user?.id { user = api?.user }
    }

    func client() throws -> IosCloud {
        if let api { return api }
        let client = try IosCloud.companion.open(secrets: RhythmetaKeychain(),
                                                directory: AppStore.directory.path(percentEncoded: false), cipher: SgwcmaidBackupCipher())
        api = client
        user = client.user
        return client
    }

    private func run(_ operation: Operation, action: (IosCloud) async throws -> String?) async {
        guard !busy else { return }
        self.operation = operation
        notice = nil
        isError = false
        defer {
            user = api?.user
            if user == nil { lists = [:]; games = [:]; failed = [] }
            self.operation = nil
        }
        do {
            notice = try await action(client())
        } catch {
            guard (error as? ASWebAuthenticationSessionError)?.code != .canceledLogin else { return }
            isError = true
            let exception = (error as NSError).kotlinException
            if let request = exception as? RhythmetaApiError {
                notice = request.status == 401 ? L10n.text("登录已过期，请重新登录。") : L10n.format("云端请求失败（@1），请稍后重试。", "\(request.status)")
            } else if let failure = exception as? BackupImportError {
                notice = failure.message ?? L10n.text("备份校验失败。")
            } else if let failure = error as? CloudFailure {
                notice = failure.errorDescription
            } else {
                notice = L10n.text("请检查网络连接和可用存储空间后重试。")
            }
        }
    }

    func refresh(_ store: AppStore, initial: Bool = false) async {
        await run(initial ? .initial : .refresh) { api in
            user = api.user
            try await api.refresh()
            try await reload(api, store)
            return nil
        }
    }

    private func reload(_ api: IosCloud, _ store: AppStore) async throws {
        guard let owner = api.user?.id else { return }
        var results: [String: [CloudBackup]] = [:]
        var firstError: Error?
        for client in ["rhymes", "maimaid", "chunithmd"] {
            if store.archive?.transferred(user: owner, client: client) == true { continue }
            do {
                results[client] = try await api.list(client: client)
            } catch {
                if api.user == nil || ((error as NSError).kotlinException as? RhythmetaApiError)?.status == 401 { throw error }
                firstError = firstError ?? error
            }
        }
        lists = results
        failed = []
        if let firstError { throw firstError }
    }

    func authenticate(_ mode: String, session: WebAuthenticationSession, store: AppStore) async {
        await run(.authentication) { api in
            guard let url = URL(string: try api.loginUrl(mode: mode)) else { throw CloudFailure(L10n.text("无法打开登录页面。")) }
            let callback = try await session.authenticate(using: url, callback: .customScheme("rhymes"),
                                                          additionalHeaderFields: [:])
            try await api.callback(url: callback.absoluteString)
            try await reload(api, store)
            return L10n.text("已登录 Rhythmeta")
        }
    }

    func logout() async {
        await run(.logout) { api in
            try await api.logout()
            return L10n.text("已退出登录")
        }
    }

    func backup(_ store: AppStore) async {
        await run(.backup) { api in
            guard let archive = store.archive, archive.library.active != nil else { return nil }
            try await api.backup(archive: archive, device: UIDevice.current.model,
                                 preferences: CloudPreferences().export(archive.library))
            do { lists["rhymes"] = try await api.list(client: "rhymes") }
            catch { throw CloudFailure(L10n.text("已创建 rhymes 备份，请刷新备份列表。")) }
            return L10n.text("已创建 rhymes 备份")
        }
    }

    func inspect(_ entry: CloudBackup) async {
        guard let api, !busy, games[entry.sha256] == nil else { return }
        do {
            let required = try await api.games(entry: entry)
            guard !Task.isCancelled else { return }
            games[entry.sha256] = required
        } catch {
            if !Task.isCancelled { failed.insert(entry.sha256) }
        }
    }

    func restore(_ entry: CloudBackup, store: AppStore) async {
        await run(.restore(entry.id)) { api in
            guard let baseline = store.archive, lists[entry.game]?.contains(entry) == true else {
                throw CloudFailure(L10n.text("请刷新备份列表。"))
            }
            let dates = VersionIndex.cutoffs
            let legacy = ["maimaid", "chunithmd"].flatMap { lists[$0] ?? [] }
            let result = try await api.prepare(entry: entry, baseline: baseline, updates: store.updates, legacy: legacy,
                                               chinaCutoff: dates.china, intlCutoff: dates.intl, validAvatar: validAvatar)
            let replace = entry.game == "rhymes"
            try await store.commitImport(result, baseline: baseline, replace: replace)
            if let preferences = result.preferences {
                CloudPreferences().restore(preferences, library: result.archive.library)
            }
            if let owner = api.user?.id {
                for client in clients where result.archive.transferred(user: owner, client: client) {
                    lists[client] = nil
                }
            }
            return L10n.format("@1完成，@2 个档案，@3 条游玩记录。", "\(replace ? L10n.text("恢复") : L10n.text("合并"))", "\(result.archive.library.profiles.count)", "\(result.plays)")
        }
    }
}
