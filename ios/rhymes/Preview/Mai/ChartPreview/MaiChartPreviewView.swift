// The preview page owns the stage, transport and panel composition; splitting it further would
// scatter the shared @State that drives them.
import SwiftUI
import UIKit

/// Full-page chart preview: arcade-faithful stage, transport, timelines and settings.
struct MaiChartPreviewView: View {
    @State private var model: MaiChartPreviewViewModel
    @State private var scene: MaiChartSceneGraph?
    @State private var controller: PreviewPlayback?
    @State private var densityData: MaiChartDensityData?
    @State private var rhythmData: MaiChartRhythmData?
    @State private var soundEnabled = true
    @State private var boostActive = false
    @State private var fullscreen = false
    @State private var exportFile: BestShare?
    @State private var isExporting = false
    @State private var exportError: String?

    @Environment(\.scenePhase) private var scenePhase

    init(source: PreviewSource) {
        _model = State(initialValue: MaiChartPreviewViewModel(source: source))
    }

    var body: some View {
        ZStack {
            content
                .opacity(fullscreen ? 0 : 1)
                .allowsHitTesting(!fullscreen)
                .accessibilityHidden(fullscreen)
            if fullscreen, let scene, let controller, let densityData, let rhythmData {
                MaiChartFullscreenView(
                    scene: scene, controller: controller, model: model, density: densityData, rhythm: rhythmData,
                    rhythmScale: rhythmSpeedScale, config: renderConfig, boosted: boostActive,
                    toggle: togglePlayback, boost: setBoost, exit: toggleFullscreen
                )
            }
        }
            .toolbar(fullscreen ? .hidden : .visible, for: .navigationBar)
            .statusBarHidden(fullscreen)
            .persistentSystemOverlays(fullscreen ? .hidden : .automatic)
            .navigationTitle("chart.preview.title")
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    if isExporting {
                        ProgressView().accessibilityLabel("正在打包谱面")
                    } else {
                        shareMenu
                    }
                }
            }
            .navigationBarBackButtonHidden(fullscreen)

            .task {
                await model.load()
            }
            .onChange(of: model.chartRevision) { _, _ in
                syncScene()
            }
            .onChange(of: model.audioPending) { _, pending in
                guard let controller else { return }
                if pending {
                    controller.pause()
                } else if scenePhase == .active {
                    controller.rewind()
                    controller.play()
                }
            }
            .onChange(of: model.settings) { _, settings in
                applySettings(settings)
            }
            .onChange(of: scenePhase) { _, phase in
                if phase != .active {
                    controller?.handleBackground()
                }
            }
            .onAppear {
                // A chart preview is watched for minutes; the system idle timer must not cut it off.
                UIApplication.shared.isIdleTimerDisabled = true
            }
            .onDisappear {
                UIApplication.shared.isIdleTimerDisabled = false
                controller?.stop()
                model.release()
            }
            .sheet(item: $exportFile) { $0.ignoresSafeArea() }
            .alert("chart.preview.save.failed", isPresented: exportErrorBinding) {
                Button("common.ok", role: .cancel) {}
            } message: {
                Text(exportError ?? "")
            }
    }

    @ViewBuilder
    private var content: some View {
        switch model.state {
        case .loading:
            ProgressView()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        case .failed(let message):
            MaiChartPreviewFailureView(message: message) {
                Task { await model.load() }
            }
        case .ready:
            readyContent
        }
    }

    @ViewBuilder
    private var readyContent: some View {
        ScrollView {
            VStack(spacing: PageTabLayout.spacing) {
                if model.options.count > 1 {
                    PreviewDifficulty(
                        options: model.options,
                        selectedID: model.selectedKey,
                        onSelect: { model.select($0) }
                    )
                }

                VStack(spacing: 12) {
                    if let scene, let controller {
                        if fullscreen {
                            Color.black.aspectRatio(1, contentMode: .fit)
                        } else {
                            stage(scene: scene, controller: controller)
                        }
                        PreviewTransport(
                            controller: controller,
                            soundEnabled: soundEnabled,
                            enabled: !model.audioPending,
                            onTogglePlay: { togglePlayback() },
                            onToggleSound: {
                                soundEnabled.toggle()
                                model.audioEngine.setSfxEnabled(soundEnabled)
                            },
                            onPreviousMeasure: { jumpMeasure(-1) },
                            onNextMeasure: { jumpMeasure(1) },
                            fullscreen: toggleFullscreen
                        )
                        if let densityData, let rhythmData {
                            MaiPreviewTimelines(controller: controller, densityData: densityData,
                                                rhythmData: rhythmData, rhythmSpeedScale: rhythmSpeedScale)
                        }
                    }

                    settingsSection
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, PageTabLayout.spacing)
            .padding(.bottom, 32)
        }
    }

    private func stage(scene: MaiChartSceneGraph, controller: PreviewPlayback) -> some View {
        MaiChartStageView(
            scene: scene,
            renderConfig: renderConfig,
            controller: controller,
            coverImage: model.coverImage,
            sensorImage: model.sensorImage,
            speedBoostActive: boostActive
        )
        .aspectRatio(1, contentMode: .fit)
        .clipShape(.rect(cornerRadius: 20))
        .overlay {
            MaiChartPreviewStageOverlay(
                isWaitingForAudio: model.audioPending,
                isPlaying: controller.isPlaying || controller.isScrubbing
            )
        }
        .overlay(alignment: .bottomLeading) {
            #if DEBUG
            if let progress = model.downloadProgress {
                MaiChartMusicDownloadOverlay(progress: progress)
                    .padding(.leading, 12)
                    .padding(.bottom, 34)
            }
            #endif
        }
        .modifier(PreviewGestures(controller: controller, enabled: !model.audioPending,
                                     toggle: togglePlayback, boost: setBoost))
    }

    private var settingsSection: some View {
        VStack(spacing: 12) {
            MaiChartSpeedSettingsPanel(settings: model.settings) { next in
                model.updateSettings { $0 = next }
            }
            MaiChartDisplaySettingsPanel(settings: model.settings) { next in
                model.updateSettings { $0 = next }
            }
            MaiChartAudioSettingsPanel(settings: model.settings) { next in
                model.updateSettings { $0 = next }
            }
            MaiChartMiscSettingsPanel(settings: model.settings) { next in
                model.updateSettings { $0 = next }
            }
        }
        .padding(.top, 4)
    }

    // MARK: - Derived state

    private var renderConfig: MaiChartRenderConfig {
        model.settings.toRenderConfig(
            comboLabel: String(localized: "chart.preview.hud.combo"),
            breakNoExLabel: String(localized: "chart.preview.hud.breakNoEx")
        )
    }

    private var rhythmSpeedScale: Double {
        let settings = model.settings
        guard settings.alwaysKeepHiSpeed else { return settings.rhythmSpeed }
        return settings.rhythmSpeed / max(0.1, settings.playbackSpeed)
    }

    private var shareMenu: some View {
        Menu {
            ForEach(MaiPackage.allCases, id: \.self) { format in
                Button(L10n.format("分享 .@1 谱面包", "\(format.rawValue)")) { exportChart(format) }
            }
        } label: {
            Label("chart.preview.action.save", systemImage: "square.and.arrow.up")
        }
        .tint(.primary)
        .disabled(model.state != .ready || model.chart == nil)
    }

    private var exportErrorBinding: Binding<Bool> {
        Binding(
            get: { exportError != nil },
            set: { if !$0 { exportError = nil } }
        )
    }

    // MARK: - Actions

    private func syncScene() {
        controller?.stop()
        controller = nil
        scene = nil
        densityData = nil
        rhythmData = nil
        boostActive = false

        guard let chart = model.chart else { return }
        let graph = MaiChartSceneGraph(chart: chart)
        scene = graph
        model.updateSceneDuration(graph.playbackDurationMs)

        let playback = PreviewPlayback(durationMs: graph.playbackDurationMs, engine: model.audioEngine)
        playback.playbackSpeed = model.settings.playbackSpeed
        controller = playback
        densityData = MaiChartDensityData.make(notes: chart.notes, durationMs: graph.playbackDurationMs)
        rhythmData = MaiChartRhythmData.make(chart: chart, timeline: graph.timeline)
        model.applyStoredAudioSettings()
        model.audioEngine.setSfxEnabled(soundEnabled)
        if !model.audioPending, scenePhase == .active {
            playback.rewind()
            playback.play()
        }
    }

    private func applySettings(_ settings: MaiChartPreviewSettings) {
        model.applyStoredAudioSettings()
        controller?.applyPlaybackSpeed(
            settingsSpeed: settings.playbackSpeed,
            boost: boostActive ? MaiChartPreviewTiming.boostSpeed : 1
        )
    }

    private func toggleFullscreen() {
        setBoost(false)
        controller?.endScrub()
        fullscreen.toggle()
    }

    private func togglePlayback() {
        guard !model.audioPending, let controller else { return }
        setBoost(false)
        controller.toggle()
    }

    private func setBoost(_ active: Bool) {
        guard boostActive != active else { return }
        boostActive = active
        controller?.applyPlaybackSpeed(
            settingsSpeed: model.settings.playbackSpeed,
            boost: active ? MaiChartPreviewTiming.boostSpeed : 1
        )
    }

    private func jumpMeasure(_ delta: Int) {
        guard let scene, let controller else { return }
        let currentMs = controller.positionMs
        let currentBeat = scene.timeline.beatFromMs(currentMs)
        let measure = Int(floor(currentBeat / 4.0))
        let measureStartMs = scene.timeline.msFromBeat(Double(measure) * 4.0)
        let targetMeasure: Int
        if delta < 0 {
            targetMeasure = (currentMs - measureStartMs < 200) ? measure - 1 : measure
        } else {
            targetMeasure = measure + 1
        }
        let clampedMeasure = max(0, targetMeasure)
        let target = min(max(scene.timeline.msFromBeat(Double(clampedMeasure) * 4.0), 0), controller.durationMs)
        controller.seek(to: target)
    }

    private func exportChart(_ format: MaiPackage) {
        guard !isExporting else { return }
        isExporting = true
        Task {
            defer { isExporting = false }
            do {
                let url = try await model.exportChartZip(format)
                exportFile = BestShare(url: url)
            } catch {
                exportError = error.localizedDescription
            }
        }
    }
}

