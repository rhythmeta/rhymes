import Shared
import SwiftUI

struct DanTrackRow: View {
    let track: DanTrack
    let entry: IosDanEntry
    let catalog: InstalledCatalog
    let game: Game
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var ink: ChartInk {
        if entry.pool != nil || entry.difficulty.isEmpty { return ChartInk(level: "", base: .accentColor) }
        return ChartInk.chart(entry.difficulty, game: game, scheme: scheme, detail: true)
    }

    var body: some View {
        let song = entry.match?.song
        let title = entry.pool?.poolTitle() ?? track.displayTitle ?? track.title
        let choices = entry.pool != nil || entry.match?.variants.isEmpty == false
        HStack(spacing: 9) {
            ink.bar.frame(width: 4, height: 44)
            if let song {
                Jacket(song: song, catalog: catalog, game: game, size: 50, radius: 12)
            } else {
                Image(systemName: entry.pool == nil ? "music.note" : "shuffle")
                    .foregroundStyle(ink.base).frame(width: 50, height: 50)
                    .background(ink.base.opacity(0.09), in: .rect(cornerRadius: 12))
            }
            VStack(alignment: .leading, spacing: 5) {
                if reduceMotion {
                    Text(title).font(.subheadline.bold())
                } else {
                    MarqueeText(text: title, font: .system(size: 15), fontWeight: .bold).frame(height: 21)
                }
                if let pool = entry.pool {
                    Text(pool.poolSummary()).font(.caption).foregroundStyle(ink.base)
                } else {
                    chart
                    if let note = track.description_, !note.isEmpty {
                        Text(note).font(.caption2.bold()).foregroundStyle(.secondary)
                    }
                }
            }.frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 5) {
                if !choices {
                    if let score = entry.score {
                        Text(score.scoreText).font(.caption2.bold().monospacedDigit())
                            .padding(.horizontal, 7).padding(.vertical, 4)
                            .background(ink.base.opacity(0.13), in: .capsule)
                    } else {
                        Text(song == nil ? L10n.text("曲目缺失") : L10n.text("暂无成绩")).font(.caption2).foregroundStyle(.secondary)
                    }
                }
                if choices || song != nil {
                    Image(systemName: "chevron.right").font(.caption.bold()).foregroundStyle(.tertiary)
                }
            }.fixedSize()
        }
        .padding(10).frame(minHeight: 76)
        .background(Color(.tertiarySystemGroupedBackground), in: .rect(cornerRadius: 15))
        .overlay { RoundedRectangle(cornerRadius: 15).strokeBorder(ink.base.opacity(0.12)) }
        .contentShape(.rect).accessibilityElement(children: .combine)
    }

    private var chart: some View {
        let level = track.type == nil ? track.level : entry.match?.level
        return HStack(spacing: 4) {
            if let type = track.type, !type.isEmpty {
                let dx = type.lowercased() == "dx"
                ScoreTintBadge(text: dx ? "DX" : "STD", tint: dx ? .orange : .blue, font: .caption2.bold())
            }
            Text(track.isWorldsEnd ? track.level : track.difficulty.uppercased())
                .font(.caption.bold()).chartInk(ink)
            if !track.isWorldsEnd, let level, !level.isEmpty {
                Text("Lv." + level + (track.constant.map { " (\($0.doubleValue))" } ?? ""))
                    .font(.caption).foregroundStyle(.secondary)
            }
        }.lineLimit(1).minimumScaleFactor(0.7)
    }
}
