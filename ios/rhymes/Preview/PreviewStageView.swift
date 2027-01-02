import Shared
import SwiftUI

struct PreviewStageView: View {
    let chart: PreviewChart
    let art: PreviewStageArt
    let settings: ChuniChartPreviewSettings
    let controller: PreviewPlayback
    let playerName: String
    let playerTitle: String
    let playerArt: ChuniPlayerArt
    let playerRating: Double
    var active = true

    var body: some View {
        switch art {
        case .chuni(let art):
            ChuniChartStageView(chart: chart, art: art, settings: settings, controller: controller,
                playerName: playerName, playerTitle: playerTitle, playerArt: playerArt,
                playerRating: playerRating, active: active)
        case .ongeki(let scene):
            let playing = active && controller.isPlaying
            let position = active && !playing ? controller.positionMs : 0
            let scale = settings.speedScale(actualRate: settings.rate * Float(controller.speedBoost))
            TimelineView(.animation(paused: !playing)) { _ in
                let now = playing ? controller.currentPositionMs() : position
                OngekiStageView(scene: scene, settings: settings, time: Float(now), scale: scale, active: active)
            }
            .overlay {
                OngekiHeader(scene: scene, player: playerName, title: playerTitle,
                             rating: playerRating, artwork: playerArt, speed: settings.ongekiSpeed,
                             mirror: settings.mirror, controller: controller, active: active)
                OngekiSongText(song: chart.title, artist: chart.artist, ratio: scene.aspectRatio, active: active)
            }
            .id(ObjectIdentifier(scene))
        }
    }
}