/// Failure state with a retry action, matching the Android preview's error screen.
private struct MaiChartPreviewFailureView: View {
    let message: String
    let onRetry: () -> Void

    var body: some View {
        ContentUnavailableView {
            Label("chart.preview.title", systemImage: "music.note.list")
        } description: {
            Text(message)
        } actions: {
            Button("chart.preview.retry", systemImage: "arrow.clockwise", action: onRetry)
        }
    }
}

// Observe the playback clock here so each tick leaves the navigation menu alone.
private struct MaiPreviewTimelines: View {
    let controller: PreviewPlayback
    let densityData: MaiChartDensityData
    let rhythmData: MaiChartRhythmData
    let rhythmSpeedScale: Double

    var body: some View {
        MaiChartDensityTimeline(
            data: densityData,
            positionMs: controller.positionMs,
            isPlaying: controller.isPlaying,
            onScrubStart: { position in
                controller.beginScrub()
                controller.scrub(to: position)
            },
            onScrub: { position in controller.scrub(to: position) },
            onScrubEnd: { controller.endScrub() }
        )
        MaiChartRhythmTimeline(
            data: rhythmData,
            positionMs: controller.positionMs,
            // Keeping the chart flow speed also pins the lane's own wall-clock travel: with the
            // chart slowed down, the lane must widen its window instead of crawling.
            speedScale: rhythmSpeedScale,
            isPlaying: controller.isPlaying
        )
        MaiChartDensityLegend()
    }
}
