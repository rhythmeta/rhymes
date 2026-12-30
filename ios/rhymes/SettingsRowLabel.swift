import SwiftUI

struct SettingsRowLabel: View {
    let title: String
    let icon: String
    let color: Color
    var subtitle: String? = nil
    var rotating = false
    @ScaledMetric(relativeTo: .body) private var titleSize = 16
    @ScaledMetric(relativeTo: .body) private var iconSize = 14
    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon).font(.system(size: iconSize)).foregroundStyle(.white)
                .symbolEffect(.rotate, isActive: rotating)
                .frame(width: 28, height: 28).background(color, in: .rect(cornerRadius: 6))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.system(size: titleSize)).foregroundStyle(.primary)
                if let subtitle {
                    Text(subtitle).font(.footnote).foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }.multilineTextAlignment(.leading)
        }
    }
}
