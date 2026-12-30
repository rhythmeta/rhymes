import SwiftUI

nonisolated enum ChartSettingsLayout {
    static let groupSpacing: CGFloat = 6
}

struct ChartSettingsBinder<Settings: Equatable> {
    let settings: Settings
    let onChange: (Settings) -> Void

    func mutate(_ transform: (inout Settings) -> Void) {
        var next = settings
        transform(&next)
        guard next != settings else { return }
        onChange(next)
    }

    /// Two-way binding for a single settings field, routed through `mutate`.
    func binding<Value>(_ keyPath: WritableKeyPath<Settings, Value>) -> Binding<Value> {
        Binding(
            get: { settings[keyPath: keyPath] },
            set: { newValue in mutate { $0[keyPath: keyPath] = newValue } }
        )
    }
}

struct ChartSettingsGroup<Content: View>: View {
    let title: String
    private let content: Content

    init(title: String, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: ChartSettingsLayout.groupSpacing) {
            Text(title)
                .font(.footnote)
                .foregroundStyle(.secondary)
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
