import Shared
import SwiftUI

@Observable final class ScoreImportSession {
    enum Provider: String {
        case archive = "存档导入"
        case fish = "Diving Fish", lxns = "LXNS", astro = "AstroDX", otogame = "Otogame", sgwcmaid = "SGWCMAID", sdga = "SDGA"

        var symbol: String {
            switch self {
            case .sgwcmaid: "qrcode"
            case .sdga: "globe.asia.australia.fill"
            case .fish: "fish.fill"
            case .lxns: "snowflake"
            case .archive: "archivebox.fill"
            case .astro: "externaldrive.fill"
            case .otogame: "clock.arrow.trianglehead.counterclockwise.rotate.90"
            }
        }
    }

    let source: Provider
    private let api: IosScoreImport?
    let otogame: OtogameSession?
    let sdga: SdgaModel?
    private(set) var pageProgress: (Int, Int)?
    private(set) var cache: (name: String, data: Data)?
    private var task: Task<Void, Never>?
    private(set) var connected = false
    private(set) var target: Profile?
    enum Phase: String {
        case reading = "正在读取存档"
        case parsing = "正在匹配谱面"
        case authorizing = "正在请求授权"
        case waiting = "等待水鱼授权"
        case fetching = "正在获取成绩"
        case saving = "正在保存成绩"
        case disconnecting = "正在解除授权"
    }
    private(set) var phase = Phase.authorizing
    private(set) var deviceCode = ""
    private(set) var deviceURL: URL?
    private(set) var notice: ImportNotice?
    private(set) var canCancel = false
    var browser: AuthorizationPage?
    var busy: Bool { target != nil }
    var fish: Bool { source == .fish }
    var name: String { L10n.text(source.rawValue) }

    init(_ source: Provider) {
        self.source = source
        otogame = source == .otogame ? OtogameSession() : nil
        sdga = source == .sdga ? SdgaModel() : nil
        switch source {
        case .fish, .lxns: api = IosScoreImport(source: source == .fish ? .fish : .lxns, secrets: RhythmetaKeychain())
        default: api = nil
        }
    }

    func clearNotice() { notice = nil }

    func refresh() {
        guard let api else { return }
        do { connected = try api.connected() }
        catch { notice = .failure(L10n.text("无法读取授权信息，请解锁设备后重试。")) }
    }

    func cancel() {
        guard canCancel else { return }
        canCancel = false
        task?.cancel()
        api?.cancel()
    }

    func authorize(_ profile: Profile) {
        guard let api else { return }
        perform(profile, phase: .authorizing) {
            let address = try await api.authorizationPage()
            guard let url = URL(string: address) else { throw URLError(.badURL) }
            self.browser = AuthorizationPage(url: url)
        }
    }

    func disconnect(_ profile: Profile) {
        if let otogame {
            otogame.disconnect()
            notice = nil
        } else if let api {
            perform(profile, phase: .disconnecting) { try await api.disconnect() }
        }
    }

    func selectCache(_ result: Result<URL, Error>, profile: Profile) {
        guard !busy else { return }
        cache = nil
        perform(profile, phase: .reading) {
            let url = try result.get()
            self.cache = (url.lastPathComponent, try await AstroDxCacheCodec.read(url))
        }
    }

    func importArchive(_ url: URL, profile: Profile, catalog: InstalledCatalog, store: AppStore) {
        guard source == .archive, profile.game == .chunithm, store.library?.active?.id == profile.id else { return }
        let version = profile.gameVersion ?? catalog.versions.current(profile.game, profile.server)
        let badge = catalog.versions.badge(game: profile.game, version: version)
        perform(profile, phase: .reading, cancellable: true) { [self] in
            let json = try await Self.readArchive(url)
            try Task.checkCancellation()
            phase = .parsing
            let batch = try await IosScoreBatches.shared.archive(json: json, profile: profile, catalog: catalog, version: badge)
            try await save(profile, store: store) { try await IosScoreBatches.shared.merge(batch: batch, data: $0) }
        }
    }

