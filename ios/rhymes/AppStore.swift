import SwiftUI
import Shared

extension Game {
    var label: String { self == .maimai ? "maimai DX" : self == .ongeki ? "ONGEKI" : "CHUNITHM" }
    var color: Color { self == .maimai ? .indigo : self == .ongeki ? .pink : .orange }
    var symbol: String { self == .maimai ? "circle.hexagongrid.fill" : self == .ongeki ? "music.note" : "pianokeys" }
}

extension Server {
    var label: String { self == .jp ? L10n.text("日服") : self == .intl ? L10n.text("国际服") : L10n.text("国服") }
    var color: Color { self == .jp ? .pink : self == .intl ? .blue : .orange }
}

extension VersionIndex {
    static var intlCutoff: String {
        let calendar = Calendar(identifier: .gregorian)
        let date = calendar.date(byAdding: .month, value: -4, to: .now) ?? .now
        return date.ISO8601Format(.iso8601(timeZone: calendar.timeZone).year().month().day())
    }

    func current(_ game: Game, _ server: Server) -> String {
        automatic(game: game, server: server, intlCutoff: Self.intlCutoff)
    }
}

@Observable final class GameData {
    var status: BundleStatus?
    var covers: CoverProgress?
    private var installed: InstalledCatalog?
    var displayProfile: Profile?
    var catalog: InstalledCatalog? { installed?.forDisplay(profile: displayProfile) }
    var versions: VersionIndex { catalog?.versions ?? VersionIndex.companion.bundled }

    init(_ game: Game, bridge: IosLibrary, updates: CatalogUpdates) {
        bridge.observe(updates: updates, game: game) { [weak self] status in
            self?.status = status
            if self?.installed !== status.installed { self?.installed = status.installed }
        } covers: { [weak self] in self?.covers = $0 }
    }
}

@Observable final class AppStore {
    static let directory = URL.applicationSupportDirectory.appending(path: "rhymes")
    private let file = directory.appending(path: "library.json").path(percentEncoded: false)
    private(set) var restoring = true
    @ObservationIgnored private var writing = false
    @ObservationIgnored private var waiting = [CheckedContinuation<Void, Never>]()
    let bridge = IosLibrary()
    let chuniCollection = ChuniCollection()
    let updates: CatalogUpdates
    private let data: [Game: GameData]
    private(set) var archive: IosArchive? {
        didSet {
            let player = archive?.library.active
            for (game, state) in data {
                state.displayProfile = player?.game == game ? player : nil
            }
        }
    }
    var library: Shared.Library? { archive?.library }
    let cloud = CloudAccount()
    let scanModels = ScanModelLibrary()
    let fishImport = ScoreImportSession(.fish)
    let lxnsImport = ScoreImportSession(.lxns)
    let archiveImport = ScoreImportSession(.archive)
    let astroImport = ScoreImportSession(.astro)
    let sgwcmaidImport = ScoreImportSession(.sgwcmaid)
    let sdgaImport = ScoreImportSession(.sdga)
    let otogameImport = ScoreImportSession(.otogame)
    var error: String?

    init() {
        var cache = Self.directory.appending(path: "catalogs", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: cache, withIntermediateDirectories: true)
        var options = URLResourceValues()
        options.isExcludedFromBackup = true
        try? cache.setResourceValues(options)
        // Earlier builds passed a URL-encoded path to Okio. Keep downloaded bundles
        // and covers when moving each game to the actual Application Support folder.
        let cachePath = cache.path(percentEncoded: false)
        let legacyPath = cache.path(percentEncoded: true)
        if legacyPath != cachePath {
            for game in Game.entries {
                let folder = game.name.lowercased()
                let old = URL(filePath: legacyPath).appending(path: folder)
                let target = cache.appending(path: folder)
                if FileManager.default.fileExists(atPath: old.path(percentEncoded: false)),
                   !FileManager.default.fileExists(atPath: target.path(percentEncoded: false)) {
                    try? FileManager.default.moveItem(at: old, to: target)
                }
            }
        }
        let updater = CatalogUpdates(directory: cachePath)
        updates = updater
        let client = bridge
        data = Dictionary(uniqueKeysWithValues: Game.entries.map {
            ($0, GameData($0, bridge: client, updates: updater))
        })
        restore()
    }

