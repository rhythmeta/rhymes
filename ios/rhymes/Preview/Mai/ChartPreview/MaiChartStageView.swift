import Shared
import SwiftUI

/// The arcade stage: renders one frame of the chart with `MaiChartRenderer` inside a 1:1 square.
struct MaiChartStageView: View {
    let scene: MaiChart
    let renderConfig: MaiChartRenderConfig
    let controller: PreviewPlayback
    let coverImage: MaiChartImage?
    let sensorImage: MaiChartImage?
    let speedBoostActive: Bool

    @State private var renderer = MaiChartRenderer()

    var body: some View {
        // Reading the observable position here keeps the stage in sync when it is paused; while it
        // plays, the timeline schedule re-renders every display frame and the controller interpolates.
        let pausedPosition = controller.positionMs
        TimelineView(.animation(paused: !controller.isPlaying)) { _ in
            Canvas(opaque: true) { context, size in
                // Canvas coordinates are already in SwiftUI points. Rendering at
                // displayScale here multiplies the work by roughly 4x on Retina
                // devices and makes chart playback stutter.
                let side = Float(min(size.width, size.height))
                guard side > 0 else { return }
                let chartCanvas = MaiChartCanvas(graphics: context, logicalSize: CGFloat(side))
                let positionMs = controller.isPlaying ? controller.currentPositionMs() : pausedPosition
                renderer.render(
                    canvas: chartCanvas,
                    sizePx: side,
                    scene: scene,
                    currentBeats: scene.timeline.beatFromMs(ms: positionMs),
                    config: renderConfig,
                    isPlaying: controller.isPlaying,
                    background: coverImage,
                    sensorImage: sensorImage,
                    speedMultiplier: speedBoostActive ? MaiChartPreviewTiming.boostSpeed : 1
                )
            }
        }
        .background(.black)
    }
}

/// Timing constants shared by the preview page and its stage.
nonisolated enum MaiChartPreviewTiming {
    /// Holding the stage plays at 1.5x the user's speed; releasing returns to the setting.
    static let boostSpeed = 1.5
}
