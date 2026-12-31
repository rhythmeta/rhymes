import Foundation
import Shared

struct CloudPreferences {
    private let defaults = UserDefaults.standard
    private let androidKey = "rhymes.preferences.android.v1"

    private func read<T: Decodable>(_ key: String, fallback: T) -> T {
        guard let data = defaults.data(forKey: key) else { return fallback }
        return (try? JSONDecoder().decode(T.self, from: data)) ?? fallback
    }

    private func save<T: Encodable>(_ value: T, _ key: String) {
        if let data = try? JSONEncoder().encode(value) { defaults.set(data, forKey: key) }
    }

    func export(_ library: Shared.Library) -> BackupPreferences {
        let games = Dictionary(uniqueKeysWithValues: Game.entries.map { game in
            (game, export(game, players: library.profiles.filter { $0.game == game }))
        })
        return BackupPreferences(appearance: defaults.string(forKey: "appearance") ?? "system",
            scannerBoxes: defaults.bool(forKey: "scanner.showBoundingBoxes"),
            hardestFirst: defaults.bool(forKey: "dan.hardestFirst"),
            maiPreview: MaiChartPreviewSettingsStore.shared.settings.backup,
            chuniPreview: ChuniChartPreviewSettingsStore.shared.settings.kmp, games: games,
            android: AndroidOptions.companion.read(raw: defaults.string(forKey: androidKey)))
    }

    private func browser(_ game: Game, folder: Bool) -> BrowserOptions {
        let prefix = (folder ? "collections." : "catalog.") + game.name + "."
        let grid = defaults.object(forKey: prefix + "grid") as? Bool ?? defaults.bool(forKey: "catalog.grid")
        let columns = defaults.object(forKey: prefix + "columns") as? Int ?? defaults.object(forKey: "catalog.gridColumns") as? Int
        return BrowserOptions(sort: defaults.string(forKey: prefix + "sort") ?? (folder ? "default" : "versionDate"),
            ascending: defaults.object(forKey: prefix + "ascending") as? Bool ?? folder, grid: grid,
            columns: columns == 3 ? 3 : 5, filters: read(prefix + "filters", fallback: SongFilters(game: game)).shared)
    }

    private func export(_ game: Game, players: [Profile]) -> GameOptions {
        let scores = "scores.\(game.name)."
        let constants = "constants.\(game.name)."
        let items = game == .maimai ? "collectibles." : game.name.lowercased() + ".collectibles."
        let options = read(constants + "options", fallback: ConstantOptions(filters: SongFilters(game: game)))
        var filters = options.filters
        let maximum = SongFilters(game: game).upper
        filters.lower = defaults.object(forKey: constants + "lower") as? Double ?? (game == .ongeki ? 1 : maximum - 1)
        filters.upper = defaults.object(forKey: constants + "upper") as? Double ?? maximum
        let profiles = Dictionary(uniqueKeysWithValues: players.map { player in
            let plate = read("plate.\(game.name).\(player.id)", fallback: PlateSelection(game: game))
            return (player.sourceId ?? player.id, ProfileOptions(best: BestOptions(player: player).settings,
                version: plate.version, goal: plate.goal, difficulty: plate.difficulty,
                remaining: plate.remaining, ranked: plate.ranked))
        })
        let scope = defaults.string(forKey: "random.\(game.name).scope").flatMap(SongScope.init(rawValue:))
            ?? (defaults.bool(forKey: "random.\(game.name).unavailable") ? .all : .current)
        return GameOptions(catalog: browser(game, folder: false), collections: browser(game, folder: true),
            randomScope: scope == .current ? "CURRENT" : scope == .anyServer ? "ANY" : "ALL",
            scoreGrid: defaults.object(forKey: scores + "grid") as? Bool ?? true,
            scoreColumns: defaults.integer(forKey: scores + "columns") == 3 ? 3 : 5,
            scoreOrder: Int32(clamping: defaults.integer(forKey: scores + "order")),
            scoreAscending: defaults.bool(forKey: scores + "ascending"),
            scoreTab: Int32(clamping: defaults.integer(forKey: scores + "tab")),
            criteria: read(scores + "filters", fallback: ScoreCriteria(game: game)).shared,
            constants: filters.shared, scores: options.scores, special: options.special,
            kind: defaults.string(forKey: items + "kind") ?? (game == .maimai ? "title" : "trophy"),
            rarity: defaults.string(forKey: items + "rarity") ?? "", byName: defaults.bool(forKey: items + "byName"),
            ascending: defaults.bool(forKey: items + "ascending"), profiles: profiles)
    }

