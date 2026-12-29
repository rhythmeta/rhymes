import Shared
import SwiftUI

struct HomeProfileSwitcherOverlay: View {
    let source: Profile
    let sourceRating: Double?
    let selection: Profile?
    let selectionRating: Double?
    let options: [Profile]
    let cardFrame: CGRect
    let viewport: CGSize
    let selectionOffset: CGSize
    let isClosing: Bool
    @State private var reveal: CGFloat = 0
    @State private var flight: CGFloat = 0
    let drag: HomeProfileSwitcherDrag
    let onClose: () -> Void
    let onSelect: (Profile) -> Void
    let onFinished: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let placement = HomeProfileSwitcherPlacement(anchor: cardFrame, viewport: viewport)
        let opacity = Double(min(1, max(0, reveal)))
        let dimOpacity = colorScheme == .dark ? 0.60 : 0.30

        ZStack(alignment: .topLeading) {
            Button(action: onClose) {
                Rectangle().fill(.black.opacity(dimOpacity * opacity))
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .ignoresSafeArea()
            .accessibilityHidden(true)

            HomeProfileSwitcherOptions(
                profiles: options,
                placement: placement,
                sourceFrame: cardFrame,
                reveal: reveal,
                isClosing: isClosing,
                switchedID: selection?.id,
                drag: drag,
                onSelect: onSelect
            )

            PlayerCard(
                profile: source,
                rating: sourceRating,
                action: onClose,
                accessory: isClosing && selection == nil ? .switchProfile : .current,
                shadowOpacity: 0.02 + 0.14 * opacity
            )
            .frame(width: cardFrame.width)
            .offset(x: cardFrame.minX, y: cardFrame.minY)
            .accessibilityHint(Text("收起档案列表"))

            if let selection {
                HomeProfileFlyingCard(
                    progress: flight,
                    profile: selection,
                    rating: selectionRating,
                    launchOffset: selectionOffset,
                    destination: cardFrame,
                    reduceMotion: reduceMotion
                )
                .onAppear(perform: fly)
                .transition(.identity)
            }
        }
        .frame(width: viewport.width, height: viewport.height, alignment: .topLeading)
        // A List row can report window coordinates. Use the resolved overlay anchor
        // for both hit testing and the flight, including the navigation bar inset.
        .onChange(of: cardFrame, initial: true) { _, frame in drag.sourceFrame = frame }
        .accessibilityAction(.escape, onClose)
        .onAppear {
            guard !isClosing else { return }
            let animation: Animation = reduceMotion || placement.opensAbove
                ? .easeOut(duration: 0.2)
                : .spring(duration: 0.36, bounce: 0.16)
            withAnimation(animation) { reveal = 1 }
        }
        .onChange(of: isClosing) { _, closing in
            guard closing, selection == nil else { return }
            withAnimation(.easeInOut(duration: reduceMotion ? 0.14 : 0.22), completionCriteria: .removed) {
                reveal = 0
            } completion: { onFinished() }
        }
    }

    private func fly() {
        withAnimation(.easeInOut(duration: reduceMotion ? 0.14 : 0.20)) { reveal = 0 }
        withAnimation(.easeInOut(duration: reduceMotion ? 0.15 : 0.22), completionCriteria: .removed) {
            flight = 1
        } completion: { onFinished() }
    }
}
