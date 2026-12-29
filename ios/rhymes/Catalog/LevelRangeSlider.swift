import SwiftUI

struct LevelRangeSlider: View {
    static let guidance: LocalizedStringKey = "至少选择一个难度，即可按定数范围筛选。"

    @Binding var lower: Double
    @Binding var upper: Double
    let range: ClosedRange<Double>
    var spacing: CGFloat = 4
    @Environment(\.isEnabled) private var enabled

    var body: some View {
        VStack(spacing: spacing) {
            row("最低", value: lower) { level in
                if level > upper { upper = level }
                lower = level
            }
            row("最高", value: upper) { level in
                if level < lower { lower = level }
                upper = level
            }
        }
        .font(.footnote)
    }

    private func row(_ label: LocalizedStringKey, value: Double, update: @escaping (Double) -> Void) -> some View {
        // Round in the binding so the visible slider does not draw a tick for every tenth.
        let level = Binding(get: { value }, set: { update(($0 * 10).rounded() / 10) })
        return HStack(spacing: 8) {
            Text(label).foregroundStyle(.secondary).accessibilityHidden(true)
            Slider(value: level, in: range)
                .accessibilityRepresentation {
                    Slider(value: level, in: range, step: 0.1) { Text(label) }
                        .accessibilityValue(Text("\(value, specifier: "%.1f")"))
                }
            Text("00.0").hidden()
                .overlay(alignment: .trailing) {
                    Text("\(value, specifier: "%.1f")")
                        .foregroundStyle(enabled ? Color.accentColor : .secondary)
                }
                .monospacedDigit()
                .accessibilityHidden(true)
        }
    }
}
