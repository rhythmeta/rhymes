import Shared
import SwiftUI

struct ConstantGroup: View {
    let section: ConstantSection
    let index: Int
    let player: Profile
    let catalog: InstalledCatalog
    let scores: Bool
    @Environment(\.colorScheme) private var scheme

    private var tint: Color {
        switch section.tick % 10 {
        case 0, 5: Color(hex: "D34A63")
        case 1, 6: Color(hex: "4D78FF")
        case 2, 7: Color(hex: "3F9B74")
        case 3, 8: Color(hex: "B45BFF")
        default: Color(hex: index.isMultiple(of: 2) ? "C84A7B" : "5489FF")
        }
    }

    var body: some View {
        let charts = section.charts
        VStack(spacing: 8) {
            HStack {
                Text(section.label).font(.title3.bold()).foregroundStyle(tint)
                Spacer()
                Text(L10n.format("@1 张谱面", "\(charts.count)")).font(.footnote).foregroundStyle(.secondary)
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 5), spacing: 8) {
                ForEach(charts, id: \.self) { entry in
                    SongDetailLink(player: player, song: entry.song, catalog: catalog,
                                   preferredType: entry.chart.scoreType(game: player.game)) {
                        tile(entry)
                    }
                }
            }
            .padding(10)
            .background(index.isMultiple(of: 2) ? Color.clear : tint.opacity(0.05))
            .background(Color(.secondarySystemGroupedBackground))
            .clipShape(.rect(cornerRadius: 16))
        }.padding(.top, 16)
    }

    private func tile(_ entry: ConstantEntry) -> some View {
        let level = entry.chart.level()
        let ink = ChartInk.chart(level, game: player.game, scheme: scheme)
        let best = scores ? entry.best : nil
        let rank = best.map { ChartDetailsKt.rank($0.result).name }
        let shape = RoundedRectangle(cornerRadius: 9)
        return Color.clear.aspectRatio(1, contentMode: .fit)
            .overlay {
                GeometryReader { proxy in
                    if entry.song.imageName != nil {
                        Jacket(song: entry.song, catalog: catalog, game: player.game, size: proxy.size.width, radius: 9)
                            .id(entry.song.id)
                    } else {
                        Text(entry.title).font(.caption2).lineLimit(2).padding(4)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    }
                }
            }
            .overlay(alignment: .topLeading) { badge(entry.marker ?? (level == "LUN" ? level : nil), ink.base) }
            .overlay(alignment: .topTrailing) {
                if let sync = best?.sync {
                    badge(L10n.gameLabel(sync), scoreRankColor(["金 FC", "FDX", "FDX+"].contains(sync) ? "S" : sync == "彩 FC" ? "AAA" : "AA"))
                }
            }
            .overlay(alignment: .bottomLeading) {
                if let combo = best?.combo { badge(combo, scoreRankColor(combo.hasPrefix("FC") ? "A" : "S")) }
            }
            .overlay(alignment: .bottomTrailing) {
                if let rank { badge(rank, scoreRankColor(rank)) }
            }
            .clipShape(shape)
            .overlay { ink.mask { shape.strokeBorder(lineWidth: 1.5) }.allowsHitTesting(false) }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel([entry.title, level, entry.marker, rank, best?.combo, best?.sync].compactMap { $0 }.joined(separator: "，"))
    }

    @ViewBuilder private func badge(_ value: String?, _ color: Color) -> some View {
        if let value, !value.isEmpty {
            Text(value).font(.system(size: 9, weight: .heavy, design: .rounded))
                .lineLimit(1).minimumScaleFactor(0.6).foregroundStyle(color)
                .padding(.horizontal, 3).padding(.vertical, 2)
                .background(.black.opacity(0.82), in: .rect(cornerRadius: 5)).padding(1.5)
        }
    }
}
