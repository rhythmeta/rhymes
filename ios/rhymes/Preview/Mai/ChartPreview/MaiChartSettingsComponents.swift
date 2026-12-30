import SwiftUI

nonisolated enum MaiChartSettingsLayout {
    /// Width of the editable audio-offset field; the reference uses 72dp, enough for "−500".
    static let offsetFieldWidth: CGFloat = 72
    /// Audio offset editing range and increment, copied from the reference offset row.
    static let offsetRange = -500...500
    static let offsetStep = 10
}

/// Exclusive choice rendered as a native segmented control.
///
/// The reference draws wrapping chips for these; on iOS an exclusive choice with up to four short
/// options is a segmented `Picker`, which brings the platform's selection animation and
/// accessibility for free.
struct MaiChartSettingsSegmentedPicker<Value: Hashable>: View {
    let title: String
    let selection: Binding<Value>
    let options: [(label: String, value: Value)]

    var body: some View {
        ChartSettingsGroup(title: title) {
            Picker(title, selection: selection) {
                ForEach(options.indices, id: \.self) { index in
                    Text(options[index].label)
                        .tag(options[index].value)
                }
            }
            .pickerStyle(.segmented)
        }
    }
}

/// Number presentation for a settings slider, ported from the reference panel's format strings so
/// the labels keep the same precision and units.
nonisolated enum MaiChartSettingsValueStyle: Hashable {
    /// `%.2f` / `%.1f` — a plain decimal with a fixed number of fraction digits.
    case fractionDigits(Int)
    /// `%.2fx` — a multiplier, e.g. the playback speed.
    case multiplier(fractionDigits: Int)
    /// `100%` — a `0…1` fraction shown as a percentage.
    case percent

    func string(for value: Double) -> String {
        switch self {
        case let .fractionDigits(fractionDigits):
            value.formatted(.number.precision(.fractionLength(fractionDigits)))
        case let .multiplier(fractionDigits):
            value.formatted(.number.precision(.fractionLength(fractionDigits))) + "x"
        case .percent:
            value.formatted(.percent.precision(.fractionLength(0)))
        }
    }
}

extension ChartSettingsSlider {
    init(
        title: String,
        value: Double,
        range: ClosedRange<Double>,
        valueStyle: MaiChartSettingsValueStyle,
        snapPoints: [Double] = [],
        roundingDigits: Int? = nil,
        onChange: @escaping (Double) -> Void
    ) {
        self.init(title: title, value: value, range: range, compactLabel: false,
                  format: valueStyle.string, snapPoints: snapPoints, commit: { raw in
            guard let roundingDigits else { return raw }
            let scale = pow(10, Double(roundingDigits))
            return (raw * scale).rounded() / scale
        }, onChange: onChange)
    }
}

/// Offset row ported from the reference `SettingOffsetRow`: label, −/+ buttons in 10 ms steps that
/// clamp to ±500 ms, an editable field for typing an exact offset, and a per-row reset.
struct MaiChartSettingsOffsetRow: View {
    let title: String
    let value: Int
    let range: ClosedRange<Int>
    let step: Int
    let onChange: (Int) -> Void

    @State private var text: String
    @FocusState private var isFocused: Bool

    init(
        title: String,
        value: Int,
        range: ClosedRange<Int> = MaiChartSettingsLayout.offsetRange,
        step: Int = MaiChartSettingsLayout.offsetStep,
        onChange: @escaping (Int) -> Void
    ) {
        self.title = title
        self.value = value
        self.range = range
        self.step = step
        self.onChange = onChange
        _text = State(initialValue: String(value))
    }

    var body: some View {
        HStack(spacing: ChartSettingsLayout.groupSpacing) {
            Text(title)
                .font(.body)
            Spacer(minLength: ChartSettingsLayout.groupSpacing)

            Button { apply(value - step) } label: { Image(systemName: "minus") }
                .buttonStyle(.borderless)
                .accessibilityLabel(Text(verbatim: "−\(step)"))

            TextField(title, text: $text)
                .textFieldStyle(.roundedBorder)
                .multilineTextAlignment(.center)
                .font(.body.monospacedDigit())
                .keyboardType(.numbersAndPunctuation)
                .submitLabel(.done)
                .focused($isFocused)
                .frame(width: MaiChartSettingsLayout.offsetFieldWidth)
                .onSubmit(commit)

            Button { apply(value + step) } label: { Image(systemName: "plus") }
                .buttonStyle(.borderless)
                .accessibilityLabel(Text(verbatim: "+\(step)"))

            Button { apply(0) } label: { Image(systemName: "arrow.counterclockwise") }
                .buttonStyle(.borderless)
                .accessibilityLabel(Text(String(localized: "chart.preview.settings.reset")))
        }
        .onChange(of: text) { _, newValue in
            let filtered = Self.filtered(newValue)
            if filtered != newValue { text = filtered }
        }
        .onChange(of: isFocused) { _, focused in
            if !focused { commit() }
        }
        .onChange(of: value) { _, newValue in
            // Re-sync after −/+, the per-row reset or the panel reset.
            if !isFocused, text != String(newValue) { text = String(newValue) }
        }
    }

    private func commit() {
        guard let parsed = Int(text) else {
            text = String(value)
            return
        }
        apply(parsed)
    }

    private func apply(_ newValue: Int) {
        let clamped = min(max(newValue, range.lowerBound), range.upperBound)
        text = String(clamped)
        guard clamped != value else { return }
        onChange(clamped)
    }

    /// Keeps only digits and a minus sign, capped at four characters — the reference input filter
    /// ("−500" is the widest legal value).
    private static func filtered(_ input: String) -> String {
        String(input.filter { $0.isASCII && ($0.isNumber || $0 == "-") }.prefix(4))
    }
}
