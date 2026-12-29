import SwiftUI

struct ChartActions: View {
    let tint: AnyShapeStyle
    let collectionTitle: LocalizedStringKey
    let record: () -> Void
    @Binding var showingCollections: Bool
    @ScaledMetric(relativeTo: .footnote) private var height = 44

    var body: some View {
        HStack(spacing: 10) {
            action("song.detail.action.record", symbol: "pencil.line", perform: record)
            action(collectionTitle, symbol: "rectangle.stack.badge.plus") {
                showingCollections = true
            }
        }
        .buttonStyle(.plain)
        .padding(.horizontal, 16)
    }

    private func action(_ title: LocalizedStringKey, symbol: String, perform: @escaping () -> Void) -> some View {
        Button(action: perform) {
            Label(title, systemImage: symbol)
                .font(.footnote.weight(.semibold))
                .foregroundStyle(tint)
                .lineLimit(1).minimumScaleFactor(0.75)
                .frame(minWidth: 0, maxWidth: .infinity)
                .frame(height: height)
                .background(tint.opacity(0.1), in: .rect(cornerRadius: 10))
        }
    }
}
