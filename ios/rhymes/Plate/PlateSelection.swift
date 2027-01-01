import Shared
import SwiftUI

struct PlateSelection: Codable, Equatable {
    var version: String?
    var difficulty: String
    private var goalName: String
    var remaining = false
    var ranked = true

    init(game: Game) {
        difficulty = game == .maimai ? "MAS" : ""
        goalName = PlateGoal.companion.defaultFor(game: game).name
    }

    var goal: PlateGoal {
        get { PlateGoal.entries.first { $0.name == goalName } ?? .sho }
        set { goalName = newValue.name }
    }

    mutating func select(_ group: PlateGroup) {
        version = group.name
        goal = group.supportedGoal(value: goal)
        difficulty = group.supportedDifficulty(value: difficulty)
    }

    func resolved(in groups: [PlateGroup], game: Game) -> Self {
        let candidates = groups.filter { game == .maimai || $0.goals.contains(goal) }
        var result = self
        if let group = candidates.first(where: { $0.name == version }) ?? candidates.first ?? groups.first {
            result.select(group)
        }
        return result
    }

    static func label(_ difficulty: String) -> String {
        switch difficulty {
        case "": L10n.text("全部难度")
        case "BAS": "BASIC"
        case "ADV": "ADVANCED"
        case "EXP": "EXPERT"
        case "MAS": "MASTER"
        case "Re:M": "Re:MASTER"
        default: difficulty
        }
    }
}

extension PlateGoal {
    var accent: Color {
        switch self {
        case .kiwami: Color(hex: "36BF63")
        case .sho: Color(hex: "FCA13B")
        case .shin: Color(hex: "F7536A")
        case .maimai: Color(hex: "A34EE4")
        case .spirit: Color(hex: "39A66B")
        case .tribute: Color(hex: "D49A2B")
        case .legend: Color(hex: "E45D7B")
        case .abfb: Color(hex: "E45D89")
        case .ab: Color(hex: "D49A2B")
        case .fb: Color(hex: "369BBC")
        case .forever: Color(hex: "AA78CC")
        default: .accentColor
        }
    }
}
