import Foundation
import Observation
import Shared

/// Swift mirror of the shared `PreviewSettings` value. The shared type owns validation, JSON
/// encoding and the chart-speed rule; this struct exists so SwiftUI bindings can mutate one field
/// at a time and so the rest of the preview code has a value-type snapshot to compare.
nonisolated struct ChuniChartPreviewSettings: Equatable, Sendable {
    var ongekiSpeed: Float = 10
    var stealthField = false
    var speedRow: Int
    var rate: Float
    var rhythmSpeed: Float
    var keepSpeed: Bool
    var mirror: Bool
    var showJudge: Bool
    var showHitEffects: Bool
    var judgePosition: Int
    var divider: Int
    var wall: Int
    var music: Float
    var effects: Float
    var disableFullscreenGestures: Bool

    static let speedRowRange = 0...Int(ChartMotion.companion.LAST_ROW)

    init(
        speedRow: Int = Int(ChartMotion.companion.DEFAULT_ROW),
        rate: Float = 1,
        rhythmSpeed: Float = 1,
        keepSpeed: Bool = false,
        mirror: Bool = false,
        showJudge: Bool = true,
        showHitEffects: Bool = true,
        judgePosition: Int = 0,
        divider: Int = 2,
        wall: Int = 1,
        music: Float = 0.8,
        effects: Float = 0.6,
        disableFullscreenGestures: Bool = false
    ) {
        self.speedRow = speedRow
        self.rate = rate
        self.rhythmSpeed = rhythmSpeed
        self.keepSpeed = keepSpeed
        self.mirror = mirror
        self.showJudge = showJudge
        self.showHitEffects = showHitEffects
        self.judgePosition = judgePosition
        self.divider = divider
        self.wall = wall
        self.music = music
        self.effects = effects
        self.disableFullscreenGestures = disableFullscreenGestures
    }

    init(_ kmp: PreviewSettings) {
        speedRow = Int(kmp.speedRow)
        rate = kmp.rate
        rhythmSpeed = kmp.rhythmSpeed
        keepSpeed = kmp.keepSpeed
        mirror = kmp.mirror
        showJudge = kmp.showJudge
        showHitEffects = kmp.showHitEffects
        judgePosition = Int(kmp.judgePosition)
        divider = Int(kmp.divider)
        wall = Int(kmp.wall)
        music = kmp.music
        effects = kmp.effects
        disableFullscreenGestures = kmp.disableFullscreenGestures
    }

    /// Shared representation; clamps fields whose slider ranges forbid invalid values.
    var kmp: PreviewSettings {
        PreviewSettings(
            speedRow: Int32(speedRow.clamped(to: Self.speedRowRange)),
            rate: rate.clamped(to: 0.1...2),
            rhythmSpeed: rhythmSpeed.clamped(to: 0.5...2),
            keepSpeed: keepSpeed,
            mirror: mirror,
            showJudge: showJudge,
            showHitEffects: showHitEffects,
            judgePosition: Int32(judgePosition.clamped(to: 0...3)),
            divider: Int32(divider.clamped(to: 0...4)),
            wall: Int32(wall.clamped(to: 1...17)),
            music: music.clamped(to: 0...1),
            effects: effects.clamped(to: 0...1),
            disableFullscreenGestures: disableFullscreenGestures
        )
    }

    var encoded: String { kmp.encode() }

    static func decode(_ value: String?) -> ChuniChartPreviewSettings {
        ChuniChartPreviewSettings(PreviewSettings.companion.decode(value: value))
    }

    /// Chart speed scale relative to the playback rate; 1 while "keep chart speed" is off.
    func speedScale(actualRate: Float) -> Float {
        kmp.speedScale(actualRate: actualRate)
    }

    /// Speed row label shown in the settings panel (`1` … `10`, `SONIC`).
    static func speedLabel(_ row: Int) -> String {
        ChartMotion.companion.speedLabel(row: Int32(row.clamped(to: speedRowRange)))
    }
}

nonisolated extension Comparable {
    func clamped(to range: ClosedRange<Self>) -> Self {
        min(max(self, range.lowerBound), range.upperBound)
    }
}

/// Persists the one preview-settings JSON blob across launches, matching the Android
/// `chart-preview` SharedPreferences key. Shared logic owns the schema; this only stores text.
@MainActor @Observable
final class ChuniChartPreviewSettingsStore {
    static let shared = ChuniChartPreviewSettingsStore()
    static let ongeki = ChuniChartPreviewSettingsStore(ongeki: true)
    private let storageKey: String
    private let isOngeki: Bool

    private(set) var settings: ChuniChartPreviewSettings

    private init(ongeki: Bool = false) {
        isOngeki = ongeki
        storageKey = ongeki ? "chart.preview.settings.Ongeki" : "chart.preview.settings.Chuni"
        let defaults = UserDefaults.standard
        let encoded = defaults.string(forKey: storageKey)
        var restored = ChuniChartPreviewSettings.decode(encoded)
        if ongeki {
            if encoded == nil { restored.judgePosition = 2 }
            let speed = defaults.float(forKey: storageKey + ".speed")
            if (1...20).contains(speed) { restored.ongekiSpeed = speed }
            restored.stealthField = defaults.bool(forKey: storageKey + ".stealthField")
        }
        settings = restored
    }

    func update(_ transform: (inout ChuniChartPreviewSettings) -> Void) {
        var next = settings
        transform(&next)
        guard next != settings else { return }
        settings = next
        let defaults = UserDefaults.standard
        defaults.set(next.encoded, forKey: storageKey)
        if isOngeki {
            defaults.set(next.ongekiSpeed, forKey: storageKey + ".speed")
            defaults.set(next.stealthField, forKey: storageKey + ".stealthField")
        }
    }
}
