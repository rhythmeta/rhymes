import Foundation
@preconcurrency import CoreML
@preconcurrency import Vision
@preconcurrency import UIKit

nonisolated enum MLDistinguishProcessor {
    static func classifySynchronously(_ image: UIImage, visionModel: VNCoreMLModel?) -> MaimaiImageType {
        guard let cgImage = image.cgImage, let visionModel else {
            return .unknown
        }

        let request = VNCoreMLRequest(model: visionModel)
        request.imageCropAndScaleOption = .scaleFit
        let handler = VNImageRequestHandler(cgImage: cgImage, orientation: .up, options: [:])

        do {
            try handler.perform([request])

            if let results = request.results as? [VNClassificationObservation], let topResult = results.first {
                let label = topResult.identifier.lowercased()
                if label == "score" {
                    return .score
                } else if label == "choose" {
                    return .choose
                }
            }
        } catch { return .unknown }

        return .unknown
    }
}

/// Enum representing the recognized image type
nonisolated enum MaimaiImageType: String, Sendable {
    case score
    case choose
    case unknown
}
