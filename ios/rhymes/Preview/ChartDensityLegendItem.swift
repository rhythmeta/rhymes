import SwiftUI

/// One dot + name pair of the legend (`8.dp` dot, `4.dp` gap, `footnote1` text on Android).
struct ChartDensityLegendItem: View {
    let color: Color
    let label: String

    var body: some View {
        HStack(spacing: 4) {
            Circle()
                .fill(color)
                .frame(width: 8, height: 8)
                .accessibilityHidden(true)
            Text(verbatim: label)
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
    }
}
