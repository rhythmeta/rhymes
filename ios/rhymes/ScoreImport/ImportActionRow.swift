import SwiftUI

struct ImportIcon: View {
    let symbol: String
    let tint: Color
    @ScaledMetric(relativeTo: .body) private var size = 32

    var body: some View {
        Image(systemName: symbol)
            .font(.subheadline.bold())
            .foregroundStyle(.white)
            .frame(width: size, height: size)
            .background(tint.gradient, in: .rect(cornerRadius: 10))
            .accessibilityHidden(true)
    }
}

struct ImportActionRow: View {
    let title: String
    let symbol: String
    let tint: Color
    var opensBrowser = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                ImportIcon(symbol: symbol, tint: tint)
                Text(title).foregroundStyle(.primary)
                Spacer()
                if opensBrowser {
                    Image(systemName: "arrow.up.forward.app").font(.subheadline.bold())
                        .foregroundStyle(tint).accessibilityHidden(true)
                }
            }.contentShape(.rect)
        }.buttonStyle(.plain)
    }
}
