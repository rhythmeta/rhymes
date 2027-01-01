import Shared
import SwiftUI

struct ScoreHistorySection: View {
    @Environment(AppStore.self) private var store
    let sheet: DetailSheet
    let history: [DetailRecord]
    let tint: AnyShapeStyle
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var deleting: DetailRecord?
    @State private var expanded = false
    private enum ScoreHistoryView: Int { case time, score, chart }
    @AppStorage("scoreHistory.view") private var mode: ScoreHistoryView = .time
    @State private var page = 1
    private var pageSize: Int { sheet.context.profile.game == .ongeki ? 10 : 5 }

    var body: some View {
        let deleteTitle: LocalizedStringKey = deleting?.raw.bestOnly == true ? "确定删除这条成绩快照吗？" : "确定删除这条历史成绩吗？"
        let records = mode == .score ? history.sorted { $0.numericValue > $1.numericValue } : history
        let totalPages = max(1, (records.count + pageSize - 1) / pageSize)
        let validPage = min(page, totalPages)
        let visible = Array(records.dropFirst((validPage - 1) * pageSize).prefix(pageSize))
        VStack(spacing: 0) {
            HStack {
                Button(action: toggle) {
                    Text("历史成绩").font(.subheadline.bold()).foregroundStyle(.primary)
                        .frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect)
                }.accessibilityValue(expanded ? L10n.text("已展开") : L10n.text("已收起"))
                ChartOption(title: "song.detail.sort.time", selected: mode == .time, tint: tint) {
                    mode = .time
                    page = 1
                    expanded = true
                }
                ChartOption(title: sheet.context.profile.game == .maimai ? "song.detail.sort.rate" : "分数",
                            selected: mode == .score, tint: tint) {
                    mode = .score
                    page = 1
                    expanded = true
                }
                ChartOption(title: "song.detail.history.chart", selected: mode == .chart, tint: tint) {
                    mode = .chart
                    expanded = true
                }
                Button(action: toggle) {
                    Label(expanded ? L10n.text("收起历史成绩") : L10n.text("展开历史成绩"), systemImage: "chevron.right")
                        .labelStyle(.iconOnly).font(.caption.bold()).foregroundStyle(.secondary.opacity(0.4))
                        .rotationEffect(.degrees(expanded ? 90 : 0))
                }
            }.buttonStyle(.plain).padding(.horizontal, 20).padding(.bottom, expanded ? 8 : 0)
            if expanded && mode == .chart {
                ScoreTrendView(sheet: sheet, history: history)
                    .padding(.horizontal, 20)
            } else if expanded {
                VStack(spacing: 0) {
                    ForEach(Array(visible.enumerated()), id: \.element.id) { index, record in
                        ScoreHistoryRow(sheet: sheet, record: record, alternate: index.isMultiple(of: 2), tint: tint) { deleting = record }
                    }
                    if totalPages > 1 {
                        PageControls(page: $page, totalPages: totalPages)
                            .foregroundStyle(tint).padding(.vertical, 4)
                    }
                }.transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .onChange(of: mode) { page = 1 }
        .onChange(of: totalPages) { page = min(page, totalPages) }
        .confirmationDialog(deleteTitle, isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible) {
            if let deleting {
                Button("删除", role: .destructive) { sheet.remove(deleting, store: store); self.deleting = nil }
            }
        }
    }

    private func toggle() {
        withAnimation(reduceMotion ? nil : .spring(duration: 0.35, bounce: 0.2)) { expanded.toggle() }
    }
}
