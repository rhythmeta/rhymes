import SwiftUI
import UIKit
import Shared

/// Fullscreen chart playback, drawn in place over the page so the chart, transport state and audio
/// session stay alive underneath. Fit the portrait ONGEKI or landscape CHUNITHM
/// stage to the screen without cropping, rotating the controls with the stage.
///
/// The parent owns the audio/playback controller and the shared `boosted` state; this view only
/// renders the stage, overlays, the revealed density timeline and the fullscreen gesture set.
struct ChuniChartFullscreenView: View {
    let chart: PreviewChart
    let art: PreviewStageArt
    let analysis: ChartAnalysis
    let inputs: OngekiInputs?
    let settings: ChuniChartPreviewSettings
    let controller: PreviewPlayback
    let playerName: String
    let playerTitle: String
    let playerArt: ChuniPlayerArt
    let playerRating: Double
    let audioPending: Bool
    let downloadProgress: ChartDownloadProgress?
    let boosted: Bool
    let toggle: () -> Void
    let boost: (Bool) -> Void
    let exit: () -> Void

    /// Rotation direction while the host is portrait, mirrored to the last landscape orientation
    /// the device reported, so the stage turns with the user rather than against them.
    @State private var reversed = UIDevice.current.orientation == .landscapeRight
    /// Incremented by every reveal; `0` means the fullscreen density timeline is hidden.
    @State private var revealCount = 0

    private var gesturesAllowed: Bool { !settings.disableFullscreenGestures }
    private var canInteract: Bool { gesturesAllowed && !audioPending }
    private var timelineVisible: Bool { gesturesAllowed && (revealCount != 0 || controller.isScrubbing) }

    var body: some View {
        GeometryReader { proxy in
            let safe = proxy.safeAreaInsets
            let size = CGSize(
                width: proxy.size.width + safe.leading + safe.trailing,
                height: proxy.size.height + safe.top + safe.bottom
            )
            let layout = ChuniChartFullscreenLayout(
                size: size,
                top: safe.top,
                bottom: safe.bottom,
                left: safe.leading,
                right: safe.trailing,
                reversed: reversed, portraitRatio: art.scene?.aspectRatio
            )
            let stageSize = layout.stageSize
            ZStack {
                ZStack {
                    Color.black
                    stage(size: stageSize)
                        .frame(width: stageSize.width, height: stageSize.height)
                }
                .modifier(PreviewGestures(
                    controller: controller,
                    enabled: canInteract,
                    toggle: toggle,
                    boost: boost,
                    reveal: reveal,
                    onSingleTap: toggleTimeline,
                    seekWidth: stageSize.width
                ))
            }
            .overlay(alignment: .bottom) {
                bottomBar(layout: layout)
            }
            .frame(width: layout.width, height: layout.height)
            .rotationEffect(.degrees(layout.rotation))
            .position(x: size.width / 2 - safe.leading, y: size.height / 2 - safe.top)
        }
        .background(.black, ignoresSafeAreaEdges: .all)
        .environment(\.colorScheme, .dark)
        .task(id: controller.isScrubbing ? 0 : revealCount) {
            guard revealCount != 0, !controller.isScrubbing else { return }
            do {
                try await Task.sleep(for: .milliseconds(ChuniChartPreviewTiming.timelineRevealMs))
            } catch {
                return
            }
            withAnimation(.easeOut(duration: 0.2)) { revealCount = 0 }
        }
        .task {
            let device = UIDevice.current
            device.beginGeneratingDeviceOrientationNotifications()
            defer { device.endGeneratingDeviceOrientationNotifications() }
            for await _ in NotificationCenter.default.notifications(named: UIDevice.orientationDidChangeNotification)
                where device.orientation.isLandscape {
                reversed = device.orientation == .landscapeRight
            }
        }
        .onDisappear { controller.endScrub() }
        .accessibilityAction(.escape, exit)
    }

    // MARK: - Stage

