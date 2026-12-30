import Shared
import SwiftUI

@Observable final class SongCommunity {
    var candidates: [AliasCandidate] = []
    var used: Int?
    var submitting = false
    var message: String?
    var error: String?

    func load(_ song: DetailSong, cloud: CloudAccount) async {
        guard let api = try? cloud.client() else { return }
        defer { cloud.reconcileSession() }
        let game = song.context.profile.game
        guard !Task.isCancelled else { return }
        if let owner = api.user?.id {
            let count = try? await api.daily(game: game).intValue
            let rows = try? await song.aliasesStore.refreshPersonal(cloud, song: song.id)
            guard !Task.isCancelled, api.user?.id == owner else { return }
            used = count ?? used
            candidates = rows ?? candidates
        } else {
            candidates = []
            used = nil
        }
    }

    func submit(_ text: String, song: DetailSong, cloud: CloudAccount) async -> Bool {
        guard !submitting else { return false }
        submitting = true
        defer { submitting = false; cloud.reconcileSession() }
        error = nil
        message = nil
        do {
            let owner = cloud.user?.id
            let result = try await cloud.client().submit(game: song.context.profile.game, id: song.id,
                                                        text: text.trimmingCharacters(in: .whitespacesAndNewlines))
            guard owner == cloud.user?.id, owner != nil else { return false }
            message = result.displayMessage
            if let remaining = result.quotaRemaining { used = 5 - remaining.intValue }
            if result.status == "quota_exceeded" { used = 5 }
            guard result.status == "created" else { return false }
            song.aliasesStore.submitted(text.trimmingCharacters(in: .whitespacesAndNewlines), song: song.id)
            await load(song, cloud: cloud)
            return true
        } catch {
            self.error = L10n.text("投稿失败，请稍后重试。")
            return false
        }
    }
}
