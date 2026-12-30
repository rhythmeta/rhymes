import SwiftUI

struct FeatureCard: View {
    static let height: CGFloat = 128

    let title: String
    let subtitle: String
    let symbol: String
    let colors: [Color]

    init(_ title: String, _ subtitle: String, _ symbol: String, _ colors: [Color]) {
        self.title = title
        self.subtitle = subtitle
        self.symbol = symbol
        self.colors = colors
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Image(systemName: symbol)
                .font(.system(size: 28))
                .foregroundStyle(LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing))
                .frame(width: 32, height: 32, alignment: .leading).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.system(size: 15, weight: .semibold)).foregroundStyle(.primary).lineLimit(1)
                Text(subtitle).font(.system(size: 12)).foregroundStyle(.secondary).lineLimit(2)
            }
        }
        .multilineTextAlignment(.leading)
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .frame(height: Self.height, alignment: .topLeading)
        .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 16))
        .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(.primary.opacity(0.05)) }
        .shadow(color: .black.opacity(0.02), radius: 8, y: 4)
    }
}
