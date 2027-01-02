import SwiftUI
import UIKit
import Shared

/// Full-page chart preview: difficulty selector, stage, transport, timelines and settings.
///
/// The page stays on a plain progress ring while the mapping is checked and the selected chart is
/// fetched, parsed and its shared art decoded. Once ready, everything appears together; music may
/// still be preparing behind the stage overlay. The fullscreen player is drawn in place (rotating
/// the logical layout in portrait) so the page, controller and audio session stay alive beneath it.
struct ChuniChartPreviewView: View {
    @Environment(AppStore.self) private var store
    @State private var playerArt = ChuniPlayerArt()
    @State private var model: ChuniChartPreviewViewModel
    @State private var sfxMuted = false
    @State private var boostActive = false
    @State private var fullscreen = false
    @State private var stageVisible = false

    @Environment(\.scenePhase) private var scenePhase

    init(source: PreviewSource) {
        _model = State(initialValue: ChuniChartPreviewViewModel(source: source))
    }

    var body: some View {
        ZStack {
            content
                .opacity(fullscreen ? 0 : 1)
                .allowsHitTesting(!fullscreen)
                .accessibilityHidden(fullscreen)
            if fullscreen {
                fullscreenPlayer
            }
        }
        .background(Color(uiColor: .systemGroupedBackground).ignoresSafeArea())
        .navigationTitle("谱面预览")
        .navigationBarTitleDisplayMode(.large)
        .navigationBarBackButtonHidden(fullscreen)
        .toolbar(fullscreen ? .hidden : .visible, for: .navigationBar)
        .statusBarHidden(fullscreen)
        .persistentSystemOverlays(fullscreen ? .hidden : .automatic)
        .task { model.load() }
        .task(id: store.state(model.source.game).catalog.map(ObjectIdentifier.init)) {
            let profile = model.source.profile
            let catalog = store.state(model.source.game).catalog
            if model.isOngeki {
                let items = catalog?.collectibles ?? []
                let plateID = profile.previewAppearance?.namePlateId ?? 1
                playerArt.trophy = items.first { $0.kind == "title" && $0.name == profile.title }
                let plate = items.first { $0.kind == "ogPlate" && $0.id == plateID }
                playerArt.plate = await ChuniPlayerArt.image(plate?.imageUrl)
            } else {
                playerArt.trophy = catalog?.previewTrophy(profile: profile)
                playerArt.plate = await ChuniPlayerArt.image(profile.previewAppearance?.namePlateUrl)
            }
        }
        .task {
            if model.isOngeki {
                if let name = model.source.profile.avatarFile, IosCloud.companion.isLocalAvatar(name: name) {
                    playerArt.character = UIImage(contentsOfFile: AppStore.directory.appending(path: name).path(percentEncoded: false))?.cgImage
                }
                return
            }
            playerArt.character = await ChuniPlayerArt.image(model.source.profile.previewAppearance?.characterUrl)
        }
        .onAppear {
            // A chart preview is watched for minutes; the system idle timer must not cut it off.
            UIApplication.shared.isIdleTimerDisabled = true
            applyAudioSettings()
        }
        .onDisappear {
            // The in-place fullscreen player never removes this view; only a real dismissal does.
            guard !fullscreen else { return }
            UIApplication.shared.isIdleTimerDisabled = false
            model.release()
        }
        .onChange(of: model.chartRevision) { _, _ in
            restartPlayback()
        }
        .onChange(of: model.audioPending) { _, pending in
            guard model.state == .ready, let controller = model.controller else { return }
            if pending {
                controller.pause()
            } else {
                // The track became ready (or failed and we fall back to the wall clock): start from
                // the current position, which is 0 after a fresh chart. Never start audio that
                // finished loading while the app is in the background.
                applyAudioSettings()
                if scenePhase == .active { controller.play() }
            }
        }
        .onChange(of: model.settings) { old, new in
            if old.music != new.music { model.audioEngine.setMusicVolume(new.music) }
            if old.effects != new.effects { model.audioEngine.setSfxVolume(new.effects) }
            if old.rate != new.rate { applyPlaybackSpeed() }
        }
        .onChange(of: sfxMuted) { _, _ in
            applySfxSettings()
        }
        .onChange(of: boostActive) { _, _ in
            applyPlaybackSpeed()
        }
        .onChange(of: scenePhase) { _, phase in
            guard phase != .active else { return }
            setBoost(false)
            model.controller?.handleBackground()
        }
    }

    // MARK: - Content states

    @ViewBuilder
    private var content: some View {
        switch model.state {
        case .checking:
            ProgressView()
                .progressViewStyle(.circular)
                .tint(.primary)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .accessibilityIdentifier("chart-preview-checking")
        case .failure(let failure):
            ChuniChartPreviewFailureView(failure: failure) { model.load() }
        case .ready:
            readyContent
        }
    }

