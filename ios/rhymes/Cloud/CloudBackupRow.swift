import Shared
import SwiftUI

struct CloudBackupRow: View {
    let backup: CloudBackup
    let loading: Bool

    private var date: Date? {
        (try? Date(backup.committedAt, strategy: Date.ISO8601FormatStyle(includingFractionalSeconds: true)))
            ?? (try? Date(backup.committedAt, strategy: .iso8601))
    }

    var body: some View {
        HStack {
            Image(systemName: "icloud.and.arrow.down.fill")
                .foregroundStyle(.green).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                if let date {
                    Text(date, format: .dateTime.year().month().day().hour().minute()).foregroundStyle(.primary)
                } else {
                    Text(backup.committedAt).foregroundStyle(.primary)
                }
                Text(backup.deviceName).font(.subheadline).foregroundStyle(.secondary)
                Text(L10n.format("@1 个档案", "\(backup.profileCount)")).font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            DelayedFeedback(active: loading) { visible in
                if visible {
                    ProgressView().controlSize(.small).accessibilityLabel("正在处理备份")
                } else {
                    Image(systemName: "chevron.right")
                        .font(.footnote.weight(.semibold)).foregroundStyle(.tertiary).accessibilityHidden(true)
                }
            }.frame(width: 18, height: 18)
        }
        .frame(minHeight: 44)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
        .accessibilityHint(backup.game == "rhymes" ? L10n.text("从云端恢复") : L10n.format("引继 @1 备份", "\(backup.game)"))
    }
}
