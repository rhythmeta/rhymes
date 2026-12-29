import SwiftUI
import Shared

struct PlayerCard: View {
    enum Accessory { case disclosure, current, switchProfile, none }

    let profile: Profile
    let rating: Double?
    var action: (() -> Void)?
    var accessory: Accessory = .disclosure
    var switchAction: (() -> Void)?
    var isHeldByDrag = false
    var expansion: CGFloat = 1
    var shadowOpacity = 0.02

    var body: some View {
        Group {
            if let action {
                Button(action: action) { contents }
                    .buttonStyle(HomeProfileCardPressStyle(isHeldByDrag: isHeldByDrag))
            } else {
                contents
            }
        }
        .overlay(alignment: .trailing) {
            if let switchAction {
                Button(action: switchAction) {
                    GameMark(game: profile.game)
                        .frame(width: 44, height: 44).contentShape(.rect)
                }
                .buttonStyle(.plain).padding(.trailing, 16)
                .accessibilityLabel(profile.game.label + "，切换档案")
            }
        }
    }

    private var contents: some View {
        CardContents(profile: profile, rating: rating, accessory: switchAction == nil ? accessory : .switchProfile,
                     expansion: expansion, shadowOpacity: shadowOpacity, reservesButton: switchAction != nil)
    }
}

@Animatable
private struct CardContents: View {
    @AnimatableIgnored let profile: Profile
    @AnimatableIgnored let rating: Double?
    @AnimatableIgnored let accessory: PlayerCard.Accessory
    var expansion: CGFloat
    var shadowOpacity: Double
    @AnimatableIgnored let reservesButton: Bool
    @AnimatableIgnored @Environment(\.isProfileCardPressed) private var pressed

    var body: some View {
        let inset = 12 + 4 * expansion
        HStack(spacing: inset) {
            Avatar(game: profile.game, file: profile.avatarFile, size: 40 + 20 * expansion)
                .overlay(alignment: .bottomTrailing) {
                    if let rating { RatingPill(game: profile.game, value: rating).offset(x: 4, y: 4) }
                }
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 6) {
                    Text(profile.name).font(.headline).lineLimit(1)
                    Text(profile.server.label).font(.caption2.bold()).fixedSize()
                        .padding(.horizontal, 6).padding(.vertical, 3)
                        .foregroundStyle(profile.server.color)
                        .background(profile.server.color.opacity(0.14), in: .capsule)
                }
                if !profile.title.isEmpty || accessory != .none {
                    Text(profile.title.isEmpty ? "点击编辑" : profile.title)
                        .font(.footnote).foregroundStyle(.secondary).lineLimit(1).padding(.top, 4)
                        .opacity(profile.title.isEmpty ? expansion : 1)
                }
            }.frame(maxWidth: .infinity, alignment: .leading)
            GameMark(game: profile.game)
                .accessibilityLabel(accessory == .current ? profile.game.label + "，当前档案" : profile.game.label)
                .opacity(reservesButton ? 0 : 1)
                .accessibilityHidden(reservesButton)
                .frame(width: 44, height: 44)
        }
        .padding(inset)
        .background {
            RoundedRectangle(cornerRadius: 28)
                .fill(Color(.secondarySystemGroupedBackground))
                .shadow(color: .black.opacity(shadowOpacity), radius: 8, y: 4)
                .overlay { RoundedRectangle(cornerRadius: 28).fill(.primary.opacity(pressed ? 0.08 : 0)) }
        }
        .overlay { RoundedRectangle(cornerRadius: 28).strokeBorder(.primary.opacity(0.05)) }
        .contentShape(.rect(cornerRadius: 28))
    }
}

private struct GameMark: View {
    let game: Game

    var body: some View {
        Image(game == .maimai ? "MaiMark" : "ChuniMark")
            .resizable().scaledToFit().frame(width: 32, height: 32)
            .foregroundStyle(.tint).accessibilityLabel(game.label)
    }
}

private struct RatingPill: View {
    @Environment(\.colorScheme) private var scheme
    let game: Game
    let value: Double

    var body: some View {
        let palette = game == .maimai
            ? RatingBadgeColors.shared.maimai(rating: Int32(value), dimOnLightSurface: scheme == .light)
            : RatingBadgeColors.shared.chunithm(rating: value, darkTheme: scheme == .dark)
        let colors = palette.colors.map { number in
            let rgb = number.intValue
            return Color(red: Double((rgb >> 16) & 255) / 255, green: Double((rgb >> 8) & 255) / 255, blue: Double(rgb & 255) / 255)
        }
        Text(value, format: .number.grouping(.never).precision(.fractionLength(game == .maimai ? 0 : 2)))
            .font(.system(size: 11, weight: .black, design: .rounded))
            .foregroundStyle(LinearGradient(colors: colors, startPoint: palette.vertical ? .top : .topLeading,
                                             endPoint: palette.vertical ? .bottom : .bottomTrailing))
            .fixedSize().padding(.horizontal, 6).padding(.vertical, 2)
            .background(scheme == .light ? Color.white : .black, in: .capsule)
            .overlay { Capsule().strokeBorder(.primary.opacity(0.16)) }
    }
}
