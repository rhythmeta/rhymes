import SwiftUI
import Shared

/// The four collapsible settings cards shown below the chart preview timelines, in the same order
/// as Android's `PreviewSettingsPanels`: speed, display, audio, misc.
///
/// Every control builds a modified copy of `settings` and hands the whole value back through
/// `onChange`; the caller owns persistence (see `ChuniChartPreviewSettingsStore`) and the live preview
/// picks the new value up on the next render. Each card keeps its own expanded state, so toggling
/// one does not disturb the other three.
struct ChuniChartSettingsPanels: View {
    let ongeki: Bool
    let settings: ChuniChartPreviewSettings
    let onChange: (ChuniChartPreviewSettings) -> Void

    var body: some View {
        VStack(spacing: 12) {
            ChuniChartSpeedPanel(ongeki: ongeki, settings: settings, onChange: onChange)
            ChuniChartDisplayPanel(ongeki: ongeki, settings: settings, onChange: onChange)
            ChuniChartAudioPanel(settings: settings, onChange: onChange)
            ChuniChartMiscPanel(settings: settings, onChange: onChange)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Speed controls: 流速 (chart speed row), 播放速度 (playback rate), 节奏解析速度 (rhythm-analysis
/// speed) and the 保持谱面流速 switch.
///
/// Matching Android, the sliders are continuous and only commit when the drag ends: the chart-speed
/// row rounds to the nearest row, playback speed to 0.05 (and sticks to exactly 1x within ±0.04),
/// rhythm speed to 0.01.
struct ChuniChartSpeedPanel: View {
    let ongeki: Bool
    let settings: ChuniChartPreviewSettings
    let onChange: (ChuniChartPreviewSettings) -> Void

    @State private var isExpanded = false

    private var binder: ChartSettingsBinder<ChuniChartPreviewSettings> {
        ChartSettingsBinder(settings: settings, onChange: onChange)
    }

    var body: some View {
        ChartSettingsCard(title: L10n.text("速度"), systemImage: "speedometer", isExpanded: $isExpanded, divided: true) {
            if ongeki {
                ChartSettingsSlider(
                    title: L10n.text("流速"),
                    value: Double(settings.ongekiSpeed),
                    range: 1...20,
                    format: { String(Float(($0 * 4).rounded() / 4)) },
                    commit: { ($0 * 4).rounded() / 4 }
                ) { newValue in
                    binder.mutate { $0.ongekiSpeed = Float(newValue) }
                }
            } else {
                ChartSettingsSlider(
                    title: L10n.text("流速"),
                    value: Double(settings.speedRow),
                    range: 0...Double(ChartMotion.companion.LAST_ROW),
                    format: { ChuniChartPreviewSettings.speedLabel(Int($0.rounded())) },
                    commit: { $0.rounded() }
                ) { newValue in
                    binder.mutate { $0.speedRow = Int(newValue) }
                }
            }

            ChartSettingsSlider(
                title: L10n.text("播放速度"),
                value: Double(settings.rate),
                range: 0.1...2,
                format: { ChuniChartSettingsNumberFormat.multiplier(ChuniChartSettingsNumberFormat.playbackRate($0)) },
                snapPoints: [1],
                commit: { ChuniChartSettingsNumberFormat.playbackRate($0) }
            ) { newValue in
                binder.mutate { $0.rate = Float(newValue) }
            }

            ChartSettingsSlider(
                title: L10n.text("节奏解析速度"),
                value: Double(settings.rhythmSpeed),
                range: 0.5...2,
                format: { ChuniChartSettingsNumberFormat.multiplier($0) },
                commit: { ChuniChartSettingsNumberFormat.rounded($0, digits: 2) }
            ) { newValue in
                binder.mutate { $0.rhythmSpeed = Float(newValue) }
            }

            Toggle("保持谱面流速", isOn: binder.binding(\.keepSpeed))
        }
    }
}

/// Display controls: mirror / judgment / hit-effect switches, the two chip rows (judgment position
/// and lane dividers) and the wall-position slider.
///
/// Chip values are the raw `ChuniChartPreviewSettings` indices: 判定显示位置 maps 下=0, 中=1, 上=2, 天=3;
/// 轨道分割线 maps 关闭=0, 2=1, 4=2, 8=3, 16=4, matching the Android panel.
struct ChuniChartDisplayPanel: View {
    let ongeki: Bool
    let settings: ChuniChartPreviewSettings
    let onChange: (ChuniChartPreviewSettings) -> Void

    @State private var isExpanded = false

    private var binder: ChartSettingsBinder<ChuniChartPreviewSettings> {
        ChartSettingsBinder(settings: settings, onChange: onChange)
    }

    var body: some View {
        ChartSettingsCard(title: L10n.text("显示"), systemImage: "square.grid.2x2", isExpanded: $isExpanded, divided: true) {
            Toggle("谱面镜像", isOn: binder.binding(\.mirror))
            if ongeki {
                Toggle("隐藏场地", isOn: binder.binding(\.stealthField))
            }
            Toggle("判定显示", isOn: binder.binding(\.showJudge))
            Toggle("打击特效显示", isOn: binder.binding(\.showHitEffects))

            ChuniChartSettingsChipRow(
                title: L10n.text("判定显示位置"),
                selection: binder.binding(\.judgePosition),
                options: [
                    (label: L10n.text("下"), value: 0),
                    (label: L10n.text("中"), value: 1),
                    (label: L10n.text("上"), value: 2),
                    (label: L10n.text("天"), value: 3)
                ]
            )

            if !ongeki {
                ChuniChartSettingsChipRow(
                    title: L10n.text("轨道分割线"),
                    selection: binder.binding(\.divider),
                    options: [
                        (label: L10n.text("关闭"), value: 0),
                        (label: "2", value: 1),
                        (label: "4", value: 2),
                        (label: "8", value: 3),
                        (label: "16", value: 4)
                    ]
                )

                ChartSettingsSlider(
                    title: L10n.text("挡板位置"),
                    value: Double(settings.wall),
                    range: 1...17,
                    format: { String(Int($0.rounded())) },
                    commit: { $0.rounded() }
                ) { newValue in
                    binder.mutate { $0.wall = Int(newValue) }
                }
            }
        }
    }
}

/// Audio controls: music and hit-sound volumes, both `0…1` with a whole-percent label and a commit
/// rounding to 0.01.
struct ChuniChartAudioPanel: View {
    let settings: ChuniChartPreviewSettings
    let onChange: (ChuniChartPreviewSettings) -> Void

    @State private var isExpanded = false

    private var binder: ChartSettingsBinder<ChuniChartPreviewSettings> {
        ChartSettingsBinder(settings: settings, onChange: onChange)
    }

    var body: some View {
        ChartSettingsCard(title: L10n.text("音频"), systemImage: "speaker.wave.2", isExpanded: $isExpanded, divided: true) {
            ChartSettingsSlider(
                title: L10n.text("音乐音量"),
                value: Double(settings.music),
                range: 0...1,
                format: { ChuniChartSettingsNumberFormat.percent($0) },
                commit: { ChuniChartSettingsNumberFormat.rounded($0, digits: 2) }
            ) { newValue in
                binder.mutate { $0.music = Float(newValue) }
            }

            ChartSettingsSlider(
                title: L10n.text("音效音量"),
                value: Double(settings.effects),
                range: 0...1,
                format: { ChuniChartSettingsNumberFormat.percent($0) },
                commit: { ChuniChartSettingsNumberFormat.rounded($0, digits: 2) }
            ) { newValue in
                binder.mutate { $0.effects = Float(newValue) }
            }
        }
    }
}

/// Misc controls: the fullscreen gesture toggle.
struct ChuniChartMiscPanel: View {
    let settings: ChuniChartPreviewSettings
    let onChange: (ChuniChartPreviewSettings) -> Void

    @State private var isExpanded = false

    private var binder: ChartSettingsBinder<ChuniChartPreviewSettings> {
        ChartSettingsBinder(settings: settings, onChange: onChange)
    }

    var body: some View {
        ChartSettingsCard(title: L10n.text("杂项"), systemImage: "slider.horizontal.3", isExpanded: $isExpanded, divided: true) {
            Toggle("禁用全屏模式手势操作", isOn: binder.binding(\.disableFullscreenGestures))
        }
    }
}
