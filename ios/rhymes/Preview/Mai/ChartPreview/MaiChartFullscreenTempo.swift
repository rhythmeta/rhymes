import SwiftUI

/// Same readout and tempo-change flash as the inline stage, anchored to the screen.
struct MaiChartFullscreenTempo: View {
    let scene: MaiChartSceneGraph
    let controller: PreviewPlayback
    let side: CGFloat
    @State private var flash = MaiBpmChangeFlash()

    var body: some View {
        let position = controller.positionMs
        Canvas { graphics, _ in
            let canvas = MaiChartCanvas(graphics: graphics, logicalSize: side)
            let context = MaiRenderContext(canvas: canvas, logicalSize: Float(side), centerX: 0, centerY: 0,
                                        radius: Float(side * 0.45), config: MaiChartRenderConfig())
            let beat = scene.timeline.beatFromMs(position)
            let bpm = scene.timeline.bpmAtBeat(beat)
            MaiStagePainter(context).renderBpmDisplay(
                currentBpm: bpm, currentBeats: beat, divisor: scene.timeline.divisorAtBeat(beat),
                keysPerSecond: MaiChartKeyDensity.keysPerSecond(scene.keyPressTimes, currentTimeMs: position),
                bpmFlashColor: flash.color(forBpm: bpm, isPlaying: controller.isPlaying,
                                              baseColor: MaiChartConstants.Colors.white),
                inset: 0
            )
        }
        .allowsHitTesting(false)
    }
}
