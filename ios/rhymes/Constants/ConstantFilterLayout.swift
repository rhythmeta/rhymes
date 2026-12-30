import CoreGraphics
import Foundation

nonisolated struct ConstantFilterLayout {
    struct Run {
        let x: CGFloat
        let text: String
        let weight: Int
    }
    let lines: [[Run]]
    var headerHeight: CGFloat { lines.isEmpty ? 248 : 304 + CGFloat(lines.count - 1) * 19 }

    init(_ document: ConstantPoster) {
        var typography = B50ExportTypography()
        func width(_ value: String, _ weight: Int, _ size: CGFloat = 10) -> CGFloat {
            typography.measure(value, size: size, weight: weight, tracking: 0)
        }
        let left = max(127, 68 + width(L10n.text("筛选谱面"), 650, 11))
        var rows: [[Run]] = []
        if document.mai {
            var current = ""
            for part in document.filters {
                for item in (part.value.isEmpty ? part.label : part.value).components(separatedBy: " / ") {
                    let next = current.isEmpty ? item : current + "  /  " + item
                    if !current.isEmpty && width(next, 500) > 1230 {
                        rows.append([Run(x: left, text: current, weight: 500)])
                        current = item
                    } else { current = next }
                }
            }
            if !current.isEmpty { rows.append([Run(x: left, text: current, weight: 500)]) }
        } else {
            var x = left
            var row: [Run] = []
            for part in document.filters {
                let label = part.label + (part.value.isEmpty ? "" : "：")
                let advance = width(label, 500)
                if !row.isEmpty && x + advance > 1416 {
                    rows.append(row)
                    row = []
                    x = left
                }
                row.append(Run(x: x, text: label, weight: 500))
                x += advance
                if !part.value.isEmpty {
                    row.append(Run(x: x, text: part.value, weight: 600))
                    x = min(1416, x + width(part.value, 600))
                }
                x += 28
            }
            if !row.isEmpty { rows.append(row) }
        }
        lines = rows
    }
}
