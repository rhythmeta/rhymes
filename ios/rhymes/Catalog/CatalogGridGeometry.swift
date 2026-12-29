import CoreGraphics
import Foundation

/// Five centered slots move continuously. At the midpoint only their song assignments change.
struct CatalogGridGeometry {
    let width: Double
    let count: Int
    let zoom: Double

    var columns: Int { zoom < 0.5 ? 5 : 3 }
    var smallPitch: Double { (width + 4) / 5 }
    var largePitch: Double { (width + 8) / 3 }
    var pitch: Double { smallPitch + (largePitch - smallPitch) * zoom }
    var gap: Double { 4 + 4 * zoom }
    var size: Double { pitch - gap }
    var baseSize: Double { columns == 5 ? smallPitch - 4 : largePitch - 8 }
    var radius: Double { 10 + 4 * zoom }
    var rowCount: Int { (count + columns - 1) / columns }
    var height: Double { max(0, Double(rowCount) * pitch - gap) }

    func center(row: Int, slot: Int) -> CGPoint {
        CGPoint(x: width / 2 + Double(slot - 2) * pitch, y: Double(row) * pitch + size / 2)
    }

    func visibleRows(top: Double, height: Double) -> Range<Int> {
        let start = max(0, Int(floor(top / pitch)) - 2)
        let end = min(rowCount, max(0, Int(ceil((top + height) / pitch))) + 2)
        return min(start, end)..<end
    }
}