    @concurrent
    private static func readArchive(_ url: URL) async throws -> String {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        return try String(contentsOf: url, encoding: .utf8)
    }

    func start(_ profile: Profile, catalog: InstalledCatalog, code: String? = nil, store: AppStore) {
        let versions = catalog.versions
        let version = profile.gameVersion ?? versions.current(profile.game, profile.server)
        let badge = versions.badge(game: profile.game, version: version)
        if source == .sgwcmaid {
            guard profile.game == .maimai, profile.server == .cn else { return }
            perform(profile, phase: .fetching, cancellable: true) { [self] in
                let json = try await SgwcmaidService.fetch(profile, code: code)
                try Task.checkCancellation()
                phase = .parsing
                let batch = try await IosScoreBatches.shared.sgwcmaid(json: json, profile: profile, catalog: catalog,
                                                                    version: badge, quick: code == nil)
                try await save(profile, store: store) { try await IosScoreBatches.shared.mergeCabinet(batch: batch, data: $0) }
            }
            return
        }
        let initial: Phase = source == .astro ? .parsing : (connected || otogame != nil ? .fetching : .authorizing)
        perform(profile, phase: initial, cancellable: true) { [self] in
            if let otogame {
                let batch = try await otogame.fetch(profile, catalog: catalog, version: badge) { page, total in
                    self.pageProgress = (page, total)
                }
                try await save(profile, store: store) { try await IosScoreBatches.shared.mergeOtogame(batch: batch, data: $0) }
                return
            }
            let batch: ScoreBatch
            if let cache, source == .astro {
                let json = try await AstroDxCacheCodec.decode(cache.data)
                try Task.checkCancellation()
                batch = try await IosScoreBatches.shared.astro(json: json, profile: profile, catalog: catalog, version: badge)
            } else if let api {
                batch = try await api.download(profile: profile, catalog: catalog, version: badge, code: code,
                    device: { [weak self] address, code in
                        guard let self, let url = URL(string: address) else { return }
                        self.deviceCode = code
                        self.deviceURL = url
                        self.phase = .waiting
                        self.browser = AuthorizationPage(url: url)
                    }, fetching: { [weak self] in
                        self?.clearDevice()
                        self?.phase = .fetching
                        self?.refresh()
                    })
            } else { throw AstroDxCacheError.invalid }
            try await save(profile, store: store) { try await IosScoreBatches.shared.merge(batch: batch, data: $0) }
        }
    }

    func startSDGA(_ profile: Profile, catalog: InstalledCatalog, card: String, extra: String, store: AppStore) {
        startSDGA(profile, catalog: catalog, store: store, saved: false, card: card, extra: extra)
    }

    func startSDGASaved(_ profile: Profile, catalog: InstalledCatalog, store: AppStore) {
        startSDGA(profile, catalog: catalog, store: store, saved: true, card: "", extra: "")
    }

    private func startSDGA(_ profile: Profile, catalog: InstalledCatalog, store: AppStore,
                           saved: Bool, card: String, extra: String) {
        guard source == .sdga, profile.game == .maimai, profile.server == .intl else { return }
        let versions = catalog.versions
        let version = profile.gameVersion ?? versions.current(profile.game, profile.server)
        let badge = versions.badge(game: profile.game, version: version)
        perform(profile, phase: .fetching, cancellable: true) { [self] in
            let fetched = saved
                ? try await SdgaService.fetchSaved(profile)
                : try await SdgaService.fetch(profile, card: card, extra: extra)
            try Task.checkCancellation()
            phase = .parsing
            let json = String(decoding: fetched.music, as: UTF8.self)
            let batch = try await IosScoreBatches.shared.sdga(
                json: json, profile: profile, catalog: catalog, version: badge)
            try await save(profile, store: store) {
                try await IosScoreBatches.shared.mergeCabinet(batch: batch, data: $0)
            }
            SdgaService.remember(
                profileID: profile.id, rawCredential: fetched.rawCredential,
                playerName: fetched.playerName)
            if store.library?.active?.id == profile.id {
                sdga?.loadSaved(profileID: profile.id)
                sdga?.clearCredential()
            }
        }
    }

