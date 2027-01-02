import Shared
import SwiftUI

struct RatingValue: View {
    @Environment(\.colorScheme) private var scheme
    let game: Game
    let value: Double
    let size: CGFloat
    var single = false
    var gain: Double? = nil
    var colorRating: Double? = nil
    var fractionDigits: Int? = nil

    private var label: String {
        if let gain {
            if game == .maimai { return "+\(Int(gain))" }
            let digits = game == .ongeki ? 3...5 : (gain < 0.01 ? 2...5 : 2...2)
            return "+" + gain.formatted(.number.precision(.fractionLength(digits)))
        }
        let digits = fractionDigits ?? (game == .maimai ? 0 : game == .ongeki ? 3 : 2)
        return value.formatted(.number.grouping(.never).precision(.fractionLength(digits)))
    }

    var body: some View {
        let tintValue = colorRating ?? value
        let palette = game == .maimai
            ? RatingBadgeColors.shared.maimai(rating: Int32(single ? value * 50 : value), dimOnLightSurface: scheme == .light)
            : game == .ongeki ? RatingBadgeColors.shared.ongeki(rating: tintValue, darkTheme: scheme == .dark)
            : RatingBadgeColors.shared.chunithm(rating: value, darkTheme: scheme == .dark)
        let colors = palette.colors.map { number in
            let rgb = number.intValue
            return Color(red: Double((rgb >> 16) & 255) / 255, green: Double((rgb >> 8) & 255) / 255, blue: Double(rgb & 255) / 255)
        }
        let glow = game == .ongeki && tintValue >= 20
        Text(label)
            .font(.system(size: size, weight: .black, design: .rounded))
            .foregroundStyle(LinearGradient(colors: colors, startPoint: palette.vertical ? .top : .topLeading,
                                             endPoint: palette.vertical ? .bottom : .bottomTrailing))
            .shadow(color: glow ? Color.cyan.opacity(0.55) : .clear, radius: size * 0.13)
            .shadow(color: glow ? Color.pink.opacity(0.38) : .clear, radius: size * 0.08)
    }
}
