import SwiftUI

struct CreditRow: View {
    let credit: Credit

    var body: some View {
        if let url = credit.url {
            Link(destination: url) { label }.buttonStyle(.plain)
        } else {
            label
        }
    }

    private var label: some View {
        HStack(spacing: 12) {
            CreditAvatar(initials: credit.initials, avatarID: credit.avatarID, color: credit.color)
                .frame(width: 44, height: 44)
            VStack(alignment: .leading, spacing: 4) {
                Text(credit.name).font(.headline)
                Text(credit.detail).font(.subheadline).foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            if credit.url != nil {
                Image(systemName: "arrow.up.right").foregroundStyle(.secondary).accessibilityHidden(true)
            }
        }
        .padding(.vertical, 3)
        .contentShape(.rect)
    }
}
