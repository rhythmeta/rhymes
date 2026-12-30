import SwiftUI
import Shared

extension Game {
    var label: String { self == .maimai ? "maimai DX" : "CHUNITHM" }
    var color: Color { self == .maimai ? .indigo : .orange }
    var symbol: String { self == .maimai ? "circle.hexagongrid.fill" : "pianokeys" }
}

extension Server {
    var label: String { self == .jp ? L10n.text("日服") : self == .intl ? L10n.text("国际服") : L10n.text("国服") }
    var color: Color { self == .jp ? .pink : self == .intl ? .blue : .orange }
}

extension VersionIndex {
    static var cutoffs: (china: String, intl: String) {
        let calendar = Calendar(identifier: .gregorian)
        func cutoff(_ unit: Calendar.Component, _ amount: Int) -> String {
            let date = calendar.date(byAdding: unit, value: amount, to: .now) ?? .now
            return date.ISO8601Format(.iso8601(timeZone: calendar.timeZone).year().month().day())
        }
        return (cutoff(.day, -454), cutoff(.month, -4))
    }

    func current(_ game: Game, _ server: Server) -> String {
        let dates = Self.cutoffs
        return automatic(game: game, server: server, chinaCutoff: dates.china, intlCutoff: dates.intl)
    }
}

@Observable final class GameData {
    var status: BundleStatus?
    var covers: CoverProgress?
    var catalog: InstalledCatalog?
    var versions: VersionIndex { catalog?.versions ?? VersionIndex.companion.bundled }

    init(_ game: Game, bridge: IosLibrary, updates: CatalogUpdates) {
        bridge.observe(updates: updates, game: game) { [weak self] status in
            self?.status = status
            if self?.catalog !== status.installed { self?.catalog = status.installed }
        } covers: { [weak self] in self?.covers = $0 }
    }
}

@Observable final class AppStore {
    static let directory = URL.applicationSupportDirectory.appending(path: "rhymes")
    private let file = directory.appending(path: "library.json")
    let bridge = IosLibrary()
    let chuniCollection = ChuniCollection()
    let updates: CatalogUpdates
    private let data: [Game: GameData]
    private(set) var archive: IosArchive?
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
        do {
            let json: String?
            do {
                json = try String(contentsOf: file, encoding: .utf8)
            } catch CocoaError.fileReadNoSuchFile {
                json = nil
            }
            archive = try IosArchive.companion.read(json: json)
        } catch { archive = nil }
    }

    func state(_ game: Game) -> GameData { data[game]! }

    func subtitle(_ profile: Profile) -> String {
        let index = state(profile.game).versions
        let raw = profile.gameVersion ?? index.current(profile.game, profile.server)
        return [index.badge(game: profile.game, version: raw), profile.title].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    func favorites(_ game: Game) -> Set<String> {
        guard let library else { return [] }
        return bridge.favorites(library: library, game: game)
    }

    func toggle(_ song: CatalogSong, game: Game) {
        guard let library else { return }
        save(bridge.toggle(library: library, game: game, id: song.id))
    }

    func select(_ profile: Profile) {
        guard let library, library.profiles.contains(where: { $0.id == profile.id }) else { return }
        save(library.select(id: profile.id))
    }

    func delete(_ profile: Profile) {
        guard let library, profile.id != library.activeId, library.profiles.contains(profile) else { return }
        if save(library.delete(id: profile.id)) { removeAvatar(profile.avatarFile) }
    }

    private func removeAvatar(_ name: String?) {
        guard let name, IosCloud.companion.isLocalAvatar(name: name) else { return }
        try? FileManager.default.removeItem(at: Self.directory.appending(path: name))
    }

    func commit(_ profile: Profile, original: Profile?, image: Data?,
                prepare: (Shared.Library) -> Shared.Library = { $0 }) throws {
        guard let library, original.map({ library.profiles.contains($0) }) ?? true else {
            throw CocoaError(.fileWriteUnknown)
        }
        if let image, let name = profile.avatarFile {
            try image.write(to: Self.directory.appending(path: name), options: .atomic)
        }
        let next = original == nil ? library.add(profile: profile) : library.edit(profile: profile)
        do { try persist(prepare(next)) } catch {
            if image != nil { removeAvatar(profile.avatarFile) }
            throw error
        }
        if original?.avatarFile != profile.avatarFile { removeAvatar(original?.avatarFile) }
    }

    @discardableResult func save(_ next: Shared.Library) -> Bool {
        do { try persist(next); return true } catch {
            self.error = L10n.text("无法保存更改，请检查可用存储空间后重试。")
            return false
        }
    }

    private func persist(_ next: Shared.Library) throws {
        guard let archive else { throw CocoaError(.fileReadUnknown) }
        let updated = archive.replacing(data: next)
        try updated.encoded().write(to: file, atomically: true, encoding: .utf8)
        self.archive = updated
    }

    func commitImport(_ result: IosImport, baseline: IosArchive, replace: Bool) throws {
        do {
            guard archive === baseline else {
                throw CloudFailure(L10n.text("本机档案已变更，请重试引继或恢复。"))
            }
            try result.bindings.applyChanges()
            try result.encoded.write(to: file, atomically: true, encoding: .utf8)
            archive = result.archive
        } catch {
            result.staged.forEach { removeAvatar($0) }
            try result.bindings.rollback()
            throw error
        }
        if replace {
            baseline.library.profiles.forEach { removeAvatar($0.avatarFile) }
        }
    }
}
