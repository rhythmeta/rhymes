import Shared
import UIKit

extension ScanRecognizer {
    func readMai(_ image: CGImage, matcher: MaiScanMatcher, photo: Bool, boxes: inout [RecognizedBox]) throws -> IosScanReading? {
        let upright = UIImage(cgImage: image)
        let mode = MLDistinguishProcessor.classifySynchronously(upright, visionModel: try vision(.distinguish))
        try Task.checkCancellation()
        if mode == .choose {
            let result = MLChooseProcessor.processSynchronously(upright, visionModel: try vision(.detector))
            matcher.choose(result, photo: photo)
        } else if mode == .score || photo {
            // The original photo importer attempts the score detector even for unknown images.
            let result = MLScoreProcessor.processSynchronously(upright, visionModel: try vision(.score))
            matcher.score(result, photo: photo)
        } else {
            matcher.miss()
        }
        return matcher.result(boxes: &boxes)
    }
}
