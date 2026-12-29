import SwiftUI

/// Keep clock observation inside the visible strip, away from the settings cards.
struct PreviewTimeline<Content: View>: View {
    let controller: PreviewPlayback
    let active: Bool
    @ViewBuilder let content: (Double, Bool) -> Content
    @State private var visible = false

    var body: some View {
        let drawing = active && visible
        content(drawing ? controller.positionMs : 0, drawing && controller.isPlaying)
            .onScrollVisibilityChange(threshold: 0.001) { visible = $0 }
    }
}

nonisolated extension Array {
    /// Skip the sorted prefix that has already left the rhythm lane.
    func timelineSuffix(skipping before: (Element) -> Bool) -> ArraySlice<Element> {
        var low = 0
        var high = count
        while low < high {
            let mid = (low + high) / 2
            if before(self[mid]) { low = mid + 1 } else { high = mid }
        }
        return self[low...]
    }

    /// A long hold can end after many later notes. Prefix maxima keep the
    /// search ordered while retaining every tail that crosses the playhead.
    func timelineEnds(_ endTime: (Element) -> Double) -> [Double] {
        var end = -Double.infinity
        return map { item in
            end = Swift.max(end, endTime(item))
            return end
        }
    }
}
