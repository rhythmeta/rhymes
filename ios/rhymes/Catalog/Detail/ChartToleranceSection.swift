import Shared
import SwiftUI

struct ChartToleranceSection: View {
    let notes: NoteCounts
    let game: Game
    let tint: AnyShapeStyle
    @State private var target = ChartDetailsKt.chartRanks[0]

    var body: some View {
        let mai = game == .maimai
        VStack(spacing: 12) {
            HStack {
                Text("容错计算器").font(.system(size: 12, weight: .bold))
                Spacer()
                if mai {
                    Text("song.detail.calculator.hint").font(.system(size: 10, weight: .medium)).foregroundStyle(tint)
                }
            }.padding(.horizontal, 20)
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(ChartDetailsKt.chartRanks, id: \.name) { rank in
                        Button { target = rank } label: {
                            Text(rank.name).font(.system(size: 10, weight: .bold))
                                .padding(.horizontal, 12).padding(.vertical, 8)
                                .background(target.name == rank.name ? tint : AnyShapeStyle(.primary.opacity(0.05)), in: .capsule)
                                .foregroundStyle(target.name == rank.name ? .white : .primary)
                        }.buttonStyle(.plain).accessibilityAddTraits(target.name == rank.name ? .isSelected : [])
                    }
                }.padding(.horizontal, 20)
            }.scrollIndicators(.hidden)
            let limits = notes.tolerance(game: game, rank: target)
            if limits.count == 3 {
                HStack(spacing: 8) {
                    ToleranceResultView(title: mai ? "GREAT" : "JUSTICE", value: limits[0].intValue, color: mai ? .pink : .orange)
                    ToleranceResultView(title: mai ? "GOOD" : "ATTACK", value: limits[1].intValue, color: .green)
                    ToleranceResultView(title: "MISS", value: limits[2].intValue, color: .gray)
                }.padding(.horizontal, 20)
            }
            if !mai {
                Text("各项独立计算，其余音符均为 JUSTICE CRITICAL，不可相加。")
                    .font(.system(size: 10)).foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 20)
            }
        }
    }
}