    private func stage(size: CGSize) -> some View {
        PreviewStageView(
            chart: chart,
            art: art,
            settings: settings,
            controller: controller,
            playerName: playerName,
            playerTitle: playerTitle, playerArt: playerArt,
            playerRating: playerRating
        )
        .frame(width: size.width, height: size.height)
        .background(Color.black)
        .overlay {
            ChuniChartPreviewStageOverlay(
                waitingForStage: false,
                waitingForAudio: audioPending,
                isPlaying: controller.isPlaying || controller.isScrubbing,
                onTogglePlay: { toggle() }
            )
        }
        .overlay(alignment: .bottomLeading) {
            if audioPending, revealCount == 0, !controller.isScrubbing,
               let progress = downloadProgress {
                ChuniChartMusicDownloadOverlay(progress: progress)
                    .padding(.leading, 12)
                    .padding(.bottom, 34)
            }
        }
        .overlay(alignment: .topTrailing) {
            if boosted {
                ChuniChartSpeedBoostBadge()
            }
        }
    }

    // MARK: - Bottom bar (revealed density timeline + exit button)

    private func bottomBar(layout: ChuniChartFullscreenLayout) -> some View {
        HStack(alignment: .bottom, spacing: 8) {
            if timelineVisible {
                ChuniChartDensityTimeline(
                    data: analysis.density, inputs: inputs,
                    positionMs: controller.positionMs,
                    onScrubStart: { position in
                        reveal()
                        controller.beginScrub()
                        controller.scrub(to: position)
                    },
                    onScrub: { position in controller.scrub(to: position) },
                    onScrubEnd: { controller.endScrub() },
                    enabled: canInteract,
                    onDarkBackground: true
                )
                .accessibilityIdentifier("chart-preview-fullscreen-density")
                .transition(.opacity)
            } else {
                Spacer(minLength: 0)
            }
            ChuniChartFullscreenButton(expanded: true, action: exit)
        }
        .padding(.leading, layout.leading)
        .padding(.trailing, layout.trailing)
        .padding(.bottom, 10 + layout.bottomInset)
        .background {
            if timelineVisible {
                LinearGradient(
                    colors: [.clear, .black.opacity(0.72), .black.opacity(0.9)],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .allowsHitTesting(false)
            }
        }
    }

    private func toggleTimeline() {
        guard canInteract, !controller.isScrubbing else { return }
        withAnimation(.easeOut(duration: 0.2)) {
            revealCount = revealCount == 0 ? 1 : 0
        }
    }

    private func reveal() {
        guard canInteract else { return }
        revealCount += 1
    }
}

/// The stage and its controls share a logical frame with safe-area-aware margins.
nonisolated struct ChuniChartFullscreenLayout {
    static let margin: CGFloat = 12
    let width: CGFloat
    let height: CGFloat
    let leading: CGFloat
    let trailing: CGFloat
    let rotation: Double
    let bottomInset: CGFloat

    private let ratio: CGFloat

    init(size: CGSize, top: CGFloat, bottom: CGFloat, left: CGFloat, right: CGFloat, reversed: Bool,
         portraitRatio: CGFloat? = nil) {
        ratio = portraitRatio ?? 16.0 / 9
        if portraitRatio != nil {
            let turn = size.width > size.height
            width = min(size.width, size.height)
            height = max(size.width, size.height)
            rotation = turn ? (reversed ? 90 : -90) : 0
            leading = Self.margin + (turn ? (reversed ? top : bottom) : left)
            trailing = Self.margin + (turn ? (reversed ? bottom : top) : right)
            bottomInset = turn ? (reversed ? left : right) : bottom
            return
        }
        let portrait = size.height > size.width
        width = max(size.width, size.height)
        height = min(size.width, size.height)
        rotation = portrait ? (reversed ? -90 : 90) : 0
        leading = Self.margin + (portrait ? (reversed ? bottom : top) : left)
        trailing = Self.margin + (portrait ? (reversed ? top : bottom) : right)
        bottomInset = portrait ? 0 : bottom
    }

    /// Largest stage fitted inside the logical frame without cropping.
    var stageSize: CGSize {
        let stageWidth = min(width, height * ratio)
        return CGSize(width: stageWidth, height: stageWidth / ratio)
    }
}