    @ViewBuilder
    private var readyContent: some View {
        if let chart = model.chart, let art = model.art, let rhythm = model.rhythm, let controller = model.controller {
            ScrollView {
                VStack(spacing: PageTabLayout.spacing) {
                    if model.options.count > 1 {
                        PreviewDifficulty(
                            options: model.options,
                            selectedID: model.selected?.id,
                            onSelect: { model.select($0) }
                        )
                    }

                    VStack(spacing: 12) {
                        inlineStage(chart: chart, art: art, controller: controller)
                            .onScrollVisibilityChange(threshold: 0.001) { stageVisible = $0 }

                        PreviewTransport(
                            controller: controller,
                            soundEnabled: !sfxMuted,
                            enabled: !model.audioPending,
                            onTogglePlay: togglePlayback,
                            onToggleSound: { sfxMuted.toggle() },
                            onPreviousMeasure: { jumpMeasure(previous: true) },
                            onNextMeasure: { jumpMeasure(previous: false) },
                            fullscreen: enterFullscreen
                        )

                        ChuniPreviewTimelines(rhythm: rhythm, controller: controller,
                                              speedScale: rhythmSpeedScale, enabled: !model.audioPending,
                                              active: !fullscreen)

                        ChuniChartDensityLegend(ongeki: model.isOngeki)
                            .padding(.vertical, 6)

                        if model.audioFailed {
                            Text("音乐不可用，已切换到静音预览")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                                .multilineTextAlignment(.center)
                                .accessibilityIdentifier("chart-preview-audio-failure")
                            if model.isOngeki {
                                Button("重试", systemImage: "arrow.clockwise", action: model.retryAudio)
                                    .disabled(model.audioPending)
                            }
                        }

                        if model.effectsOnly && !model.audioFailed {
                            Text("暂无背景音乐，仅播放谱面音效")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                        }

                        ChuniChartSettingsPanels(ongeki: model.isOngeki, settings: model.settings) { next in
                            model.updateSettings(next)
                        }
                        .padding(.top, 8)
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("chart-preview-settings")
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, PageTabLayout.spacing)
                .padding(.bottom, 32)
            }
        }
    }

    private func inlineStage(
        chart: PreviewChart,
        art: PreviewStageArt,
        controller: PreviewPlayback
    ) -> some View {
        PreviewStageView(
            chart: chart,
            art: art,
            settings: model.settings,
            controller: controller,
            playerName: model.playerName,
            playerTitle: model.isOngeki ? model.source.profile.title : model.source.playerTitle, playerArt: playerArt,
            playerRating: model.playerRating,
            active: stageVisible && !fullscreen
        )
        .modifier(ChuniStageSize(portraitRatio: art.scene?.aspectRatio))
        .background(Color.black)
        .overlay {
            ChuniChartPreviewStageOverlay(
                waitingForStage: false,
                waitingForAudio: model.audioPending,
                isPlaying: controller.isPlaying || controller.isScrubbing,
                onTogglePlay: togglePlayback
            )
        }
        .overlay(alignment: .bottomLeading) {
            if model.audioPending, !controller.isScrubbing, let progress = model.downloadProgress {
                ChuniChartMusicDownloadOverlay(progress: progress)
                    .padding(.leading, 12)
                    .padding(.bottom, 34)
            }
        }
        .overlay(alignment: .topTrailing) {
            if boostActive {
                ChuniChartSpeedBoostBadge()
            }
        }
        .clipShape(.rect(cornerRadius: 12))
        .contentShape(.rect(cornerRadius: 12))
        .modifier(PreviewGestures(
            controller: controller,
            enabled: !model.audioPending,
            toggle: togglePlayback,
            boost: setBoost
        ))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("chart-preview-stage")
        .accessibilityLabel("谱面预览")
    }

    @ViewBuilder
    private var fullscreenPlayer: some View {
        if let chart = model.chart, let art = model.art, let analysis = model.analysis,
           let controller = model.controller {
            ChuniChartFullscreenView(
                chart: chart,
                art: art,
                analysis: analysis,
                inputs: model.rhythm?.inputs,
                settings: model.settings,
                controller: controller,
                playerName: model.playerName,
                playerTitle: model.isOngeki ? model.source.profile.title : model.source.playerTitle, playerArt: playerArt,
                playerRating: model.playerRating,
                audioPending: model.audioPending,
                downloadProgress: model.downloadProgress,
                boosted: boostActive,
                toggle: togglePlayback,
                boost: setBoost,
                exit: exitFullscreen
            )
        }
    }

    // MARK: - Derived state

    /// Android's rhythm-analysis lane scale: chart-speed scale at the effective playback rate,
    /// multiplied by the rhythm-analysis speed setting.
    private var rhythmSpeedScale: Double {
        let settings = model.settings
        let effectiveRate = settings.rate * (boostActive ? Float(ChuniChartPreviewTiming.boostSpeed) : 1)
        return Double(settings.speedScale(actualRate: effectiveRate) * settings.rhythmSpeed)
    }

    // MARK: - Actions

    private func restartPlayback() {
        boostActive = false
        guard model.state == .ready, let controller = model.controller else { return }
        controller.rewind()
        applyAudioSettings()
        if !model.audioPending, scenePhase == .active {
            controller.play()
        }
    }

    private func togglePlayback() {
        guard !model.audioPending, let controller = model.controller else { return }
        setBoost(false)
        controller.toggle()
    }

    private func setBoost(_ active: Bool) {
        guard boostActive != active else { return }
        boostActive = active
    }

    private func jumpMeasure(previous: Bool) {
        guard !model.audioPending, let controller = model.controller, let analysis = model.analysis else { return }
        let target = Double(analysis.jump(position: Float(controller.currentPositionMs()), previous: previous))
        controller.seek(to: target)
    }

    private func enterFullscreen() {
        setBoost(false)
        model.controller?.endScrub()
        fullscreen = true
    }

    private func exitFullscreen() {
        setBoost(false)
        model.controller?.endScrub()
        fullscreen = false
    }

    // MARK: - Audio settings

    private func applyAudioSettings() {
        let settings = model.settings
        model.audioEngine.setMusicVolume(settings.music)
        applySfxSettings()
        applyPlaybackSpeed()
    }

    private func applySfxSettings() {
        model.audioEngine.setSfxVolume(model.settings.effects)
        model.audioEngine.setSfxEnabled(!sfxMuted)
    }

    private func applyPlaybackSpeed() {
        model.controller?.applyPlaybackSpeed(
            settingsSpeed: Double(model.settings.rate),
            boost: boostActive ? ChuniChartPreviewTiming.boostSpeed : 1
        )
    }
}

/// maimaid-style empty/error notice shown when the preview has no chart to display.
private struct ChuniChartPreviewFailureView: View {
    let failure: ChuniChartPreviewViewModel.Failure
    let onRetry: () -> Void