    private func save(_ profile: Profile, store: AppStore,
                      merge: (Shared.Library) async throws -> IosScoreMerge) async throws {
        try Task.checkCancellation()
        canCancel = false
        phase = .saving
        // Rebase if a profile switch or another import committed while merging.
        while let archive = store.archive {
            let result = try await merge(archive.library)
            guard store.archive === archive else { continue }
            if result.summary.updated != 0 || result.ratings != 0 {
                guard try await store.saveScores(result.data, baseline: archive) else { continue }
            }
            notice = .result(result.summary, profile, source, result.ratings)
            return
        }
        throw CocoaError(.fileReadUnknown)
    }

    private func clearDevice() {
        if deviceURL != nil { browser = nil }
        deviceURL = nil
        deviceCode = ""
    }

    private func perform(_ profile: Profile, phase: Phase, cancellable: Bool = false,
                         action: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        target = profile
        self.phase = phase
        notice = nil
        canCancel = cancellable
        task = Task {
            defer {
                pageProgress = nil
                clearDevice()
                refresh()
                target = nil
                canCancel = false
                task = nil
            }
            do {
                try Task.checkCancellation()
                try await action()
            } catch {
                if !Task.isCancelled { notice = .failure(message(error)) }
            }
        }
    }

    private func message(_ error: Error) -> String {
        let cause = (error as NSError).kotlinException
        if phase == .saving { return source == .sgwcmaid ? cabinetText("saveFailure") : L10n.text("无法保存成绩，请检查目标档案和存储空间。") }
        if source == .archive {
            if cause is InvalidChuniArchive || (error as? CocoaError)?.code == .fileReadInapplicableStringEncoding {
                return L10n.text("存档无效。请选择包含游玩记录或最高成绩的 CHUNITHM 存档 JSON 文件。")
            }
            return phase == .reading ? L10n.text("无法读取文件，请重新选择存档。") : L10n.text("无法加载曲目索引，请检查网络连接后重试。")
        }
        if source == .astro {
            if error as? AstroDxCacheError == .tooLarge { return L10n.text("存档过大，请选择不超过 16 MB 的 cache 文件。") }
            if (cause as? KotlinThrowable)?.message == "cache_version" { return L10n.text("仅支持 AstroDX v3 和 v4 存档。") }
            return L10n.text("无法读取 AstroDX 存档，请在游戏内保存后重新选择 cache 文件。")
        }
        if source == .sgwcmaid {
            return (error as? ScoreImportError)?.message ?? cabinetText("error.service")
        }
        if source == .sdga {
            return SdgaErrorText.message(for: error)
        }
        if let error = error as? OtogameIssue { return L10n.text(error.rawValue) }
        switch (cause as? DivingFishException)?.code ?? (cause as? LxnsException)?.code {
        case "invalid_grant", "unauthorized", "expired_token", "missing_pkce": return L10n.text("授权已失效，请重新授权。")
        case "invalid_client", "unauthorized_client", "invalid_scope", "forbidden": return L10n.text("请检查客户端 ID 和成绩读取权限。")
        case "access_denied": return L10n.text("授权被拒绝。")
        case "invalid_code": return L10n.text("请检查粘贴的授权码。")
        case "player_missing": return L10n.text("该账户没有对应游戏的玩家数据。")
        case "rate_limited": return L10n.text("请求过于频繁，请稍后重试。")
        case "invalid_response": return L10n.text("成绩服务返回了无法识别的数据。")
        default: return L10n.text("请求失败，请检查网络连接后重试。")
        }
    }
}
