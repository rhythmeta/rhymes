import CoreML
import Foundation
import ImageIO
import Shared
import UIKit
import Vision

nonisolated enum ScanFrame: Sendable {
    case camera(CGImage)
    case encoded(Data)

    func image(maimai: Bool) throws -> CGImage {
        switch self {
        case .camera(let image): return image
        case .encoded(let data):
            if maimai {
                guard let image = UIImage(data: data)?.normalized().cgImage else { throw ScannerFailure.invalidImage }
                return image
            }
            guard let source = CGImageSourceCreateWithData(data as CFData, nil),
                  let image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                    kCGImageSourceCreateThumbnailFromImageAlways: true,
                    kCGImageSourceCreateThumbnailWithTransform: true,
                    kCGImageSourceThumbnailMaxPixelSize: 2560,
                    kCGImageSourceShouldCacheImmediately: true
                  ] as CFDictionary) else { throw ScannerFailure.invalidImage }
            return image
        }
    }
}

// KMP catalog snapshots and results are immutable. The mutable matcher stays inside this actor.
nonisolated struct ScanSource: @unchecked Sendable, Equatable {
    let player: Profile
    let catalog: InstalledCatalog?
    let aliases: IosAliasIndex?
    let installation: ScanInstallation?
    let orientation: ScannerPhysicalOrientation
    let photo: Bool

    static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.player == rhs.player && lhs.catalog === rhs.catalog && lhs.aliases === rhs.aliases &&
            lhs.installation == rhs.installation && lhs.orientation == rhs.orientation && lhs.photo == rhs.photo
    }
}

nonisolated struct RecognizedBox: Sendable {
    let label: String
    let confidence: Float
    let rect: CGRect
}

nonisolated struct ScanOutput: @unchecked Sendable {
    var code: String?
    var reading: IosScanReading?
    var boxes: [RecognizedBox] = []
    var size = CGSize.zero
}

actor ScanRecognizer {
    private var source: ScanSource?
    private var mai: MaiScanMatcher?
    private var chuni: IosChuniScanner?
    private var models: [String: MLModel] = [:]
    private var visionModels: [ModelAsset: VNCoreMLModel] = [:]
    private var lastQR = Date.distantPast

    func model(_ name: String) throws -> MLModel {
        if let existing = models[name] { return existing }
        guard let directory = source?.installation?.directory else { throw ScannerFailure.modelMissing }
        let loaded = try MLModel(contentsOf: directory.appending(path: name + ".mlmodelc"))
        models[name] = loaded
        return loaded
    }

    func vision(_ asset: ModelAsset) throws -> VNCoreMLModel {
        if let existing = visionModels[asset] { return existing }
        let loaded = try VNCoreMLModel(for: model(asset.rawValue))
        visionModels[asset] = loaded
        return loaded
    }

    func read(_ frame: ScanFrame, input: ScanSource) throws -> ScanOutput {
        try Task.checkCancellation()
        if input != source || input.photo {
            if input.installation != source?.installation {
                models.removeAll()
                visionModels.removeAll()
            }
            source = input
            mai = nil
            chuni = nil
            if let catalog = input.catalog, input.installation != nil {
                if input.player.game == .maimai {
                    mai = MaiScanMatcher(profile: input.player, catalog: catalog, community: input.aliases)
                } else {
                    chuni = IosChuniScanner(profile: input.player, catalog: catalog)
                }
            }
        }
        let image = try frame.image(maimai: input.player.game == .maimai)
        var output = ScanOutput(size: CGSize(width: image.width, height: image.height))
        if input.photo || Date.now.timeIntervalSince(lastQR) >= 0.7 {
            lastQR = .now
            let qr = VNDetectBarcodesRequest()
            qr.symbologies = [.qr]
            try? VNImageRequestHandler(cgImage: image).perform([qr])
            for item in qr.results ?? [] {
                if let payload = item.payloadStringValue, let code = SgwcmaidCode.extract(payload) {
                    output.code = code
                    return output
                }
            }
        }
        if let mai {
            output.reading = try readMai(image, matcher: mai, photo: input.photo, boxes: &output.boxes)
        } else if let chuni {
            let china = input.player.server == .cn
            if input.orientation != .portrait || input.photo {
                let fields = try chuniFields(image, china: china, songMode: false, boxes: &output.boxes)
                if !input.photo || hasScoreFields(fields) {
                    output.reading = try chuni.chunithm(photo: input.photo, songMode: false, observations: fields)
                    return output
                }
                output.boxes.removeAll()
            }
            let fields = try chuniFields(image, china: china, songMode: true, boxes: &output.boxes)
            output.reading = try chuni.chunithm(photo: input.photo, songMode: true, observations: fields)
        }
        return output
    }

    private func hasScoreFields(_ fields: [ScanObservation]) -> Bool {
        let score = fields.first { $0.field == "score" }?.text ?? ""
        let difficulty = fields.first { $0.field == "difficulty" }?.text ?? ""
        return ScoreScanner.shared.parseScore(raw: score) != nil && ScoreScanner.shared.difficulty(raw: difficulty) != nil
    }
}
