import Shared
import SwiftUI

struct PlateLevelSection: View {
    let player: Profile
    let catalog: InstalledCatalog
    let level: IosPlateLevel
    let goal: PlateGoal
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityDifferentiateWithoutColor) private var differentiate
    private var mai: Bool { player.game == .maimai }

    var body: some View {
        VStack(spacing: 10) {
            HStack {
                Text("Lv. " + level.level).font(.headline)
                Spacer()
                Text(L10n.format("@1 / @2 已完成", "\(level.completed)", "\(level.total)"))
                    .font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
            }
            ProgressView(value: Double(level.completed), total: Double(level.total)).tint(goal.accent)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 5), spacing: 8) {
                ForEach(level.charts, id: \.self) { entry in
                    SongDetailLink(player: player, song: entry.song, catalog: catalog,
                                   preferredType: entry.chart.scoreType(game: player.game)) {
                        tile(entry)
                    }
                }
            }
        }
    }

    private func tile(_ entry: PlateChart) -> some View {
        let title = entry.song.displayTitle(game: player.game)
        let marker = goal.marker(play: entry.best)
        let badge = entry.badge(goal: goal)
        let radius: CGFloat = mai ? 10 : 9
        let shape = RoundedRectangle(cornerRadius: radius)
        let accent = goal.accent
        let outline = mai ? (marker == nil ? Color.primary.opacity(0.08) : accent.opacity(0.75)) : accent
        return Color(.secondarySystemGroupedBackground).aspectRatio(1, contentMode: .fit)
            .overlay {
                if entry.song.imageName == nil {
                    Text(title).font(.caption2).lineLimit(2).padding(4)
                } else {
                    GeometryReader { proxy in
                        Jacket(song: entry.song, catalog: catalog, game: player.game, size: proxy.size.width, radius: radius)
                            .saturation(marker == nil ? 0.08 : 1)
                            .opacity(marker == nil ? (mai ? 0.62 : 0.55) : (mai ? 0.92 : 1))
                    }
                }
            }
            .overlay(alignment: .topLeading) {
                Circle().fill(ChartInk.chart(entry.difficulty, game: player.game, scheme: .light).base)
                    .frame(width: 8, height: 8).overlay { Circle().strokeBorder(.white, lineWidth: 1) }.padding(5)
            }
            .overlay {
                if marker == nil && differentiate {
                    Image(systemName: "circle.dashed").foregroundStyle(.white).shadow(radius: 3)
                }
            }
            .overlay(alignment: .bottom) {
                if marker != nil {
                    LinearGradient(colors: [.clear, accent.opacity(0.78)], startPoint: .top, endPoint: .bottom)
                        .frame(maxWidth: .infinity).frame(height: 24)
                }
            }
            .overlay(alignment: .bottomTrailing) {
                if let marker = badge {
                    let color = markerColor(marker)
                    Text(L10n.gameLabel(marker)).font(.system(size: 7, weight: mai ? .bold : .black))
                        .lineLimit(1).fixedSize()
                        .foregroundStyle(color).brightness(scheme == .light ? -0.28 : 0)
                        .frame(height: 9)
                        .padding(.leading, 4).padding(.trailing, 5).padding(.vertical, 2)
                        .background(color.opacity(0.13)).background(Color(.secondarySystemGroupedBackground))
                        .clipShape(.rect(topLeadingRadius: 5, bottomTrailingRadius: radius))
                }
            }
            .clipShape(shape)
            .overlay { shape.strokeBorder(outline, lineWidth: marker != nil ? 2 : mai ? 1 : 0) }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel([title, PlateSelection.label(entry.difficulty), badge.map(L10n.gameLabel) ?? L10n.text("未完成")].joined(separator: "，"))
    }

    private func markerColor(_ marker: String) -> Color {
        if mai {
            if marker.hasPrefix("FC") { return Color(hex: "33BF33") }
            if marker.hasPrefix("AP") || marker.hasPrefix("FDX") { return Color(hex: "FF9900") }
            return Color(hex: "FFD900")
        }
        switch marker {
        case "ABFB": return goal.accent
        case "FB": return Color(hex: "369BBC")
        case "彩 FC": return Color(hex: "B47BE1")
        case "铂 FC": return Color(hex: "B7C4D6")
        case "金 FC": return Color(hex: "D4A72C")
        default: return Color(hex: marker.hasPrefix("SSS") || marker.hasPrefix("AJ") ? "E2B93B" : "FF8F00")
        }
    }
}
