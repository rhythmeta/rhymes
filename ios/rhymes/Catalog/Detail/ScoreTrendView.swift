import Charts
import Shared
import SwiftUI

struct ScoreTrendView: View {
    let sheet: DetailSheet
    let history: [DetailRecord]

    var body: some View {
        let points = ScoreTrend.shared.points(history: history.map(\.raw), constant: sheet.internalLevelValue ?? 0)
        if !points.isEmpty { TrendChart(points: points, sheet: sheet) }
    }
}

private struct TrendChart: View {
    let points: [ScoreTrendPoint]
    let sheet: DetailSheet
    @State private var selection: Int?
    private var game: Game { sheet.context.profile.game }
    private var primary: Color { game == .maimai ? .cyan : .mint }
    private var secondary: Color { game == .chunithm ? .purple : .orange }
    private var extraTitle: LocalizedStringKey { game == .maimai ? "DX 分数" : game == .ongeki ? "白金分" : "OP" }

    private func label(_ value: Double, extra: Bool = false) -> String {
        if game == .maimai && !extra { return String(format: "%.4f%%", value) }
        if game == .chunithm && extra { return String(format: "%.3f", value) }
        return Int(value.rounded()).formatted()
    }

    private func date(_ play: Play, short: Bool) -> String {
        if play.bestOnly || play.playedAt <= 0 { return short ? "—" : L10n.text("未知时间") }
        let date = Date(timeIntervalSince1970: Double(play.playedAt) / 1000)
        return short ? date.formatted(.dateTime.month(.defaultDigits).day()) :
            date.formatted(date: .numeric, time: .shortened)
    }

    private func metric(_ title: LocalizedStringKey, _ color: Color, _ value: String) -> some View {
        HStack(spacing: 4) {
            Circle().fill(color).frame(width: 8, height: 8)
            Text(title)
            Text(value).bold().monospacedDigit()
        }
    }

    var body: some View {
        let index = min(max(0, selection ?? points.count - 1), points.count - 1)
        let point = points[index]
        let values = points.map(\.value)
        let low = values.min() ?? 0
        let high = values.max() ?? 0
        let pad = max((high - low) * 0.05, game == .maimai ? 0.0001 : 1)
        let domain = (low - pad)...(high + pad)
        let extra = points.compactMap { $0.secondary?.doubleValue }
        let ticks = min(5, points.count)
        let labels = (0..<ticks).map { $0 * (points.count - 1) / max(1, ticks - 1) }
        VStack(spacing: 8) {
            HStack {
                metric(game == .maimai ? "达成率" : "分数", primary, label(point.value))
                Spacer(minLength: 4)
                if !extra.isEmpty {
                    metric(extraTitle, secondary, point.secondary.map { label($0.doubleValue, extra: true) } ?? "—")
                }
            }.lineLimit(1).minimumScaleFactor(0.75)
            Chart {
                ForEach(points.indices, id: \.self) { i in
                    let item = points[i]
                    LineMark(x: .value("Index", i), y: .value("Score", item.value), series: .value("Series", "score"))
                        .foregroundStyle(primary)
                        .accessibilityLabel(date(item.play, short: false))
                        .accessibilityValue(label(item.value))
                    if points.count <= 32 || i == index {
                        PointMark(x: .value("Index", i), y: .value("Score", item.value))
                            .foregroundStyle(primary).symbolSize(i == index ? 54 : 18)
                    }
                    if let pos = item.secondaryPosition, let raw = item.secondary {
                        let y = domain.lowerBound + pos.doubleValue * (domain.upperBound - domain.lowerBound)
                        LineMark(x: .value("Index", i), y: .value(extraTitle, y), series: .value("Series", "extra-\(item.segment)"))
                            .foregroundStyle(secondary)
                            .accessibilityLabel(date(item.play, short: false))
                            .accessibilityValue(label(raw.doubleValue, extra: true))
                        PointMark(x: .value("Index", i), y: .value(extraTitle, y))
                            .symbol(.diamond).foregroundStyle(secondary).symbolSize(i == index ? 44 : 12)
                            .accessibilityHidden(true)
                    }
                }
                if selection != nil {
                    RuleMark(x: .value("Index", index)).foregroundStyle(.secondary.opacity(0.4))
                }
            }
            .chartXScale(domain: points.count == 1 ? -1...1 : 0...(points.count - 1))
            .chartYScale(domain: domain)
            .chartXAxis {
                AxisMarks(values: labels) { tick in
                    if let i = tick.as(Int.self) {
                        AxisValueLabel { Text(date(points[i].play, short: true)) }
                    }
                }
            }
            .chartYAxis {
                AxisMarks(position: .leading, values: .automatic(desiredCount: 3)) { tick in
                    AxisGridLine()
                    if let v = tick.as(Double.self) {
                        AxisValueLabel { Text(label(v)).foregroundStyle(primary) }
                    }
                }
                if let minExtra = extra.min(), let maxExtra = extra.max() {
                    let levels = minExtra == maxExtra ? [0.5] : [0.1, 0.9]
                    let span = domain.upperBound - domain.lowerBound
                    AxisMarks(position: .trailing, values: levels.map { domain.lowerBound + $0 * span }) { tick in
                        AxisValueLabel {
                            Text(label(tick.index == 0 ? minExtra : maxExtra, extra: true)).foregroundStyle(secondary)
                        }
                    }
                }
            }
            .chartXSelection(value: $selection)
            .frame(height: 170)
            HStack {
                Text(date(point.play, short: false)).foregroundStyle(.secondary)
                Spacer(minLength: 4)
                BestScoreBadges(sheet: sheet, best: DetailRecord(raw: point.play, rank: sheet.context.rank(play: point.play)))
            }
        }.font(.caption)
    }
}
