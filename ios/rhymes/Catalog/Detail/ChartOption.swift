import SwiftUI

struct ChartOption: View {
    let title: LocalizedStringKey
    let selected: Bool
    let tint: AnyShapeStyle
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.caption)
                .foregroundStyle(selected ? tint : AnyShapeStyle(.secondary))
                .padding(.horizontal, 7)
                .padding(.vertical, 5)
                .background(selected ? AnyShapeStyle(tint.opacity(0.12)) : AnyShapeStyle(.clear), in: .rect(cornerRadius: 8))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
