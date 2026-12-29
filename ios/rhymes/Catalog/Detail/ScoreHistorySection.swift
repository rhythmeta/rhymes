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
    private enum ScoreHistorySort { case time, score }
    @State private var sort: ScoreHistorySort = .time
    @State private var page = 1
    private let pageSize = 5

    var body: some View {
        let records = history.sorted { sort == .time ? $0.playedAt > $1.playedAt : $0.numericValue > $1.numericValue }
        let bestID = records.max { $0.numericValue < $1.numericValue }?.id
        let totalPages = max(1, (records.count + pageSize - 1) / pageSize)
        let validPage = min(page, totalPages)
        let visible = Array(records.dropFirst((validPage - 1) * pageSize).prefix(pageSize))
        VStack(spacing: 0) {
            HStack {
                Button(action: toggle) {
                    Text("历史成绩").font(.subheadline.bold()).foregroundStyle(.primary)
                        .frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect)
                }.accessibilityValue(expanded ? "已展开" : "已收起")
                ChartOption(title: "song.detail.sort.time", selected: sort == .time, tint: tint) {
                    sort = .time
                    page = 1
                }
                ChartOption(title: sheet.context.profile.game == .maimai ? "song.detail.sort.rate" : "分数",
                            selected: sort == .score, tint: tint) {
                    sort = .score
                    page = 1
                }
                Button(action: toggle) {
                    Label(expanded ? "收起历史成绩" : "展开历史成绩", systemImage: "chevron.right")
                        .labelStyle(.iconOnly).font(.caption.bold()).foregroundStyle(.secondary.opacity(0.4))
                        .rotationEffect(.degrees(expanded ? 90 : 0))
                }
            }.buttonStyle(.plain).padding(.horizontal, 20).padding(.bottom, expanded ? 8 : 0)
            if expanded {
                VStack(spacing: 0) {
                    ForEach(Array(visible.enumerated()), id: \.element.id) { index, record in
                        ScoreHistoryRow(sheet: sheet, record: record, isBest: record.id == bestID, alternate: index.isMultiple(of: 2), tint: tint) { deleting = record }
                    }
                    if totalPages > 1 {
                        HStack(spacing: 12) {
                            Button("上一页", systemImage: "chevron.left") { page = validPage - 1 }
                                .labelStyle(.iconOnly).padding(8).disabled(validPage <= 1)
                            Menu {
                                Picker("\(validPage) / \(totalPages)", selection: $page) {
                                    ForEach(1...totalPages, id: \.self) { number in Text("\(number)").tag(number) }
                                }
                            } label: {
                                Text("\(validPage) / \(totalPages)").font(.caption.monospaced().bold()).foregroundStyle(.primary)
                                    .padding(.horizontal, 16).padding(.vertical, 6).background(.primary.opacity(0.05), in: .capsule)
                            }
                            Button("下一页", systemImage: "chevron.right") { page = validPage + 1 }
                                .labelStyle(.iconOnly).padding(8).disabled(validPage >= totalPages)
                        }.font(.subheadline.bold()).foregroundStyle(tint).buttonStyle(.plain).padding(.vertical, 12)
                    }
                }.transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .onChange(of: totalPages) { page = min(page, totalPages) }
        .confirmationDialog("确定删除这条历史成绩吗？", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible) {
            if let deleting {
                Button("删除", role: .destructive) { sheet.remove(deleting, store: store); self.deleting = nil }
            }
        }
    }

    private func toggle() {
        withAnimation(reduceMotion ? nil : .spring(duration: 0.35, bounce: 0.2)) { expanded.toggle() }
    }
}