    func restore() {
        restoring = true
        Task {
            archive = try? await IosArchive.companion.loadFile(path: file)
            restoring = false
        }
    }

    // The main actor can re-enter during disk I/O. Read the latest snapshot only
    // after the previous writer has either published its archive or rolled back.
    private func beginWrite() async {
        if writing {
            await withCheckedContinuation { waiting.append($0) }
        } else {
            writing = true
        }
    }

    private func endWrite() {
        if waiting.isEmpty { writing = false }
        else { waiting.removeFirst().resume() }
    }

    func state(_ game: Game) -> GameData { data[game]! }

    func subtitle(_ profile: Profile) -> String {
        let index = state(profile.game).versions
        let raw = profile.gameVersion ?? index.current(profile.game, profile.server)
        return [index.serverBadge(game: profile.game, server: profile.server, version: raw), profile.title].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    func favorites(_ game: Game) -> Set<String> {
        guard let library else { return [] }
        return bridge.favorites(library: library, game: game)
    }

    func toggle(_ song: CatalogSong, game: Game) {
        Task { await save { bridge.toggle(library: $0, game: game, id: song.id) } }
    }

    func select(_ profile: Profile) async {
        await save { data in
            guard data.profiles.contains(where: { $0.id == profile.id }) else { return nil }
            return data.select(id: profile.id)
        }
    }

    func delete(_ profile: Profile) {
        Task {
            let removed = await save { data in
                guard profile.id != data.activeId, data.profiles.contains(profile) else { return nil }
                return data.delete(id: profile.id)
            }
            if removed { removeAvatar(profile.avatarFile) }
        }
    }

    private func removeAvatar(_ name: String?) {
        guard let name, IosCloud.companion.isLocalAvatar(name: name) else { return }
        try? FileManager.default.removeItem(at: Self.directory.appending(path: name))
    }

    func commit(_ profile: Profile, original: Profile?, image: Data?,
                prepare: (Shared.Library) -> Shared.Library = { $0 }) async throws {
        await beginWrite()
        defer { endWrite() }
        guard let library, original.map({ library.profiles.contains($0) }) ?? true else {
            throw CocoaError(.fileWriteUnknown)
        }
        if let image, let name = profile.avatarFile {
            try image.write(to: Self.directory.appending(path: name), options: .atomic)
        }
        let next = original == nil ? library.add(profile: profile) : library.edit(profile: profile)
        do { try await persist(prepare(next)) } catch {
            if image != nil { removeAvatar(profile.avatarFile) }
            throw error
        }
        if original?.avatarFile != profile.avatarFile { removeAvatar(original?.avatarFile) }
    }

    @discardableResult func save(_ update: (Shared.Library) -> Shared.Library?) async -> Bool {
        await beginWrite()
        defer { endWrite() }
        guard let library, let next = update(library) else { return false }
        do { try await persist(next); return true } catch {
            self.error = L10n.text("无法保存更改，请检查可用存储空间后重试。")
            return false
        }
    }

    func saveScores(_ next: Shared.Library, baseline: IosArchive) async throws -> Bool {
        await beginWrite()
        defer { endWrite() }
        guard archive === baseline else { return false }
        try await persist(next)
        return true
    }

    private func persist(_ next: Shared.Library) async throws {
        guard let archive else { throw CocoaError(.fileReadUnknown) }
        let updated = archive.replacing(data: next)
        try await updated.saveFile(path: file)
        self.archive = updated
    }

    func commitImport(_ result: IosImport, baseline: IosArchive, replace: Bool) async throws {
        await beginWrite()
        defer { endWrite() }
        do {
            guard archive === baseline else {
                throw CloudFailure(L10n.text("本机档案已变更，请重试引继或恢复。"))
            }
            try result.bindings.applyChanges()
            try await result.saveFile(path: file)
            archive = result.archive
        } catch {
            result.staged.forEach { removeAvatar($0) }
            try result.bindings.rollback()
            throw error
        }
        if replace {
            let inUse = Set(result.archive.library.profiles.compactMap(\.avatarFile))
            for name in baseline.library.profiles.compactMap(\.avatarFile) where !inUse.contains(name) {
                removeAvatar(name)
            }
        }
    }
}
