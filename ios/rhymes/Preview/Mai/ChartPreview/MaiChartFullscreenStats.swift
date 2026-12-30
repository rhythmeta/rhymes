import Shared
import SwiftUI

struct MaiChartFullscreenStats: View {
    let scene: MaiChart
    let controller: PreviewPlayback
    let layout: MaiChartFullscreenLayout
    let showNoEx: Bool

    var body: some View {
        let position = controller.positionMs
        let counts = scene.progress.at(positionMs: position)
        let total = scene.progress.total
        let times = scene.prepared.breakNoExCompletionTimes
        let gutter = (layout.width - layout.side) / 2
        HStack {
            VStack(alignment: .leading) {
                Text(verbatim: "FiNALE Rate\n\(rate(counts.finale(total: total), precision: 2))")
                Text(verbatim: "DELUXE Rate\n\(rate(counts.deluxe(total: total), precision: 4))")
            }
            .font(.headline)
            .frame(width: max(0, gutter - layout.leading), alignment: .leading)
            Spacer(minLength: 0)
            Grid(alignment: .leading, verticalSpacing: 0) {
                row("TAP", MaiChartTimelineColors.tap.color, counts.tap, total.tap)
                row("HOLD", MaiChartTimelineColors.hold.color, counts.hold, total.hold)
                row("SLIDE", MaiChartTimelineColors.slide.color, counts.slide, total.slide)
                row("TOUCH", MaiChartTimelineColors.touch.color, counts.touch, total.touch)
                row("BREAK", MaiChartTimelineColors.breakNote.color, counts.breaks, total.breaks)
                if showNoEx {
                    row(String(localized: "chart.preview.hud.breakNoEx"), MaiChartTimelineColors.breakNote.color,
                        times.completed(at: position), times.count)
                }
                row("TOTAL", .white, counts.all, total.all)
            }
            .font(.body)
            .frame(width: max(0, gutter - layout.trailing), alignment: .trailing)
        }
        .bold()
        .monospacedDigit()
        .foregroundStyle(.white)
        .minimumScaleFactor(0.45)
        .lineLimit(2)
        .padding(.leading, layout.leading)
        .padding(.trailing, layout.trailing)
        .allowsHitTesting(false)
    }

    private func row(_ label: String, _ color: Color, _ count: some BinaryInteger, _ total: some BinaryInteger) -> some View {
        GridRow {
            Text(verbatim: label).foregroundStyle(color)
            Text(verbatim: "\(count) / \(total)")
        }
        .lineLimit(1)
        .accessibilityElement(children: .combine)
    }

    private func rate(_ value: Int64, precision: Int) -> String {
        guard value > 0 else { return "0%" }
        let digits = String(value)
        let padded = String(repeating: "0", count: max(0, precision + 1 - digits.count)) + digits
        return "\(padded.dropLast(precision)).\(padded.suffix(precision))%"
    }
}
