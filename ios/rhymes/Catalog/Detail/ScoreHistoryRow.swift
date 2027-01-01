import Shared
import SwiftUI

struct ScoreHistoryRow: View {
    private static let dateFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy/MM/dd"
        return formatter
    }()

    let sheet: DetailSheet
    let record: DetailRecord
    let alternate: Bool
    let tint: AnyShapeStyle
    let onDelete: () -> Void

    var body: some View {
        let date = Date(timeIntervalSince1970: Double(record.playedAt) / 1000)
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                if record.raw.bestOnly {
                    Text("成绩快照").font(.caption.bold())
                    Text("未知时间").font(.caption).foregroundStyle(.secondary)
                } else {
                    Text(Self.dateFormatter.string(from: date)).font(.caption.bold())
                    Text(date, style: .time).font(.caption).foregroundStyle(.secondary)
                }
            }.frame(width: 70, alignment: .leading)
            VStack(alignment: .leading, spacing: 2) {
                Text(record.displayValue).font(.caption.monospaced().bold()).lineLimit(1).minimumScaleFactor(0.75)
                if sheet.context.profile.game == .maimai {
                    SongDetailScoreBadges(dxScore: record.dxScore, maxDxScore: (sheet.total ?? 0) * 3,
                                          fc: record.fc, fs: record.fs, rank: record.rank)
                } else {
                    BestScoreBadges(sheet: sheet, best: record)
                }
            }.layoutPriority(1)
            Spacer(minLength: 0)
            if record.dxScore > 0 {
                Text(record.dxScore, format: .number.grouping(.never))
                    .font(.caption.monospacedDigit()).foregroundStyle(.secondary)
            }
            Button(action: onDelete) {
                Label("删除成绩记录", systemImage: "trash").labelStyle(.iconOnly)
                    .font(.caption).foregroundStyle(.red.opacity(0.6))
            }.buttonStyle(.plain)
        }.padding(.horizontal, 20).padding(.vertical, 8)
            .background {
                if record.isBest {
                    Rectangle().fill(tint.opacity(0.16))
                        .padding(.horizontal, 10).padding(.vertical, 2)
                } else if alternate { Color.primary.opacity(0.02) }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("score-history-row-" + record.id)
    }
}