    var body: some View {
        ContentUnavailableView {
            Label("谱面预览", systemImage: "music.note.list")
        } description: {
            Text(message)
        } actions: {
            Button("重试", systemImage: "arrow.clockwise", action: onRetry)
                .accessibilityIdentifier("chart-preview-retry")
        }
    }

    private var message: String {
        switch failure {
        case .noChart:
            return L10n.text("该歌曲没有可预览的谱面")
        case .loadFailed:
            return L10n.text("无法加载谱面预览")
        }
    }
}

/// Android lays the inline stage out in whole 16 × 9 pixel units.
private struct ChuniStageSize: ViewModifier {
    let portraitRatio: CGFloat?
    @Environment(\.displayScale) private var scale
    @State private var width: CGFloat = 0

    func body(content: Content) -> some View {
        if let portraitRatio {
            content.aspectRatio(portraitRatio, contentMode: .fit).frame(maxWidth: .infinity)
        } else {
            let unit = min(120, floor(width * scale / 16)) / scale
            content.frame(width: unit * 16, height: unit * 9)
                .frame(maxWidth: .infinity)
                .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        }
    }
}

/// Only visible timelines observe playback ticks. The settings and navigation
/// controls above this view do not depend on the playhead position.
private struct ChuniPreviewTimelines: View {
    let rhythm: ChuniRhythmData
    let controller: PreviewPlayback
    let speedScale: Double
    let enabled: Bool
    let active: Bool

    var body: some View {
        PreviewTimeline(controller: controller, active: active) { position, _ in
            ChuniChartDensityTimeline(
                data: rhythm.analysis.density, inputs: rhythm.inputs,
                positionMs: position,
                onScrubStart: { position in
                    controller.beginScrub()
                    controller.scrub(to: position)
                },
                onScrub: { controller.scrub(to: $0) },
                onScrubEnd: { controller.endScrub() },
                enabled: enabled
            )
        }
        PreviewTimeline(controller: controller, active: active) { position, playing in
            ChuniChartRhythmTimeline(data: rhythm, positionMs: position,
                                     speedScale: speedScale, isPlaying: playing)
        }
    }
}

struct ChuniPlayerArt {
    var trophy: Collectible?
    var plate: CGImage?
    var character: CGImage?

    nonisolated static func image(_ path: String?) async -> CGImage? {
        guard let path, let url = URL(string: path),
              let file = try? await CollectibleImages.shared.file(url) else { return nil }
        return UIImage(contentsOfFile: file.path(percentEncoded: false))?.cgImage
    }
}
