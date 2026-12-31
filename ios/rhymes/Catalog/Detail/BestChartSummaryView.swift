import SwiftUI
import Shared

struct BestChartSummaryView: View {
    let sheet: DetailSheet
    let best: DetailRecord?

    var body: some View {
        let mai = sheet.context.profile.game == .maimai
        let op = sheet.context.profile.game != .chunithm || sheet.type.lowercased() == "we" ? nil : sheet.ratingLevel.map {
            ChartDetailsKt.overPower(constant: $0, score: best?.score ?? 0, combo: best?.fullCombo)
        }
        HStack {
            if let best {
                VStack(alignment: .leading, spacing: 3) {
                    Text("当前最佳").font(.system(size: 11, weight: .medium)).foregroundStyle(.secondary)
                    Text(best.displayValue).font(.system(size: 19, weight: .bold, design: .rounded))
                        .lineLimit(1).minimumScaleFactor(0.75)
                    BestScoreBadges(sheet: sheet, best: best)
                }
            } else {
                Text("暂无成绩").font(.system(size: 13)).foregroundStyle(.secondary)
            }
            Spacer(minLength: 6)
            if mai, let best, best.dxScore > 0 {
                SongDetailDXScore(dxScore: best.dxScore, maxDxScore: (sheet.total ?? 0) * 3)
            } else if let platinum = best?.ongeki?.platinum {
                SongDetailDXScore(dxScore: platinum.intValue, maxDxScore: (sheet.total ?? 0) * 2, platinum: true)
            } else if let op {
                Text(opNumber(op.earned) + " / " + opNumber(op.maximum) + " OP")
                    .font(.subheadline.monospacedDigit()).multilineTextAlignment(.trailing)
            }
        }.padding(.horizontal, 16)
    }
}
