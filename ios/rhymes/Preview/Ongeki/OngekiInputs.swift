import Shared
import SwiftUI

/// The ONGEKI legend describes input buttons. Bells and damage events have no button.
nonisolated final class OngekiInputs {
    static let labels = ["R", "G", "B", "Side L", "Side R", "Flick"]
    static let palette = [0xff3045, 0x19d95a, 0x249fff, 0x9945ff, 0xff35c9, 0xffa621].map {
        ChuniChartRGBAColor(rgb: UInt32($0))
    }

    struct Hold {
        let start: Double
        let end: Double
        let color: Color
        let row: Int
    }

    let buckets: [[Int]]
    let chords: [Double: [ChuniChartRGBAColor]]
    let holds: [Hold]
    let latestEnds: [Double]

    init(data: PreviewData.Ongeki, mirror: Bool) {
        let duration = Double(data.duration)
        let bucket = ChartDensityData.companion.BUCKET_MS
        var counts = Array(repeating: [Int](repeating: 0, count: Self.labels.count), count: Int(duration / bucket) + 1)
        var groups = [Double: [(Float, Int)]]()
        var tails = [Hold]()
        var rows = [Double: Int]()
        for case let key as Shared.Key in data.field.keys where key.t >= 0 && key.t <= data.duration {
            let button: Int
            switch key.type {
            case "FLK", "CFK": button = 5
            case "TAP", "CTP", "HLD", "CHD":
                switch key.lane.color(mirror: mirror) {
                case "grn": button = 1
                case "blu": button = 2
                case "vio": button = 3
                case "pur": button = 4
                default: button = 0
                }
            default: continue
            }
            let time = Double(key.t)
            counts[Int(time / bucket)][button] += 1
            groups[time, default: []].append((mirror ? -key.x : key.x, button))
            if key.end > key.t {
                tails.append(Hold(start: time, end: Double(key.end), color: Self.palette[button].color,
                                  row: rows[time, default: 0]))
                rows[time, default: 0] += 1
            }
        }
        buckets = counts
        chords = groups.mapValues { $0.sorted { $0.0 < $1.0 }.map { Self.palette[$0.1] } }
        holds = tails
        latestEnds = tails.timelineEnds { $0.end }
    }
}
