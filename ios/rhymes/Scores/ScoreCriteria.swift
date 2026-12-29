import Shared
import Foundation

struct ScoreCriteria: Codable, Hashable {
    var songs: SongFilters
    var choices: [String: Set<String>] = [:]

    init(game: Game) { songs = SongFilters(game: game) }

    var shared: ScoreFilters {
        var filters = ScoreFilters(catalog: songs.shared, selected: [:])
        for dimension in ScoreDimension.entries {
            if let values = choices[dimension.name] {
                filters = filters.select(dimension: dimension, values: values)
            }
        }
        return filters
    }
}
