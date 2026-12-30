import QuartzCore
import Shared
import SwiftUI
import UIKit

/// The CHUNITHM play stage.
///
/// Fills whatever frame the caller gives it (callers apply the 16:9 aspect ratio). The Metal
/// layer draws the stage image, field, dividers, notes, ribbons and hit effects; a SwiftUI Canvas
/// overlay draws the HUD from the decoded HUD art. `controller.currentPositionMs()` is the
/// displayed time while playing, and `TimelineView(.animation(paused:))` requests one redraw per
/// display frame while playback runs.
struct ChuniChartStageView: View {
    let chart: PreviewChart
    let art: ChuniChartArt
    let settings: ChuniChartPreviewSettings
    let controller: PreviewPlayback
    let playerName: String
    let playerTitle: String
    let playerArt: ChuniPlayerArt
    let playerRating: Double
    var active = true

    var body: some View {
        GeometryReader { geometry in
            // Keep the Metal layer and textures alive while scrolled off screen.
            // During playback only the display clock drives the stage.
            let playing = active && controller.isPlaying
            let pausedPosition = active && !playing ? controller.positionMs : 0
            let boost = max(1, Float(controller.speedBoost))
            let scale = settings.speedScale(actualRate: settings.rate * boost)
            TimelineView(.animation(paused: !playing)) { _ in
                let positionMs = playing ? controller.currentPositionMs() : pausedPosition
                let now = Float(max(positionMs, 0))
                let combo = Int(chart.comboAt(ms: now))
                let score = Int(chart.scoreAt(combo: Int32(combo)))
                let hudState = ChuniChartHudState(
                    version: chart.version, stars: chart.stars?.intValue ?? 0,
                    title: chart.title,
                    artist: chart.artist,
                    level: chart.level,
                    difficulty: Int(chart.difficulty),
                    speedRow: settings.speedRow,
                    mirror: settings.mirror,
                    combo: combo,
                    score: score,
                    playerName: playerName,
                    playerRating: playerRating, plate: playerArt.plate, character: playerArt.character
                )
                ZStack {
                    ChuniChartMetalStageView(
                        chart: chart,
                        art: art,
                        settings: settings,
                        positionMs: positionMs,
                        scale: scale,
                        active: active
                    )
                    ChuniChartHudOverlay(hud: art.hud, jacket: art.jacket, state: hudState)
                        .equatable()
                }
            }
            // Keep scrolling independent of the display clock and the Metal frame.
            if active, geometry.size.width > 0, let rect = art.hud.titleBounds {
                let unit = geometry.size.width / 1920
                ChuniTitleRibbon(item: playerArt.trophy, text: playerTitle, preview: true)
                    .frame(width: rect.width * unit, height: rect.height * unit)
                    .position(x: rect.midX * unit, y: rect.midY * unit)
                    .allowsHitTesting(false)
            }
        }
        .background(Color.black)
    }
}

// MARK: - Metal stage

private struct ChuniChartMetalStageView: UIViewRepresentable {
    let chart: PreviewChart
    let art: ChuniChartArt
    let settings: ChuniChartPreviewSettings
    let positionMs: Double
    let scale: Float
    let active: Bool

    final class Coordinator {
        struct RenderRequest {
            let chart: PreviewChart
            let settings: ChuniChartPreviewSettings
            let positionMs: Double
            let scale: Float
        }

        var renderer: ChuniChartMetalRenderer?
        var artRef: ChuniChartArt?
        private var request: RenderRequest?
        private var deferredRedrawScheduled = false

        func store(_ request: RenderRequest?) {
            self.request = request
        }

        /// Draws the last requested frame when the layer has a non-zero drawable size. Returns
        /// false when nothing could be drawn yet (no request, or the view is still unlaid-out).
        @discardableResult
        func renderLastFrame(in view: ChuniChartMetalView) -> Bool {
            let drawableSize = view.metalLayer.drawableSize
            guard let renderer, let request,
                  drawableSize.width >= 1, drawableSize.height >= 1 else { return false }
            renderer.render(
                in: view.metalLayer,
                chart: request.chart,
                now: Float(max(request.positionMs, 0)),
                settings: request.settings,
                scale: request.scale
            )
            return true
        }

        /// Re-renders the last requested frame, e.g. after layout or window attachment. When the
        /// view still has no drawable size (a paused `TimelineView` will not call `updateUIView`
        /// again), one main-queue retry is scheduled.
        func redraw(in view: ChuniChartMetalView) {
            view.syncDrawableSize()
            if renderLastFrame(in: view) { return }
            scheduleDeferredRedraw(in: view)
        }

