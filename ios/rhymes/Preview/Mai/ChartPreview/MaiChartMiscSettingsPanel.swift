import SwiftUI

struct MaiChartMiscSettingsPanel: View {
    let settings: MaiChartPreviewSettings
    let onChange: (MaiChartPreviewSettings) -> Void
    @State private var expanded = false

    var body: some View {
        let binder = MaiChartSettingsBinder(settings: settings, onChange: onChange)
        MaiChartSettingsCard(
            title: String(localized: "chart.preview.settings.misc"),
            systemImage: "slider.horizontal.3",
            isExpanded: $expanded
        ) {
            Toggle("chart.preview.settings.disableFullscreenGestures",
                   isOn: binder.binding(\.disableFullscreenGestures))
        }
    }
}
