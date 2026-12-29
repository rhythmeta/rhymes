import Shared
import SwiftUI

@Observable final class CommunityAliases {
    private let game: Game
    private let cache: IosAliasCache
    private(set) var snapshot: IosAliasSnapshot?
    private(set) var index: IosAliasIndex?
    @ObservationIgnored private var request: Task<Void, Error>?
    @ObservationIgnored private var personal: [String: [String]] = [:]
    @ObservationIgnored private var revision = 0

    init(game: Game) {
        self.game = game
        let directory = AppStore.directory.appending(path: "catalogs")
        cache = IosAliasCache(directory: directory.path(percentEncoded: false), game: game)
    }

    private func publish(_ value: IosAliasSnapshot) {
        snapshot = value
        index = IosAliasIndex(snapshot: value, personal: personal)
    }

    // The shared request outlives the view that started it.
    func refresh(_ cloud: CloudAccount, force: Bool = false) async throws {
        if let request { return try await request.value }
        if !force, snapshot?.fresh == true { return }
        let task = Task { @MainActor in
            defer { self.request = nil }
            if self.snapshot == nil, let saved = try? await self.cache.read() {
                self.publish(saved)
            }
            if !force, self.snapshot?.fresh == true { return }
            let fresh = try await self.cache.refresh(client: cloud.client())
            self.publish(fresh)
        }
        request = task
        try await task.value
    }

    func clearPersonal() {
        revision += 1
        personal.removeAll()
        index = IosAliasIndex(snapshot: snapshot, personal: [:])
    }

    func submitted(_ alias: String, song: String) {
        revision += 1
        personal[song, default: []].append(alias)
        index = IosAliasIndex(snapshot: snapshot, personal: personal)
    }

    @discardableResult
    func refreshPersonal(_ cloud: CloudAccount, song: String? = nil) async throws -> [AliasCandidate] {
        let api = try cloud.client()
        defer { cloud.reconcileSession() }
        guard let owner = api.user?.id else { return [] }
        let before = revision
        let rows = try await api.submissions(game: game, id: song).filter { song == nil || $0.songIdentifier == song }
        guard cloud.user?.id == owner, api.user?.id == owner, !Task.isCancelled else { return [] }
        // A full response started before a submission must not overwrite the new alias.
        guard before == revision else { return rows }
        let active = rows.filter { ["pool_private", "voting", "approved"].contains($0.status) }
        let names = Dictionary(grouping: active, by: \.songIdentifier).mapValues {
            $0.map { $0.aliasText.trimmingCharacters(in: .whitespacesAndNewlines) }
        }
        if let song {
            revision += 1
            personal[song] = names[song]
        } else {
            personal = names
        }
        index = IosAliasIndex(snapshot: snapshot, personal: personal)
        return rows
    }
}
