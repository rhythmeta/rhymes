import Foundation
import Shared

nonisolated enum L10n {
    static var language: String { Bundle.main.preferredLocalizations.first ?? "zh-Hans" }

    static func text(_ key: String) -> String {
        Bundle.main.localizedString(forKey: key, value: nil, table: nil)
    }

    static func format(_ key: String, _ arguments: String...) -> String {
        render(key, arguments)
    }

    // SharedMessage uses numbered @1 placeholders. Never reinterpret user text as a format string.
    private static func render(_ key: String, _ arguments: [String]) -> String {
        let template = text(key)
        guard !arguments.isEmpty else { return template }
        return template.replacing(/@([0-9]+)/) { match in
            guard let index = Int(match.1), index > 0, index <= arguments.count else {
                return String(match.0)
            }
            return arguments[index - 1]
        }
    }

    // Match Android's display-only conversions. These strings are also stored as identifiers.
    static func gameLabel(_ value: String) -> String {
        switch value {
        case "无", "标准", "彩 FC", "铂 FC", "金 FC", "S+ 及以下", "其他", "极", "将", "未游玩":
            text(value)
        default:
            value
        }
    }

    static func install() {
        SharedMessage.companion.localize = { message, args in
            render("shared." + message.name, (0..<args.size).map { index in
                args.get(index: index).map { String(describing: $0) } ?? ""
            })
        }
    }
}

extension PlateGoal {
    var localizedRequirement: String {
        guard requirement.hasSuffix(" 或以上") else { return requirement }
        let marker = requirement.components(separatedBy: " 或以上")[0]
        return L10n.format("shared.orBetter", L10n.gameLabel(marker))
    }
}
