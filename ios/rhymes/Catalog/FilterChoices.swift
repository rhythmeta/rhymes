import SwiftUI

struct FilterChoices: View {
    let options: [String]
    @Binding var selection: Set<String>

    var displayValue: (String) -> String = { $0 }
    var tint: ((String) -> ChartInk)? = nil
    var singleSelection = false
    var rainbowFiveKey: String?

    var body: some View {
        FilterFlowLayout(spacing: 10) {
            ForEach(options, id: \.self) { option in
                let selected = selection.contains(option)
                let ink = tint?(option)
                let color = ink?.base ?? .blue
                let gradient = ink?.gradient == true
                let border = selected ? (gradient ? Color.white.opacity(0.72) : color.opacity(0.3)) : Color.primary.opacity(0.08)
                Button {
                    if singleSelection { selection = [option] }
                    else if selected { selection.remove(option) }
                    else { selection.insert(option) }
                } label: {
                    Group {
                        if option == rainbowFiveKey {
                            PlatinumStars(level: 6)
                        } else {
                            Text(L10n.gameLabel(displayValue(option)))
                        }
                    }
                        .font(.system(size: 13, weight: .semibold))
                        .padding(.horizontal, 14).padding(.vertical, 8)
                        .foregroundStyle(selected ? AnyShapeStyle(.white) : AnyShapeStyle(.primary))
                        .background {
                            if selected, let ink { ink }
                            else if selected { color }
                            else if ink != nil && !gradient { color.opacity(0.14) }
                            else { Color.primary.opacity(0.06) }
                        }
                        .clipShape(.capsule)
                        .overlay { Capsule().strokeBorder(border) }
                }.buttonStyle(.plain).accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
    }
}
