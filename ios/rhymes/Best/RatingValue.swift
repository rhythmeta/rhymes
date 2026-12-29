import Shared
import SwiftUI

struct RatingValue: View {
    @Environment(\.colorScheme) private var scheme
    let game: Game
    let value: Double
    let size: CGFloat
    var single = false
    var gain: Double? = nil

    private var label: String {
        if let gain {
            if game == .maimai { return "+\(Int(gain))" }
            let digits = gain < 0.01 ? 2...5 : 2...2
            return "+" + gain.formatted(.number.precision(.fractionLength(digits)))
        }
        return value.formatted(.number.grouping(.never).precision(.fractionLength(game == .maimai ? 0 : 2)))
    }

    var body: some View {
        let palette = game == .maimai
            ? RatingBadgeColors.shared.maimai(rating: Int32(single ? value * 50 : value), dimOnLightSurface: scheme == .light)
            : RatingBadgeColors.shared.chunithm(rating: value, darkTheme: scheme == .dark)
        let colors = palette.colors.map { number in
            let rgb = number.intValue
            return Color(red: Double((rgb >> 16) & 255) / 255, green: Double((rgb >> 8) & 255) / 255, blue: Double(rgb & 255) / 255)
        }
        Text(label)
            .font(.system(size: size, weight: .black, design: .rounded))
            .foregroundStyle(LinearGradient(colors: colors, startPoint: palette.vertical ? .top : .topLeading,
                                             endPoint: palette.vertical ? .bottom : .bottomTrailing))
    }
}
