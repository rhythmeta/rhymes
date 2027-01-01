import Shared
import SwiftUI

/// Native rendering for the shared chart palette. The gradient stays fixed as a score arc fills.
struct ChartInk: View {
    enum Surface { case bar, label, dot }

    let level: String
    let base: Color
    var surface: Surface = .label
    @Environment(\.displayScale) private var displayScale

    private static let worldsEnd = ChartPalette.shared.worldsEnd.map { rgb($0.int64Value) }
    private static let ultima = Gradient(stops:
        zip(ChartPalette.shared.ultimaStops, ChartPalette.shared.ultimaColors).map {
            Gradient.Stop(color: rgb($1.int64Value), location: CGFloat($0.doubleValue))
        }
    )
    static let ongekiNotes = ChartPalette.shared.ongekiNoteColors.mapValues { rgb($0.int64Value) }
    private static let filters = ChartPalette.shared.filterColors.mapValues { rgb($0.int64Value) }

    static func filter(_ option: String) -> ChartInk {
        let level = option == "ultima" ? "ULT" : option == "world's end" ? "WE" : option
        return ChartInk(level: level, base: filters[option] ?? .blue)
    }

    static func chart(_ level: String, game: Game, scheme: ColorScheme, detail: Bool = false) -> ChartInk {
        let argb = ChartPalette.shared.color(game: game, level: level, dark: scheme == .dark)
        let brighten = detail && game == .maimai && scheme == .dark && level != "宴"
        return ChartInk(level: level, base: rgb(argb, brighten: brighten))
    }

    private static func rgb(_ argb: Int64, brighten: Bool = false) -> Color {
        let r = Double(argb >> 16 & 255) / 255
        let g = Double(argb >> 8 & 255) / 255
        let b = Double(argb & 255) / 255
        let peak = max(r, g, b)
        let gain = brighten && peak > 0 ? min(1, max(0.78, peak * 1.22)) / peak : 1
        return Color(red: r * gain, green: g * gain, blue: b * gain)
    }

    var gradient: Bool { level == "WE" || level == "ULT" }

    var body: some View {
        switch level {
        case "WE":
            switch surface {
            case .bar: LinearGradient(colors: Self.worldsEnd, startPoint: .top, endPoint: .bottom)
            case .label: LinearGradient(colors: Self.worldsEnd, startPoint: .leading, endPoint: .trailing)
            case .dot: AngularGradient(colors: Self.worldsEnd, center: .center)
            }
        case "ULT":
            // Android repeats the same diagonal every 64 physical pixels.
            let period = CGFloat(ChartPalette.shared.ultimaPeriod) / displayScale
            Canvas { context, size in
                context.fill(Path(CGRect(origin: .zero, size: size)), with: .linearGradient(
                    Self.ultima, startPoint: CGPoint(x: 0, y: period),
                    endPoint: CGPoint(x: period, y: 0), options: .repeat))
            }
        default:
            base
        }
    }

    var bar: some View {
        ChartInk(level: level, base: base, surface: .bar).clipShape(.capsule)
    }
}

extension View {
    @ViewBuilder func chartInk(_ ink: ChartInk, surface: ChartInk.Surface = .label) -> some View {
        if ink.gradient {
            self.foregroundStyle(.clear).overlay {
                ChartInk(level: ink.level, base: ink.base, surface: surface)
                    .mask { self.foregroundStyle(.white) }
                    .allowsHitTesting(false).accessibilityHidden(true)
            }
        } else {
            foregroundStyle(ink.base)
        }
    }
}
