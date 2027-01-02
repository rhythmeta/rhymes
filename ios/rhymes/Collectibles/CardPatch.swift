import Foundation
import UIKit

// The first 10,000 little-endian offsets are indexed by card ID minus 100000.
// Map the file so opening a detail page only reads that card's four regions.
nonisolated struct CardPatch: Identifiable {
    let id: Int32
    let x: CGFloat
    let y: CGFloat
    let image: UIImage

    static func load(_ id: Int32) async -> [CardPatch] {
        await Task.detached(priority: .userInitiated) {
            guard (100000..<110000).contains(id),
                  let url = Bundle.main.url(forResource: "cards", withExtension: "pack"),
                  let data = try? Data(contentsOf: url, options: .alwaysMapped), data.count >= 40000 else { return [] }
            return data.withUnsafeBytes { (raw: UnsafeRawBufferPointer) -> [CardPatch] in
                func uint32(_ at: Int) -> Int { Int(raw.loadUnaligned(fromByteOffset: at, as: UInt32.self)) }
                func uint16(_ at: Int) -> CGFloat { CGFloat(raw.loadUnaligned(fromByteOffset: at, as: UInt16.self)) }
                var offset = uint32(Int(id - 100000) * 4)
                guard offset > 0 else { return [] }
                var result: [CardPatch] = []
                for index in 0..<4 {
                    guard offset + 8 <= raw.count else { return [] }
                    let x = uint16(offset) - 24, y = uint16(offset + 2) - 21
                    let length = uint32(offset + 4)
                    offset += 8
                    if length == 0 { continue }
                    guard offset + length <= raw.count,
                          let image = UIImage(data: data.subdata(in: offset..<(offset + length))) else { return [] }
                    result.append(CardPatch(id: Int32(index), x: x, y: y, image: image))
                    offset += length
                }
                return result
            }
        }.value
    }
}
