import Shared
import Foundation

func opNumber(_ value: Double) -> String { value.formatted(.number.precision(.fractionLength(2))) }

struct DetailRankRow: Equatable {
    let rank: String
    let score: Int32
    let rating: Double
    let delta: Double

    static func rows(_ constant: Double) -> [Self] {
        let ranks = ChartDetailsKt.chartRanks
        return ranks.enumerated().map { index, rank in
            let rating = rank.rating(game: .chunithm, level: constant)
            let next = index + 1 < ranks.count ? ranks[index + 1].rating(game: .chunithm, level: constant) : 0
            return Self(rank: rank.name, score: rank.score, rating: rating, delta: max(0, rating - next))
        }
    }

    static func near(_ rows: [Self], score: Int32) -> [Self] {
        guard let index = rows.firstIndex(where: { score >= $0.score }) else { return rows }
        return Array(rows[max(0, index - 2)..<min(rows.count, index + 3)])
    }
}
