import Shared
import SwiftUI

struct SongRow: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let song: CatalogSong
    let catalog: InstalledCatalog
    let game: Game
    var plays: [Play] = []
    var gridSize: CGFloat?
    var scrollsText = false
    var selectedChart: CatalogChart?

    var body: some View {
        let charts = ChartPalette.shared.progressCharts(game: game, song: song)
        let title = song.displayTitle(game: game)
        let accent = ChartInk.chart((selectedChart ?? charts.first)?.level() ?? "", game: game, scheme: scheme)
        if let gridSize {
            Jacket(song: song, catalog: catalog, game: game, size: gridSize, radius: 0)
                .overlay(alignment: .bottomTrailing) {
                    dots(charts).padding(.horizontal, 4).padding(.vertical, 2)
                        .background(.ultraThickMaterial, in: .capsule)
                        .environment(\.colorScheme, .light).padding(4)
                }
                .overlay(alignment: .topLeading) { status.padding(4) }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(title + "，" + song.artist + (selectedChart.map { "，" + $0.level() } ?? ""))
        } else {
            HStack(spacing: 0) {
                accent.bar.frame(width: 4, height: 36)
                HStack(spacing: 14) {
                    Jacket(song: song, catalog: catalog, game: game, size: 52, radius: 12)
                        .overlay(alignment: .topLeading) { status }
                    VStack(alignment: .leading, spacing: 3) {
                        if scrollsText && !reduceMotion {
                            MarqueeText(text: title, font: .system(size: 15), fontWeight: .semibold)
                                .frame(height: 20)
                            MarqueeText(text: song.artist, font: .system(size: 12), color: .secondary)
                                .frame(height: 16)
                        } else {
                            Text(title).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                            Text(song.artist).font(.system(size: 12)).foregroundStyle(.secondary).lineLimit(1)
                        }
                    }.frame(maxWidth: .infinity, alignment: .leading)
                    VStack(alignment: .trailing, spacing: game == .maimai ? 4 : 6) {
                        if let version = song.version {
                            VersionBadge(version: version, text: catalog.versions.badge(game: game, version: version),
                                         game: game, types: Set(song.charts.map { $0.type.lowercased() }))
                        }
                        dots(charts)
                    }.layoutPriority(1)
                }.padding(.leading, 10).padding(.trailing, 14)
            }
            .padding(.vertical, 12)
            .background(.ultraThinMaterial, in: .rect(cornerRadius: 14))
            .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(accent.base.opacity(0.12)) }
            .contentShape(.rect)
        }
    }

    @ViewBuilder private var status: some View {
        if !song.playable {
            Image(systemName: "nosign").accessibilityLabel("当前服务器不可玩")
                .font(.caption2.bold()).padding(3).background(.regularMaterial, in: .capsule)
        }
    }

    private func dots(_ charts: [CatalogChart]) -> some View {
        HStack(spacing: gridSize == nil ? 3 : 2) {
            if gridSize != nil && charts.first?.level() == "宴" {
                Text("宴").font(.system(size: 9, weight: .black)).chartInk(.chart("宴", game: game, scheme: scheme))
            }
            ForEach(charts, id: \.self) { chart in
                ScoreProgressDotRing(rate: progress(chart), onCover: gridSize != nil)
                    .chartInk(.chart(chart.level(), game: game, scheme: scheme), surface: .dot)
            }
        }.accessibilityHidden(true)
    }

    private func progress(_ chart: CatalogChart) -> Double {
        plays.lazy.filter { !$0.historyOnly && $0.difficulty == chart.level() && $0.chartType == chart.scoreType(game: game) }
            .map { play -> Double in
                if let mai = play.result as? ResultValueMai { return mai.achievement }
                guard let points = (play.result as? ResultValueOngeki)?.score ?? (play.result as? ResultValueChuni)?.score else { return 0 }
                let score = Double(points)
                // Map the 975k–1M ring and 1M–1.01M center onto the shared dot.
                return score >= 1_000_000 ? 100 + (score - 1_000_000) / 10_000 : 97 + (score - 975_000) * 3 / 25_000
            }.max() ?? 0
    }
}

private struct VersionBadge: View {
    @Environment(\.colorScheme) private var scheme
    let version: String
    let text: String
    let game: Game
    let types: Set<String>

    var body: some View {
        let palette = ChuniVersionPalette.shared.forVersion(version: version)
        let dark = scheme == .dark
        let split = types.contains("dx") && !types.isDisjoint(with: ["std", "standard"])
        let utage = !split && types.contains { $0.contains("utage") }
        // Android's light UTAGE badge uses a 20% tint of its background for text.
        let maiText = utage && !dark ? color(0x331524) : Color.white
        Text(text).font(.system(size: 9, weight: .bold)).lineLimit(1)
            .padding(.horizontal, 5).padding(.vertical, 2)
            .foregroundStyle(game == .chunithm ? color(dark ? palette.darkForeground : palette.lightForeground) : maiText)
            .background {
                if game == .ongeki {
                    color(dark ? 0x91385F : 0xAC3263)
                } else if game == .chunithm {
                    color(dark ? palette.darkBackground : palette.lightBackground)
                } else if split {
                    LinearGradient(stops: [.init(color: .blue, location: 0.5), .init(color: .orange, location: 0.5)],
                                   startPoint: .init(x: 0, y: 0.75), endPoint: .init(x: 1, y: 0.25))
                } else if utage {
                    color(dark ? 0xD6549A : 0xFF69B4)
                } else {
                    types.contains("dx") ? Color.orange : .blue
                }
            }.clipShape(.rect(cornerRadius: 4))
    }

    private func color(_ value: Int64) -> Color {
        Color(red: Double(value >> 16 & 255) / 255, green: Double(value >> 8 & 255) / 255, blue: Double(value & 255) / 255)
    }
}
