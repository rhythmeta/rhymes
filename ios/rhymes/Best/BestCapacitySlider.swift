import SwiftUI

struct BestCapacitySlider: View {
    let title: String
    @Binding var value: Int
    let standard: Int

    var body: some View {
        VStack(spacing: 8) {
            LabeledContent(title) {
                Text("\(value) 首").monospacedDigit()
            }
            Slider(value: Binding(get: { Double(value) }, set: { raw in
                value = Int(raw.rounded())
            }), in: 1...99)
            .sensoryFeedback(.selection, trigger: value) { _, next in next == standard }
            .accessibilityLabel(title)
            .accessibilityValue("\(value) 首")
            .accessibilityAdjustableAction { direction in
                switch direction {
                case .increment: value = min(99, value + 1)
                case .decrement: value = max(1, value - 1)
                @unknown default: break
                }
            }
        }
    }
}
