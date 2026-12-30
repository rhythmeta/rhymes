import Shared
import SwiftUI

@Observable final class AliasBoardModel {
    struct Submission: Hashable {
        let song: String
        let text: String

        init(_ song: String, _ text: String) {
            self.song = song
            self.text = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        }
    }

    private let game: Game
    private let cloud: CloudAccount
    private let owner: String?
    let cache: CommunityAliases
    let toast = DetailToast()
    private var offset = 0
    private(set) var candidates: [AliasCandidate] = []
    private(set) var mine: Set<Submission> = []
    private(set) var loading = false
    private(set) var syncing = false
    private(set) var updating: String?
    private(set) var failure: String?
    private(set) var syncFailure: String?
    private(set) var more = false
    private(set) var started = false

    var busy: Bool { loading || updating != nil }
    private var current: Bool { cloud.user?.id == owner && !Task.isCancelled }

    init(game: Game, cloud: CloudAccount) {
        self.game = game
        self.cloud = cloud
        owner = cloud.user?.id
        cache = cloud.aliases(game)
    }

    func refresh(force: Bool = true) async {
        guard !busy, !syncing, current else { return }
        async let sync: Void = synchronize(force: force)
        await load()
        await sync
        if current { started = true }
    }

    func synchronize(force: Bool = true) async {
        guard !syncing, current else { return }
        syncing = true
        syncFailure = nil
        defer { syncing = false }
        async let personal: Void = refreshPersonal()
        do {
            try await cache.refresh(cloud, force: force)
        } catch {
            if current { syncFailure = L10n.text("无法获取最新别名。已有的本地别名仍可使用。") }
        }
        await personal
    }

    private func refreshPersonal() async {
        guard owner != nil, current, let rows = try? await cache.refreshPersonal(cloud), current else { return }
        mine = Set(rows.filter { $0.status == "approved" }.map { Submission($0.songIdentifier, $0.aliasText) })
    }

    func load(append: Bool = false) async {
        guard current, !busy, !append || more else { return }
        loading = true
        failure = nil
        defer { loading = false; cloud.reconcileSession() }
        do {
            let api = try cloud.client()
            guard api.user?.id == owner else { return }
            let start = append ? offset : 0
            let page = try await api.board(game: game, offset: Int32(start))
            guard current, api.user?.id == owner else { return }
            var rows = append ? candidates : []
            var ids = Set(rows.map(\.candidateId))
            let fresh = page.filter { ids.insert($0.candidateId).inserted }
            rows.append(contentsOf: fresh)
            offset = start + page.count
            more = page.count == Int(AliasBoardKt.AliasPageSize) && !fresh.isEmpty
            candidates = rows
        } catch {
            guard current else { return }
            if candidates.isEmpty { failure = L10n.text("无法加载候选别名，请稍后重试。") }
            else { toast.show(L10n.text("加载失败，请稍后重试。")) }
        }
    }

    func update(_ row: AliasCandidate, support: Bool, moderate: Bool) async {
        guard current, !busy, owner != nil, row.status == "voting",
              let index = candidates.firstIndex(of: row) else { return }
        if moderate && (cloud.user?.isAdmin != true || syncing) { return }
        updating = row.candidateId
        defer { updating = nil; cloud.reconcileSession() }
        do {
            let api = try cloud.client()
            guard api.user?.id == owner else { return }
            if moderate {
                try await api.moderate(game: game, id: row.candidateId, approve: support)
                guard current, api.user?.id == owner else { return }
                candidates.remove(at: index)
                offset = max(0, offset - 1)
                await synchronize()
            } else {
                let vote = try await api.vote(game: game, id: row.candidateId, support: support)
                guard current, api.user?.id == owner, vote.candidateId == row.candidateId else { return }
                candidates[index] = AliasCandidate(candidateId: row.candidateId, songIdentifier: row.songIdentifier,
                    aliasText: row.aliasText, status: row.status, voteCloseAt: row.voteCloseAt,
                    supportCount: vote.supportCount, opposeCount: vote.opposeCount, myVote: vote.myVote)
                toast.show(L10n.text("投票已更新"))
            }
        } catch {
            if current { toast.show(moderate ? L10n.text("审核失败，请稍后重试。") : L10n.text("投票失败，请稍后重试。")) }
        }
    }
}
