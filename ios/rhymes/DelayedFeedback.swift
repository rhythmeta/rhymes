import SwiftUI

/// Keep the original control in place for short operations.
struct DelayedFeedback<Content: View>: View {
    let active: Bool
    @ViewBuilder let content: (Bool) -> Content
    @State private var elapsed = false

    var body: some View {
        ZStack { content(active && elapsed) }
            .task(id: active) {
                elapsed = false
                guard active else { return }
                do { try await Task.sleep(for: .milliseconds(300)) } catch { return }
                elapsed = true
            }
    }
}
