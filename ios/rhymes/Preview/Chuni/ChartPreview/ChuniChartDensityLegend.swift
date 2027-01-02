import SwiftUI

/// Coloured key for the density bars: one dot and name per note family.
///
/// The note-type names stay in English in every locale, matching the Android legend and the
/// reference, so they are drawn verbatim instead of going through the string catalog.
struct ChuniChartDensityLegend: View {
    let ongeki: Bool

    var body: some View {
        FilterFlowLayout(spacing: 12, rowSpacing: 4, fillsWidth: true) {
            if ongeki {
                ForEach(OngekiInputs.labels.indices, id: \.self) { index in
                    ChartDensityLegendItem(color: OngekiInputs.palette[index].color, label: OngekiInputs.labels[index])
                        .accessibilityElement(children: .combine)
                }
            } else {
                ChartDensityLegendItem(color: ChuniChartTimelineColors.tap, label: "Tap")
                    .accessibilityElement(children: .combine)
                ChartDensityLegendItem(color: ChuniChartTimelineColors.hold, label: "Hold")
                    .accessibilityElement(children: .combine)
                ChartDensityLegendItem(color: ChuniChartTimelineColors.slide, label: "Slide")
                    .accessibilityElement(children: .combine)
                ChartDensityLegendItem(color: ChuniChartTimelineColors.air, label: "Air")
                    .accessibilityElement(children: .combine)
                ChartDensityLegendItem(color: ChuniChartTimelineColors.flick, label: "Flick")
                    .accessibilityElement(children: .combine)
            }
        }
    }
}
