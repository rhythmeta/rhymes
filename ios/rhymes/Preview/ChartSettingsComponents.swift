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

struct ChartSettingsCard<Content: View>: View {
    let title: String
    let systemImage: String
    @Binding var isExpanded: Bool
    var divided = false
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button {
                withAnimation(.snappy) { isExpanded.toggle() }
            } label: {
                HStack(spacing: divided ? 10 : nil) {
                    Image(systemName: systemImage)
                        .font(divided ? .body.weight(.medium) : nil)
                        .foregroundStyle(.secondary)
                        .frame(width: divided ? 22 : nil)
                        .accessibilityHidden(true)
                    Text(title).font(.headline)
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.down")
                        .font(divided ? .footnote.weight(.semibold) : .footnote.bold())
                        .foregroundStyle(.secondary)
                        .rotationEffect(.degrees(isExpanded ? 180 : 0))
                        .accessibilityHidden(true)
                }
                .padding(.horizontal, divided ? 16 : 0)
                .padding(.vertical, divided ? 14 : 0)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            if isExpanded {
                if divided { Divider() }
                VStack(alignment: .leading, spacing: 16) { content }
                    .padding(.top, 16)
                    .padding([.horizontal, .bottom], divided ? 16 : 0)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.all, divided ? 0 : nil)
        .background(.ultraThinMaterial, in: .rect(cornerRadius: 16))
        .overlay {
            RoundedRectangle(cornerRadius: 16).strokeBorder(Color.primary.opacity(0.06))
        }
    }
}

/// Keep the drag local so only a completed edit rebuilds the preview.
struct ChartSettingsSlider: View {
    let title: String
    let compactLabel: Bool
    let value: Double
    let range: ClosedRange<Double>
    let format: (Double) -> String
    let snapPoints: [Double]
    let commit: (Double) -> Double
    let onChange: (Double) -> Void

    @State private var sliderValue: Double
    @State private var isDragging = false
    @State private var snapFeedbackTrigger = 0

    private static let snapThreshold = 0.04
    private static let snapEpsilon = 1e-4

    init(
        title: String,
        value: Double,
        range: ClosedRange<Double>,
        compactLabel: Bool = true,
        format: @escaping (Double) -> String,
        snapPoints: [Double] = [],
        commit: @escaping (Double) -> Double = { $0 },
        onChange: @escaping (Double) -> Void
    ) {
        self.title = title
        self.compactLabel = compactLabel
        self.value = value
        self.range = range
        self.format = format
        self.snapPoints = snapPoints
        self.commit = commit
        self.onChange = onChange
        _sliderValue = State(initialValue: value)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: ChartSettingsLayout.groupSpacing) {
            HStack(spacing: compactLabel ? ChartSettingsLayout.groupSpacing : nil) {
                Text(title)
                    .font(.body)
                Spacer(minLength: ChartSettingsLayout.groupSpacing)
                Text(format(sliderValue))
                    .font(.body.monospacedDigit())
                    .foregroundStyle(.secondary)
            }
            if compactLabel {
                slider.accessibilityLabel(Text(title))
            } else {
                slider
            }
        }
        .onChange(of: value) { _, newValue in
            // Re-sync when another control or a settings reset changes this value.
            if !isDragging { sliderValue = newValue }
        }
    }

    private var slider: some View {
        Slider(value: sliderBinding, in: range) { editing in
            isDragging = editing
            if !editing { commitValue() }
        }
        .sensoryFeedback(.selection, trigger: snapFeedbackTrigger)
        .accessibilityValue(Text(format(sliderValue)))
    }

    private var sliderBinding: Binding<Double> {
        Binding(
            get: { sliderValue },
            set: { rawValue in
                let snapped = Self.snappedValue(rawValue, snapPoints: snapPoints)
                let entersSnapPoint = Self.isOnSnapPoint(snapped, snapPoints: snapPoints)
                    && !Self.isOnSnapPoint(sliderValue, snapPoints: snapPoints)
                if entersSnapPoint { snapFeedbackTrigger += 1 }
                sliderValue = snapped
            }
        )
    }

    private func commitValue() {
        let committed = commit(sliderValue)
        // Keep the handle on the committed value so the label matches what the owner received.
        sliderValue = committed
        guard committed != value else { return }
        onChange(committed)
    }

    private static func snappedValue(_ value: Double, snapPoints: [Double]) -> Double {
        guard let nearest = snapPoints.min(by: { abs($0 - value) < abs($1 - value) }) else {
            return value
        }
        return abs(nearest - value) <= snapThreshold ? nearest : value
    }

    private static func isOnSnapPoint(_ value: Double, snapPoints: [Double]) -> Bool {
        snapPoints.contains { abs($0 - value) < snapEpsilon }
    }
}