    func restore(_ preferences: BackupPreferences, library: Shared.Library) {
        defaults.set(preferences.appearance, forKey: "appearance")
        defaults.set(preferences.scannerBoxes, forKey: "scanner.showBoundingBoxes")
        defaults.set(preferences.hardestFirst, forKey: "dan.hardestFirst")
        defaults.set(preferences.android?.encode(), forKey: androidKey)
        MaiChartPreviewSettingsStore.shared.replace(with: MaiChartPreviewSettings(backup: preferences.maiPreview))
        ChuniChartPreviewSettingsStore.shared.update { $0 = ChuniChartPreviewSettings(preferences.chuniPreview) }
        for (game, options) in preferences.games {
            restore(options.catalog, prefix: "catalog.\(game.name).", game: game)
            restore(options.collections, prefix: "collections.\(game.name).", game: game)
            let scope: SongScope = options.randomScope == "CURRENT" ? .current : options.randomScope == "ANY" ? .anyServer : .all
            defaults.set(scope.rawValue, forKey: "random.\(game.name).scope")
            let scores = "scores.\(game.name)."
            defaults.set(options.scoreGrid, forKey: scores + "grid")
            defaults.set(Int(options.scoreColumns), forKey: scores + "columns")
            defaults.set(Int(options.scoreOrder), forKey: scores + "order")
            defaults.set(options.scoreAscending, forKey: scores + "ascending")
            defaults.set(Int(options.scoreTab), forKey: scores + "tab")
            var criteria = ScoreCriteria(game: game)
            criteria.songs = SongFilters(options.criteria.catalog, game: game)
            for (dimension, values) in options.criteria.selected { criteria.choices[dimension.name] = values }
            save(criteria, scores + "filters")
            let constants = "constants.\(game.name)."
            var filters = SongFilters(options.constants, game: game)
            defaults.set(filters.lower, forKey: constants + "lower")
            defaults.set(filters.upper, forKey: constants + "upper")
            filters.lower = 1
            filters.upper = SongFilters(game: game).upper
            save(ConstantOptions(filters: filters, scores: options.scores, special: options.special), constants + "options")
            let items = game == .maimai ? "collectibles." : game.name.lowercased() + ".collectibles."
            defaults.set(options.kind, forKey: items + "kind")
            defaults.set(options.rarity, forKey: items + "rarity")
            defaults.set(options.byName, forKey: items + "byName")
            defaults.set(options.ascending, forKey: items + "ascending")
            for player in library.profiles where player.game == game {
                guard let value = options.profiles[player.sourceId ?? player.id] else { continue }
                BestOptions(value.best, game: game).persist(for: player)
                var plate = PlateSelection(game: game)
                plate.version = value.version
                plate.goal = value.goal
                plate.difficulty = value.difficulty
                plate.remaining = value.remaining
                plate.ranked = value.ranked
                save(plate, "plate.\(game.name).\(player.id)")
            }
        }
    }

    private func restore(_ options: BrowserOptions, prefix: String, game: Game) {
        defaults.set(options.sort, forKey: prefix + "sort")
        defaults.set(options.ascending, forKey: prefix + "ascending")
        defaults.set(options.grid, forKey: prefix + "grid")
        defaults.set(Int(options.columns), forKey: prefix + "columns")
        save(SongFilters(options.filters, game: game), prefix + "filters")
    }
}

private extension SongFilters {
    init(_ value: CatalogFilters, game: Game) {
        self.init(game: game, favorites: value.favoritesOnly)
        scope = value.playableOnly ? .current : value.hideDeleted ? .anyServer : .all
        categories = value.categories
        versions = value.versions
        difficulties = value.difficulties
        types = value.types
        lower = value.minLevel
        upper = value.maxLevel
    }
}

private extension BestOptions {
    init(_ value: BestSettings, game: Game) {
        self.init(game: game)
        old = Int(value.old)
        recent = Int(value.recent)
        theoretical = value.theoretical
        constant = value.constant == .fitted ? .fitted : value.constant == .version_ ? .version : .server
        difficulties = value.filters.difficulties
        lower = value.filters.minLevel
        upper = value.filters.maxLevel
        categories = value.filters.categories
        types = value.filters.types
        ranks = value.ranks
        stars = value.stars
        clear = value.clear
        combo = value.combo
        sync = value.sync
    }
}

private extension MaiChartPreviewSettings {
    var backup: ChartPreviewSettings {
        ChartPreviewSettings(hiSpeed: hiSpeed, playbackSpeed: playbackSpeed, rhythmSpeed: rhythmSpeed,
            slideDelay: slideDelay, alwaysKeepHiSpeed: alwaysKeepHiSpeed,
            mirrorMode: MirrorMode.entries.first { $0.name.lowercased() == mirrorMode.rawValue } ?? .none,
            judgmentLineDesign: JudgmentLineDesign.entries.first {
                $0.name.replacingOccurrences(of: "_", with: "").lowercased() == judgmentLineDesign.rawValue.lowercased()
            } ?? .simple,
            slideRotation: slideRotation, pinkSlideStart: pinkSlideStart, highlightExNotes: highlightExNotes,
            normalColorBreakSlide: normalColorBreakSlide, showFireworks: showFireworks, showHitEffect: showHitEffect,
            showNoteTotal: showNoteTotal, showBreakCount: showBreakCount, musicVolume: musicVolume,
            answerVolume: answerVolume, judgeVolume: judgeVolume, musicOffsetMs: Int32(clamping: musicOffsetMs),
            sfxOffsetMs: Int32(clamping: sfxOffsetMs), disableFullscreenGestures: disableFullscreenGestures)
    }

    init(backup value: ChartPreviewSettings) {
        self.init()
        hiSpeed = value.hiSpeed
        playbackSpeed = value.playbackSpeed
        rhythmSpeed = value.rhythmSpeed
        slideDelay = value.slideDelay
        alwaysKeepHiSpeed = value.alwaysKeepHiSpeed
        mirrorMode = MaiMirrorMode(rawValue: value.mirrorMode.name.lowercased()) ?? .none
        judgmentLineDesign = value.judgmentLineDesign == .noLine ? .noLine :
            MaiJudgmentLineDesign(rawValue: value.judgmentLineDesign.name.lowercased()) ?? .simple
        slideRotation = value.slideRotation
        pinkSlideStart = value.pinkSlideStart
        highlightExNotes = value.highlightExNotes
        normalColorBreakSlide = value.normalColorBreakSlide
        showFireworks = value.showFireworks
        showHitEffect = value.showHitEffect
        showNoteTotal = value.showNoteTotal
        showBreakCount = value.showBreakCount
        musicVolume = value.musicVolume
        answerVolume = value.answerVolume
        judgeVolume = value.judgeVolume
        musicOffsetMs = Int(value.musicOffsetMs)
        sfxOffsetMs = Int(value.sfxOffsetMs)
        disableFullscreenGestures = value.disableFullscreenGestures
    }
}
