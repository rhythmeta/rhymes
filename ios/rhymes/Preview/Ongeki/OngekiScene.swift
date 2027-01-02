import Foundation
import Shared

/// Prepared off the main thread, then used by one visible Metal layer at a time.
nonisolated final class OngekiScene: @unchecked Sendable {
    struct Request: @unchecked Sendable {
        let preview: PreviewData.Ongeki
        let art: OngekiArt?
        let jacket: Data?
    }
    let art: OngekiArt
    let stage: IosOngekiStage
    let normal: OngekiInputs
    let mirrored: OngekiInputs
    let aspectRatio: CGFloat
    let level: String
    let difficulty: String
    let battlePoint = Int.random(in: 17000..<19000)

    init(_ request: Request) throws {
        let preview = request.preview
        art = try request.art ?? OngekiArt(jacketData: request.jacket)
        stage = try IosOngekiStage(data: preview, textures: art.indices)
        aspectRatio = CGFloat(stage.aspectRatio)
        normal = OngekiInputs(data: preview, mirror: false)
        mirrored = OngekiInputs(data: preview, mirror: true)
        level = preview.sheet.levelLabel ?? ""
        difficulty = preview.sheet.difficulty.lowercased()
    }
}

nonisolated enum PreviewStageArt: Sendable {
    case chuni(ChuniChartArt)
    case ongeki(OngekiScene)

    var scene: OngekiScene? {
        if case let .ongeki(scene) = self { return scene }
        return nil
    }
}
