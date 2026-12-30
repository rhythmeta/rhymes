import Shared
import SwiftUI

func overPowerNumber(_ value: Double) -> String {
    value.formatted(.number.precision(.fractionLength(2...3)))
}

extension OverPowerPoints {
    var rateText: String {
        (percent / 100).formatted(.percent.precision(.fractionLength(2)))
    }

    var tierStyle: AnyShapeStyle {
        switch tier {
        case .silver: AnyShapeStyle(Color.gray)
        case .gold: AnyShapeStyle(Color(red: 0.72, green: 0.53, blue: 0.15))
        case .platinum: AnyShapeStyle(Color(red: 0.45, green: 0.61, blue: 0.69))
        case .rainbow: AnyShapeStyle(LinearGradient(colors: [.pink, .orange, .mint, .indigo], startPoint: .leading, endPoint: .trailing))
        default: AnyShapeStyle(.primary)
        }
    }

    var nextGoal: String {
        guard pointsToNext > 0 else { return L10n.text("已达理论值") }
        let name: String
        switch nextTier {
        case .silver: name = L10n.text("银色")
        case .gold: name = L10n.text("金色")
        case .platinum: name = L10n.text("铂色")
        case .rainbow: name = L10n.text("虹色")
        default: return L10n.format("距 100.00% 还差 @1 OP", "\(overPowerNumber(pointsToNext))")
        }
        let target = (Double(nextPercent) / 100).formatted(.percent.precision(.fractionLength(2)))
        return L10n.format("距@1 @2 还差 @3 OP", "\(name)", "\(target)", "\(overPowerNumber(pointsToNext))")
    }
}
