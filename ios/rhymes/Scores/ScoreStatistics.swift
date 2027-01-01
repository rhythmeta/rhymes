import Shared
import SwiftUI

struct ScoreStatistics: View {
    let game: Game
    let results: IosScoreResults
    @Binding var tab: Int

    private let palette = ["AE6700", "BE456F", "8B59CC", "397AC6", "008A87", "529742", "AF764B", "78818E"]

    var body: some View {
        let tabs = ScoreDimension.tabs(game)
        let buckets = results.buckets(dimension: tabs[tab])
        let total = buckets.reduce(0) { $0 + Int($1.count) }
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: PageTabLayout.spacing) {
                Picker("成绩统计", selection: $tab) {
                    ForEach(tabs.indices, id: \.self) { i in
                        Text(tabs[i].title(game)).tag(i)
                    }
                }.pickerStyle(.segmented)
                Text(L10n.format("共 @1 条", "\(total)")).font(.subheadline).foregroundStyle(.secondary)
            }
            bar(buckets, total: total)
            HStack(alignment: .top, spacing: 2) {
                ForEach(buckets.indices, id: \.self) { i in
                    VStack(spacing: 4) {
                        Circle().fill(color(i, buckets.count)).frame(width: 7, height: 7)
                        if game == .ongeki && buckets[i].label == "🌈5★" {
                            PlatinumStars(level: 6).font(.caption)
                        } else {
                            Text(L10n.gameLabel(buckets[i].label)).font(.caption).foregroundStyle(.secondary)
                        }
                        Text("\(buckets[i].count)").font(.body.bold().monospacedDigit())
                    }
                    .lineLimit(1).minimumScaleFactor(0.5)
                    .frame(maxWidth: .infinity)
                    .accessibilityElement(children: .combine)
                }
            }
        }
        .padding([.horizontal, .bottom], 14)
        .padding(.top, PageTabLayout.spacing)
    }

    private func color(_ i: Int, _ count: Int) -> Color {
        Color(hex: palette[i == count - 1 ? palette.count - 1 : i])
    }

    private func bar(_ buckets: [IosScoreBucket], total: Int) -> some View {
        let visible = buckets.indices.filter { buckets[$0].count > 0 }
        let weights = buckets.map { max(Double($0.count), Double(total) * 0.012) }
        let sum = visible.reduce(0.0) { $0 + weights[$1] }
        return GeometryReader { proxy in
            let width = max(0, proxy.size.width - CGFloat(visible.count - 1) * 2)
            HStack(spacing: 2) {
                ForEach(visible, id: \.self) { i in
                    color(i, buckets.count).frame(width: width * weights[i] / sum)
                }
            }
        }.frame(height: 10).background(.quaternary).clipShape(.capsule).accessibilityHidden(true)
    }
}
