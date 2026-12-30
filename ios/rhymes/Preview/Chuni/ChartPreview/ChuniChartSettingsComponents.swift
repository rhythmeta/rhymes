import Foundation
import SwiftUI

nonisolated enum ChuniChartSettingsLayout {
    /// Gap between chips in the flow layout (reference: 8dp).
    static let chipSpacing: CGFloat = 8
    /// Horizontal padding inside a chip (reference: 14dp).
    static let chipHorizontalPadding: CGFloat = 14
    /// Vertical padding inside a chip (reference: 8dp, trimmed for the compact iOS capsule).
    static let chipVerticalPadding: CGFloat = 7
}

/// Numeric presentation and commit-time rounding for the settings sliders, ported from the private
/// `playbackRate`, `rhythmSpeed`, `volume` and `percent` helpers in Android's panel.
nonisolated enum ChuniChartSettingsNumberFormat {
    /// `%.2f×` — a plain decimal with two fraction digits and the multiplication sign.
    static func multiplier(_ value: Double) -> String {
        String(format: "%.2f×", locale: Locale(identifier: "en_US_POSIX"), value)
    }

    /// Integer percentage of a `0…1` fraction, e.g. `80%` (reference: `(value * 100).roundToInt()`).
    static func percent(_ value: Double) -> String {
        "\(Int((value * 100).rounded()))%"
    }

    /// Rounds `value` to `digits` fraction digits when the drag ends.
    static func rounded(_ value: Double, digits: Int) -> Double {
        let scale = pow(10, Double(digits))
        return (value * scale).rounded() / scale
    }

    /// Playback speed sticks to 0.05 increments (reference: `(value * 20).roundToInt() / 20f`).
    static func playbackRate(_ value: Double) -> Double {
        (value * 20).rounded() / 20
    }
}

/// Pill-shaped choice chip, ported from the reference `SettingChip`: the selected chip uses the
/// accent fill with white text; unselected chips keep a quiet primary-tinted fill and border.
struct ChuniChartSettingsChip: View {
    let label: String
    let isSelected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(label)
                // Same weight in both states so selecting a chip never reflows its row.
                .font(.subheadline.weight(.medium))
                .foregroundStyle(isSelected ? Color.white : Color.primary)
                .padding(.horizontal, ChuniChartSettingsLayout.chipHorizontalPadding)
                .padding(.vertical, ChuniChartSettingsLayout.chipVerticalPadding)
                .background(
                    isSelected ? Color.accentColor : Color.primary.opacity(0.06),
                    in: .capsule
                )
                .overlay {
                    Capsule()
                        .strokeBorder(
                            isSelected ? Color.accentColor.opacity(0.45) : Color.primary.opacity(0.09),
                            lineWidth: 1
                        )
                }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? [.isSelected] : [])
    }
}

/// Single-choice chip row: a group title above a wrapping row of `ChuniChartSettingsChip`s. The
/// reference draws chips for these choices instead of a segmented control.
struct ChuniChartSettingsChipRow<Value: Hashable>: View {
    let title: String
    @Binding var selection: Value
    let options: [(label: String, value: Value)]

    init(title: String, selection: Binding<Value>, options: [(label: String, value: Value)]) {
        self.title = title
        self._selection = selection
        self.options = options
    }

    var body: some View {
        ChartSettingsGroup(title: title) {
            FilterFlowLayout(spacing: ChuniChartSettingsLayout.chipSpacing) {
                ForEach(options.indices, id: \.self) { index in
                    let option = options[index]
                    ChuniChartSettingsChip(label: option.label, isSelected: selection == option.value) {
                        guard selection != option.value else { return }
                        selection = option.value
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
