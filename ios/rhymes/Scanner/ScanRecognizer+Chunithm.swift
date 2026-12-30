import CoreML
import Foundation
import Shared
import Vision

extension ScanRecognizer {
    func chuniFields(_ image: CGImage, china: Bool, songMode: Bool, boxes: inout [RecognizedBox]) throws -> [ScanObservation] {
        let channels = songMode ? 5 : 10
        let detector = try model(songMode ? "SongDetector" : "ScoreDetector")
        let boxed = try letterbox(image)
        guard let constraint = detector.modelDescription.inputDescriptionsByName["image"]?.imageConstraint else {
            throw ScannerFailure.modelContract
        }
        let input = try MLFeatureValue(cgImage: boxed, constraint: constraint)
        let output = try detector.prediction(from: MLDictionaryFeatureProvider(dictionary: ["image": input]))
        guard let name = output.featureNames.first,
              let raw = output.featureValue(for: name)?.multiArrayValue,
              raw.shape.count == 3, raw.shape[0].intValue == 1, raw.shape[1].intValue == channels else {
            throw ScannerFailure.modelContract
        }
        let count = raw.shape[2].intValue
        let values = KotlinFloatArray(size: Int32(channels * count))
        let strides = raw.strides.map(\.intValue)
        if raw.dataType == .float32 {
            let pointer = raw.dataPointer.assumingMemoryBound(to: Float.self)
            for channel in 0..<channels {
                for index in 0..<count { values.set(index: Int32(channel * count + index), value: pointer[channel * strides[1] + index * strides[2]]) }
            }
        } else {
            for channel in 0..<channels {
                for index in 0..<count { values.set(index: Int32(channel * count + index), value: raw[[0, NSNumber(value: channel), NSNumber(value: index)]].floatValue) }
            }
        }
        let detections = songMode
            ? ScoreDetection.shared.decodeTitle(values: values, channels: Int32(channels), count: Int32(count), sourceWidth: Int32(image.width), sourceHeight: Int32(image.height))
            : ScoreDetection.shared.decode(values: values, channels: Int32(channels), count: Int32(count), sourceWidth: Int32(image.width), sourceHeight: Int32(image.height))

        var observations: [ScanObservation] = []
        for detection in detections {
            try Task.checkCancellation()
            let b = ScoreDetection.shared.cropBox(detection: detection)
            let rect = CGRect(x: Double(b.x) * Double(image.width), y: Double(b.y) * Double(image.height),
                width: Double(b.width) * Double(image.width), height: Double(b.height) * Double(image.height)).integral
                .intersection(CGRect(x: 0, y: 0, width: image.width, height: image.height))
            guard let crop = image.cropping(to: rect) else { continue }
            let ocrImage = try enlarge(crop)
            let request = VNRecognizeTextRequest()
            request.recognitionLevel = .accurate
            request.usesLanguageCorrection = false
            request.recognitionLanguages = china ? ["zh-Hans", "en-US", "ja-JP"] : ["ja-JP", "en-US", "zh-Hans"]
            request.minimumTextHeight = 0
            try VNImageRequestHandler(cgImage: ocrImage).perform([request])
            let text = (request.results ?? []).sorted { $0.boundingBox.midY > $1.boundingBox.midY }
                .compactMap { $0.topCandidates(1).first?.string }.joined(separator: "\n")
            let box = detection.box
            boxes.append(RecognizedBox(label: detection.field, confidence: detection.confidence, rect: CGRect(x: Double(box.x), y: Double(box.y),
                width: Double(box.width), height: Double(box.height))))
            observations.append(ScanObservation(field: detection.field, text: text, confidence: detection.confidence, box: box))
        }
        return observations
    }

    private func context(width: Int, height: Int) throws -> CGContext {
        guard let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8,
            bytesPerRow: width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { throw ScannerFailure.invalidImage }
        context.interpolationQuality = .high
        return context
    }

    private func letterbox(_ image: CGImage) throws -> CGImage {
        let n = Int(ScoreDetection.shared.inputSize)
        let fit = ScoreDetection.shared.letterbox(width: Int32(image.width), height: Int32(image.height))
        let ctx = try context(width: n, height: n)
        ctx.setFillColor(CGColor(gray: 114.0 / 255.0, alpha: 1)); ctx.fill(CGRect(x: 0, y: 0, width: n, height: n))
        // CGContext y is bottom-up; shared box coordinates are top-down.
        ctx.draw(image, in: CGRect(x: Int(fit.left), y: n - Int(fit.top) - Int(fit.height), width: Int(fit.width), height: Int(fit.height)))
        guard let output = ctx.makeImage() else { throw ScannerFailure.invalidImage }
        return output
    }

    private func enlarge(_ image: CGImage) throws -> CGImage {
        let scale = max(1, min(4, min(96.0 / Double(image.height), 2300.0 / Double(image.width))))
        let w = Int((Double(image.width) * scale).rounded()), h = Int((Double(image.height) * scale).rounded())
        let ctx = try context(width: w + 24, height: h + 24)
        ctx.setFillColor(CGColor(gray: 1, alpha: 1)); ctx.fill(CGRect(x: 0, y: 0, width: w + 24, height: h + 24))
        ctx.draw(image, in: CGRect(x: 12, y: 12, width: w, height: h))
        guard let result = ctx.makeImage() else { throw ScannerFailure.invalidImage }
        return result
    }
}