        private func scheduleDeferredRedraw(in view: ChuniChartMetalView) {
            guard !deferredRedrawScheduled else { return }
            deferredRedrawScheduled = true
            Task { @MainActor [weak self, weak view] in
                guard let self, let view else { return }
                self.deferredRedrawScheduled = false
                view.syncDrawableSize()
                _ = self.renderLastFrame(in: view)
            }
        }
    }

    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    func makeUIView(context: Context) -> ChuniChartMetalView {
        let view = ChuniChartMetalView()
        let coordinator = context.coordinator
        coordinator.artRef = art
        if let renderer = ChuniChartMetalRenderer(art: art) {
            coordinator.renderer = renderer
            view.metalLayer.device = renderer.device
        }
        // The paused TimelineView will not call updateUIView again, so layout changes and window
        // attachment must be able to redraw the last requested frame themselves.
        view.onNeedsRedraw = { [weak view, weak coordinator] in
            guard let view, let coordinator else { return }
            coordinator.redraw(in: view)
        }
        return view
    }

    func updateUIView(_ uiView: ChuniChartMetalView, context: Context) {
        let coordinator = context.coordinator
        guard active else { coordinator.store(nil); return }
        if coordinator.artRef !== art {
            coordinator.artRef = art
            coordinator.renderer = ChuniChartMetalRenderer(art: art)
            uiView.metalLayer.device = coordinator.renderer?.device
        }
        coordinator.store(
            Coordinator.RenderRequest(
                chart: chart, settings: settings, positionMs: positionMs, scale: scale
            )
        )
        // First calls can arrive before the backing layer has a drawable size; keep the request
        // and retry on the next main-queue turn / from layoutSubviews / didMoveToWindow.
        coordinator.redraw(in: uiView)
    }
}

/// Hosts a `CAMetalLayer` directly so frames are rendered synchronously from `updateUIView`,
/// driven by the enclosing `TimelineView` (no display link or delegate isolation needed).
private final class ChuniChartMetalView: UIView {
    override static var layerClass: AnyClass { CAMetalLayer.self }

    /// Set by the representable to redraw the last requested frame after layout or attachment.
    var onNeedsRedraw: (() -> Void)?

    var metalLayer: CAMetalLayer {
        // swiftlint:disable:next force_cast
        layer as! CAMetalLayer
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        configure()
    }

    required init?(coder: NSCoder) {
        super.init(coder: coder)
        configure()
    }

    private func configure() {
        backgroundColor = .black
        isOpaque = true
        isUserInteractionEnabled = false
        metalLayer.isOpaque = true
        metalLayer.pixelFormat = .bgra8Unorm
        metalLayer.framebufferOnly = true
        metalLayer.contentsGravity = .resize
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if syncDrawableSize() { onNeedsRedraw?() }
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        // Once attached, the window's screen scale is available for a correct drawable size.
        if window != nil, syncDrawableSize() { onNeedsRedraw?() }
    }

    private var displayScale: CGFloat {
        if let window { return max(window.screen.scale, 1) }
        if traitCollection.displayScale > 0 { return traitCollection.displayScale }
        return max(contentScaleFactor, 1)
    }

    /// Returns true when the layer's drawable size or content scale changed.
    @discardableResult
    func syncDrawableSize() -> Bool {
        let scale = displayScale
        let width = bounds.width * scale
        let height = bounds.height * scale
        guard width >= 1, height >= 1 else { return false }
        let target = CGSize(width: width.rounded(), height: height.rounded())
        var changed = false
        if metalLayer.drawableSize != target {
            metalLayer.drawableSize = target
            changed = true
        }
        if metalLayer.contentsScale != scale {
            metalLayer.contentsScale = scale
            changed = true
        }
        return changed
    }
}

// MARK: - HUD overlay

private struct ChuniChartHudOverlay: View, Equatable {
    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.hud === rhs.hud && lhs.jacket === rhs.jacket && lhs.state == rhs.state
    }

    let hud: ChuniHudArt
    let jacket: CGImage?
    let state: ChuniChartHudState

    @State private var renderer: ChuniChartHudRenderer?
    @State private var boundHud: ObjectIdentifier?

    var body: some View {
        Canvas(opaque: false, rendersAsynchronously: false) { context, size in
            let active: ChuniChartHudRenderer
            if let renderer, boundHud == ObjectIdentifier(hud) {
                active = renderer
            } else {
                active = ChuniChartHudRenderer(hud: hud, jacket: jacket)
            }
            active.draw(in: context, size: size, state: state)
        }
        .allowsHitTesting(false)
        .onAppear { syncRenderer() }
        .onChange(of: ObjectIdentifier(hud)) { _, _ in syncRenderer() }
        .onChange(of: jacket.map { ObjectIdentifier($0) }) { _, _ in syncRenderer() }
    }

    private func syncRenderer() {
        renderer = ChuniChartHudRenderer(hud: hud, jacket: jacket)
        boundHud = ObjectIdentifier(hud)
    }
}
