import Shared
import Foundation

func opNumber(_ value: Double) -> String { value.formatted(.number.precision(.fractionLength(2))) }

struct DetailRankRow: Equatable {
    let rank: String
    let score: Int32
    let rating: Double
    let delta: Double

    static func rows(_ constant: Double, game: Game = .chunithm, combo: String? = nil, fullBell: Bool = false) -> [Self] {
        let ranks = game == .ongeki ? OngekiRating.shared.table : ChartDetailsKt.chartRanks
        let ratings = ranks.map { rank in
            game == .ongeki
                ? OngekiRating.shared.technical(constant: constant, score: rank.score, combo: combo, fullBell: fullBell)
                : rank.rating(game: game, level: constant)
        }
        return ranks.enumerated().map { index, rank in
            let rating = ratings[index]
            let next = index + 1 < ranks.count ? ratings[index + 1] : (game == .ongeki ? rating : 0)
            return Self(rank: rank.name, score: rank.score, rating: rating, delta: max(0, rating - next))
        }
    }

    static func near(_ rows: [Self], score: Int32) -> [Self] {
        guard let index = rows.firstIndex(where: { score >= $0.score }) else { return rows }
        return Array(rows[max(0, index - 2)..<min(rows.count, index + 3)])
    }
}
