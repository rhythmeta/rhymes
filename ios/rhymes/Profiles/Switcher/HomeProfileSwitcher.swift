import Shared
import SwiftUI

struct HomeProfileSwitcher<Content: View>: View {
    let player: Profile
    let profiles: [Profile]
    var rating: ((Profile) -> Double?)?
    @Environment(AppStore.self) private var store
    @State private var activeRating: RatingResult?
    @State private var hoveredRating: RatingResult?
    var allowsEditing = false
    let selectProfile: @MainActor (Profile) async -> Void
    @ViewBuilder let content: (AnyView) -> Content

    @State private var editing = false
    @State private var source: Profile?
    @State private var sourceRating: Double?
    @State private var selection: Profile?
    @State private var selectionOffset: CGSize = .zero
    @State private var isClosing = false
    @State private var committing = false
    @State private var presentation = UUID()
    @State private var longPressFeedback = false
    @State private var drag = HomeProfileSwitcherDrag()
    @GestureState private var isHolding = false

    private struct RatingRequest: Equatable {
        let archive: IosArchive
        let profile: Profile
        let catalog: InstalledCatalog?
        let day = Calendar.current.startOfDay(for: .now)

        static func == (lhs: Self, rhs: Self) -> Bool {
            lhs.archive === rhs.archive && lhs.profile == rhs.profile && lhs.catalog === rhs.catalog && lhs.day == rhs.day
        }
    }

    private struct RatingResult {
        let profile: Profile
        let value: Double?
    }

    private func request(_ profile: Profile) -> RatingRequest? {
        guard rating == nil, let archive = store.archive else { return nil }
        return RatingRequest(archive: archive, profile: profile, catalog: store.state(profile.game).catalog)
    }

    private func load(_ request: RatingRequest) async -> RatingResult {
        let profile = request.profile
        let library = request.archive.library
        if allowsEditing && !library.hasPlays { return RatingResult(profile: profile, value: 0) }
        let version = store.state(profile.game).versions.current(profile.game, profile.server)
        let best = try? await store.bridge.loadBest(library: library, profile: profile,
                                                    catalog: request.catalog, automatic: version)
        return RatingResult(profile: profile, value: best?.rating)
    }

    private func displayedRating(_ profile: Profile) -> Double? {
        if let rating { return rating(profile) }
        if let activeRating, activeRating.profile == profile { return activeRating.value }
        // The new archive refreshes Rating asynchronously. Reuse the value on the flying card until then.
        return hoveredRating?.profile == profile ? hoveredRating?.value : nil
    }

    var body: some View {
        let active = request(player)
        let hovered = selection.flatMap(request)
        let playerCard = PlayerCard(profile: player, rating: displayedRating(player), action: cardAction,
                                    accessory: allowsEditing ? .disclosure : .none,
                                    switchAction: canSwitch ? { open() } : nil)
        let card = playerCard
            .simultaneousGesture(switcherGesture, isEnabled: canSwitch)
            .anchorPreference(key: HomeProfileCardAnchor.self, value: .bounds) { Optional($0) }
        return content(AnyView(card))
            .task(id: active) {
                guard let active else { return }
                let result = await load(active)
                if !Task.isCancelled { activeRating = result }
            }
            .task(id: hovered) {
                guard let hovered else { return }
                let result = await load(hovered)
                if !Task.isCancelled { hoveredRating = result }
            }
            .scrollDisabled(source != nil)
            .accessibilityHidden(source != nil)
            .overlayPreferenceValue(HomeProfileCardAnchor.self) { anchor in
                if let anchor, let source {
                    GeometryReader { proxy in
                        HomeProfileSwitcherOverlay(
                            source: source,
                            sourceRating: sourceRating,
                            selection: selection,
                            selectionRating: selection.flatMap(displayedRating),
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
        sourceRating = displayedRating(player)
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
        guard presentation == id, let source, !committing else { return }
        guard let selection, player.id == source.id else {
            reset()
            return
        }
        // Keep the landed card over the old dashboard until the store publishes the saved profile.
        committing = true
        Task {
            await selectProfile(selection)
            reset()
        }
    }

    private func reset() {
        drag.reset()
        self.source = nil
        sourceRating = nil
        selection = nil
        selectionOffset = .zero
        isClosing = false
        committing = false
    }
}
