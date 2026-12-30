import Shared
import SwiftUI

struct OverPowerLevelView: View {
    let player: Profile
    let catalog: InstalledCatalog
    let level: String
    let hot: Bool
    let report: OverPowerReport
    @State private var order = OverPowerOrder(field: .name, ascending: true)

    var body: some View {
        List {
            let scope = hot ? report.hot : report.all
            if let group = scope.levels.first(where: { $0.level == level }) {
                Section {
                    LevelSummary(points: group.points, hot: hot, recorded: group.recordedCount, total: group.charts.count)
                }
                Section {
                    ForEach(order.charts(level: group), id: \.sheetKey) { chart in
                        OverPowerScoreRow(player: player, catalog: catalog, chart: chart, points: chart.points)
                    }
                }
            } else {
                Text("没有符合条件的谱面").foregroundStyle(.secondary)
            }
        }
        .pageTabList()
        .navigationTitle("Lv. " + level)
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                OverPowerSortMenu(order: $order)
            }
        }
    }
}

private struct LevelSummary: View {
    let points: OverPowerPoints
    let hot: Bool
    let recorded: Int32
    let total: Int
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
            : AnyLayout(HStackLayout(spacing: 12))
        return VStack(alignment: .leading, spacing: 14) {
            layout {
                Text(hot ? L10n.text("HOT · 新曲") : L10n.text("全曲"))
                    .font(.caption.weight(.semibold))
                    .padding(.horizontal, 10).padding(.vertical, 5)
                    .background(.quaternary, in: .capsule)
                Text(L10n.format("已记录谱面 @1 / @2", "\(recorded)", "\(total)")).font(.subheadline).foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: typeSize.isAccessibilitySize ? .leading : .trailing)
            }
            VStack(alignment: .leading, spacing: 8) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text(points.rateText).font(.largeTitle.bold()).minimumScaleFactor(0.65)
                    Text("OP 率").font(.subheadline).foregroundStyle(.secondary)
                }
                GeometryReader { proxy in
                    Capsule().fill(.quaternary).overlay(alignment: .leading) {
                        Capsule().fill(points.tierStyle)
                            .frame(width: proxy.size.width * min(1, max(0, points.percent / 100)))
                    }
                }.frame(height: 7)
            }.accessibilityElement(children: .combine)
            layout {
                metric(L10n.text("已获得 OP"), overPowerNumber(points.earned))
                metric(L10n.text("理论 OP"), overPowerNumber(points.maximum))
            }
            Divider()
            Label(points.nextGoal, systemImage: points.pointsToNext > 0 ? "target" : "checkmark.seal.fill")
                .font(.subheadline).foregroundStyle(.secondary)
        }
        .monospacedDigit()
        .padding(.vertical, 6)
    }

    private func metric(_ name: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(name).font(.caption).foregroundStyle(.secondary)
            Text(value).font(.headline).lineLimit(1).minimumScaleFactor(0.75)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}
