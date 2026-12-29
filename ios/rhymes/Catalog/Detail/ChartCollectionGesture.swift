import SwiftUI

struct ChartCollectionGesture: ViewModifier {
    let expanded: Bool
    @Binding var showingCollections: Bool

    func body(content: Content) -> some View {
        content
            .highPriorityGesture(
                LongPressGesture(minimumDuration: 0.2, maximumDistance: 2)
                    .onEnded { _ in showingCollections = true },
                including: expanded ? .subviews : .all
            )
            .sensoryFeedback(.impact(weight: .medium), trigger: showingCollections) { _, presented in
                presented && !expanded
            }
    }
}
