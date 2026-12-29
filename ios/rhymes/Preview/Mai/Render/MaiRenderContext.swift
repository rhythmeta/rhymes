import CoreGraphics
import Foundation

/// Canvas geometry for one frame. Mirrors the reference `MaiRenderContext`: the judgment ring radius
/// is the single scale unit, so every ratio in `MaiChartConstants` multiplies this value.
nonisolated final class MaiRenderContext {
    var canvas: MaiChartCanvas
    var logicalSize: Float
    var centerX: Float
    var centerY: Float
    var radius: Float
    var config: MaiChartRenderConfig

    init(canvas: MaiChartCanvas, logicalSize: Float, centerX: Float, centerY: Float, radius: Float,
         config: MaiChartRenderConfig) {
        self.canvas = canvas
        self.logicalSize = logicalSize
        self.centerX = centerX
        self.centerY = centerY
        self.radius = radius
        self.config = config
    }
}
