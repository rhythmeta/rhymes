import Shared
import SwiftUI

struct HomeProfileSwitcher<Content: View>: View {
    let player: Profile
    let profiles: [Profile]
    let rating: (Profile) -> Double?
    var allowsEditing = false
    let selectProfile: (Profile) -> Void
    @ViewBuilder let content: (AnyView) -> Content

    @State private var editing = false
    @State private var source: Profile?
    @State private var sourceRating: Double?
    @State private var selection: Profile?
    @State private var selectionOffset: CGSize = .zero
    @State private var isClosing = false
    @State private var presentation = UUID()
    @State private var longPressFeedback = false
    @State private var drag = HomeProfileSwitcherDrag()
    @GestureState private var isHolding = false

    var body: some View {
        let playerCard = PlayerCard(profile: player, rating: rating(player), action: cardAction,
                                    accessory: allowsEditing ? .disclosure : .none,
                                    switchAction: canSwitch ? { open() } : nil)
        let card = playerCard
            .simultaneousGesture(switcherGesture, isEnabled: canSwitch)
            .anchorPreference(key: HomeProfileCardAnchor.self, value: .bounds) { Optional($0) }
        return content(AnyView(card))
            .scrollDisabled(source != nil)
            .accessibilityHidden(source != nil)
            .overlayPreferenceValue(HomeProfileCardAnchor.self) { anchor in
                if let anchor, let source {
                    GeometryReader { proxy in
                        HomeProfileSwitcherOverlay(
                            source: source,
                            sourceRating: sourceRating,
                            selection: selection,
                            selectionRating: selection.flatMap(rating),
                            options: profiles.filter { $0.id != source.id },
                            cardFrame: proxy[anchor],
                            viewport: proxy.size,
                            selectionOffset: selectionOffset,
                            isClosing: isClosing,
                            drag: drag,
                            onClose: close,
                            onSelect: select,
                            onFinished: { [presentation] in finish(presentation) }
                        )
                    }
                    .transition(.identity)
                }
            }
            .coordinateSpace(.named(HomeProfileSwitcherDrag.coordinateSpace))
            .onChange(of: isHolding) { _, isHolding in
                if !isHolding { drag.setLocation(nil) }
            }
            .onChange(of: player.id) { _, id in
                if let source, id != source.id, id != selection?.id { close() }
            }
            .sensoryFeedback(.impact(weight: .medium), trigger: longPressFeedback)
            .sheet(isPresented: $editing) { ProfileEditor(player) }
            .onDisappear { finish(presentation) }
    }

    private var canSwitch: Bool { profiles.contains { $0.id != player.id } }

    private var switcherGesture: some Gesture {
        LongPressGesture()
            .sequenced(before: DragGesture(minimumDistance: 0, coordinateSpace: .named(HomeProfileSwitcherDrag.coordinateSpace)))
            .updating($isHolding) { value, isHolding, _ in
                if case .second(true, _) = value { isHolding = true }
            }
            .onChanged { value in
                guard case .second(true, let movement) = value, !isClosing else { return }
                open(playsHaptic: true)
                drag.setLocation(movement?.location)
            }
            .onEnded { value in
                drag.setLocation(nil)
                guard case .second(true, let movement?) = value, source != nil, !isClosing else { return }
                releaseDrag(at: movement.location)
            }
    }

    private var cardAction: (() -> Void)? {
        guard allowsEditing || canSwitch else { return nil }
        return { tapCard() }
    }

    private func tapCard() {
        guard source == nil else { return }
        if allowsEditing { editing = true } else { open() }
    }

    private func open(playsHaptic: Bool = false) {
        guard source == nil, canSwitch else { return }
        presentation = UUID()
        sourceRating = rating(player)
        source = player
        if playsHaptic { longPressFeedback.toggle() }
    }

    private func close() {
        guard source != nil, !isClosing else { return }
        isClosing = true
    }

    private func releaseDrag(at point: CGPoint) {
        switch drag.destination(at: point) {
        case .source:
            break
        case .option(let id):
            guard let profile = profiles.first(where: { $0.id == id }) else {
                close()
                return
            }
            select(profile)
        case .outside:
            close()
        }
    }

    private func select(_ profile: Profile) {
        guard !isClosing, let offset = drag.flightOffset(for: profile.id) else { return }
        withTransaction(Transaction(animation: nil)) {
            isClosing = true
            selectionOffset = offset
            selection = profile
        }
    }

    private func finish(_ id: UUID) {
        guard presentation == id, let source else { return }
        let pending = selection
        drag.reset()
        self.source = nil
        sourceRating = nil
        selection = nil
        selectionOffset = .zero
        isClosing = false
        // Keep the dashboard stable during the flight, including when changing games.
        if let pending, player.id == source.id { selectProfile(pending) }
    }
}
