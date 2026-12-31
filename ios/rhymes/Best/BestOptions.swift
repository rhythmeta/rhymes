import Foundation
import Shared

extension BestSettings {
    var oldTitle: String { "B\(old)" }
    func recentTitle(_ game: Game) -> String { (game == .maimai ? "B" : "N") + String(recent) }
}

nonisolated struct BestOptions: Equatable, Codable {
    enum Constant: String, Codable {
        case server = "默认"
        case fitted = "拟合定数"
        case version = "版本定数"

        var shared: BestConstant {
            switch self {
            case .server: .server
            case .fitted: .fitted
            case .version: .version_
            }
        }
    }

    var old: Int
    var recent: Int
    var theoretical = false
    var version: String?
    var constant = Constant.server
    var difficulties = Set<String>()
    var lower = 1.0
    var upper: Double
    var categories = Set<String>()
    var types = Set<String>()
    var ranks = Set<String>()
    var stars = Set<String>()
    var clear = Set<String>()
    var combo = Set<String>()
    var sync = Set<String>()

    init(game: Game) {
        old = Int(game.oldSlots)
        recent = Int(game.newSlots)
        upper = CatalogFilters.companion.defaults(game: game).maxLevel
    }

    private static func key(_ player: Profile) -> String {
        "best.\(player.game.name).\(player.id).options"
    }

    init(player: Profile) {
        self.init(game: player.game)
        if let data = UserDefaults.standard.data(forKey: Self.key(player)),
           var saved = try? JSONDecoder().decode(Self.self, from: data),
           (1...99).contains(saved.old), (1...99).contains(saved.recent),
           saved.lower >= 1, saved.lower <= saved.upper {
            if player.game == .ongeki {
                saved.difficulties.formIntersection(BestSettings.companion.difficultyOptions(game: player.game))
                if saved.upper == 16 { saved.upper = upper }
            }
            guard saved.upper <= upper else { return }
            self = saved
        }
    }

    func persist(for player: Profile) {
        var saved = self
        saved.version = nil
        if let data = try? JSONEncoder().encode(saved) {
            UserDefaults.standard.set(data, forKey: Self.key(player))
        }
    }

    var settings: BestSettings {
        let filters = CatalogFilters(categories: categories, versions: [], difficulties: difficulties,
            types: types, minLevel: lower, maxLevel: upper, favoritesOnly: false, playableOnly: true, hideDeleted: false)
        return BestSettings(old: Int32(old), recent: Int32(recent), theoretical: theoretical, version: version,
            constant: constant.shared, filters: filters, ranks: ranks, stars: stars, clear: clear, combo: combo, sync: sync)
    }
}
