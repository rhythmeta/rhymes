import SwiftUI
import zlib

nonisolated struct PartnerAnimation: Sendable {
    struct Layer: Sendable {
        let image: CGImage
        let glow: Bool
        let opacity: Double
        let transform: CGAffineTransform
    }

    let center: CGPoint
    let size: CGSize
    let clips: [[[Layer]]]

    @concurrent static func load(_ path: String) async throws -> Self {
        let invalid = CocoaError(.fileReadCorruptFile)
        guard let stream = gzopen(path, "rb") else { throw invalid }
        defer { gzclose(stream) }
        var buffer = [UInt8](repeating: 0, count: 65536)
        var data = Data()
        while true {
            try Task.checkCancellation()
            let count = buffer.withUnsafeMutableBytes { bytes in
                gzread(stream, bytes.baseAddress, UInt32(bytes.count))
            }
            guard count >= 0, data.count + Int(count) <= 32_000_000 else { throw invalid }
            if count == 0 { break }
            data.append(contentsOf: buffer.prefix(Int(count)))
        }
        var offset = 0
        func read<T: FixedWidthInteger>(_ type: T.Type) throws -> T {
            let length = MemoryLayout<T>.size
            guard offset + length <= data.count else { throw invalid }
            defer { offset += length }
            return data.withUnsafeBytes { $0.loadUnaligned(fromByteOffset: offset, as: type).bigEndian }
        }
        func number() throws -> CGFloat {
            let value = Float(bitPattern: try read(UInt32.self))
            guard value.isFinite else { throw invalid }
            return CGFloat(value)
        }
        guard try read(UInt32.self) == 0x52485031 else { throw invalid }
        let left = try number(), bottom = try number(), right = try number(), top = try number()
        guard right > left, top > bottom else { throw invalid }
        let count = Int(try read(UInt16.self))
        guard (1...256).contains(count) else { throw invalid }
        var images: [CGImage] = []
        var pixels = 0
        for _ in 0..<count {
            let length = Int(try read(UInt32.self))
            guard (1...4_000_000).contains(length), offset + length <= data.count,
                  let image = UIImage(data: data.subdata(in: offset..<(offset + length)))?.cgImage else { throw invalid }
            guard image.height > 0, image.width > 0,
                  image.width <= (16_000_000 - pixels) / image.height else { throw invalid }
            pixels += image.width * image.height
            images.append(image)
            offset += length
        }
        var layers = 0
        var clips: [[[Layer]]] = []
        for _ in 0..<6 {
            let frames = Int(try read(UInt16.self))
            guard (1...1800).contains(frames) else { throw invalid }
            var clip: [[Layer]] = []
            for _ in 0..<frames {
                let count = Int(try read(UInt16.self))
                layers += count
                guard layers <= 100_000 else { throw invalid }
                var pose: [Layer] = []
                for _ in 0..<count {
                    let slot = Int(try read(UInt16.self))
                    guard slot & 0x7fff < images.count else { throw invalid }
                    let opacity = Double(try read(UInt8.self)) / 255
                    let a = try number(), c = try number(), x = try number()
                    let b = try number(), d = try number(), y = try number()
                    pose.append(Layer(image: images[slot & 0x7fff], glow: slot & 0x8000 != 0, opacity: opacity,
                                      transform: CGAffineTransform(a: a, b: b, c: c, d: d, tx: x, ty: y)))
                }
                clip.append(pose)
            }
            clips.append(clip)
        }
        guard offset == data.count else { throw invalid }
        return Self(center: CGPoint(x: (left + right) / 2, y: -(bottom + top) / 2),
                    size: CGSize(width: right - left, height: top - bottom), clips: clips)
    }
}

struct PartnerPortrait<Bubble: View>: View {
    let animation: PartnerAnimation
    let speak: () -> Void
    @ViewBuilder let bubble: () -> Bubble
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var motion = 0
    @State private var start = Date.now
    private let sequences = [[], [1], [2, 3, 3, 4], [5]]

    var body: some View {
        Button {
            play((1...3).filter { $0 != motion }.randomElement() ?? 1)
            speak()
        } label: {
            TimelineView(.animation(minimumInterval: 1 / 30, paused: reduceMotion && motion == 0)) { time in
                let frame = pose(at: time.date)
                Canvas { context, bounds in
                    let scale = min(bounds.width / animation.size.width, bounds.height / animation.size.height)
                    context.translateBy(x: bounds.width / 2, y: bounds.height / 2)
                    context.scaleBy(x: scale, y: scale)
                    context.translateBy(x: -animation.center.x, y: -animation.center.y)
                    for layer in frame {
                        var canvas = context
                        canvas.concatenate(layer.transform)
                        canvas.opacity = layer.opacity
                        canvas.blendMode = layer.glow ? .screen : .normal
                        let image = Image(decorative: layer.image, scale: 1)
                        canvas.draw(image, in: CGRect(x: 0, y: 0, width: layer.image.width, height: layer.image.height))
                    }
                }
            }.frame(height: 312).contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityLabel("随机动作和语音")
        .overlay(alignment: .bottomTrailing, content: bubble)
        Picker("动作", selection: Binding(get: { motion }, set: play)) {
            Text("待机").tag(0)
            Text("欢迎").tag(1)
            Text("开心").tag(2)
            Text("难过").tag(3)
        }
        .pickerStyle(.segmented)
        .task(id: start) {
            guard motion != 0 else { return }
            let count = sequences[motion].reduce(0) { $0 + animation.clips[$1].count }
            try? await Task.sleep(for: .seconds(Double(count) / 30))
            if !Task.isCancelled { play(0) }
        }
    }

    private func play(_ index: Int) {
        motion = index
        start = .now
    }

    private func pose(at date: Date) -> [PartnerAnimation.Layer] {
        var tick = max(0, Int(date.timeIntervalSince(start) * 30))
        for index in sequences[motion] {
            let clip = animation.clips[index]
            if tick < clip.count { return clip[tick] }
            tick -= clip.count
        }
        return animation.clips[0][tick % animation.clips[0].count]
    }
}
