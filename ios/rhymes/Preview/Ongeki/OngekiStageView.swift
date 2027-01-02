import SwiftUI

struct OngekiStageView: UIViewRepresentable {
    let scene: OngekiScene
    let settings: ChuniChartPreviewSettings
    let time: Float
    let scale: Float
    let active: Bool

    final class Coordinator {
        var renderer: OngekiMetalRenderer?
        var frame: OngekiStageView?

        func redraw(_ view: ChuniChartMetalView) {
            guard let frame, frame.active, view.window != nil else { return }
            view.syncDrawableSize()
            renderer?.draw(layer: view.metalLayer, stage: frame.scene.stage, time: frame.time,
                           settings: frame.settings, scale: frame.scale)
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> ChuniChartMetalView {
        let view = ChuniChartMetalView()
        view.metalLayer.device = scene.art.device
        let coordinator = context.coordinator
        coordinator.renderer = OngekiMetalRenderer(art: scene.art)
        view.onNeedsRedraw = { [weak view, weak coordinator] in
            if let view { coordinator?.redraw(view) }
        }
        return view
    }

    func updateUIView(_ view: ChuniChartMetalView, context: Context) {
        context.coordinator.frame = self
        context.coordinator.redraw(view)
    }
}
