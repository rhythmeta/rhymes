import SwiftUI
import Shared

struct DetailAliasBoard: View {
    let song: DetailSong
    @Environment(AppStore.self) private var store
    @State private var rows: [AliasCandidate] = []
    @State private var songs: [String: CatalogSong] = [:]
    @State private var approvedDates: [String: Date] = [:]
    @State private var ownIDs: Set<String> = []
    @State private var busy: String?
    @State private var failure: String?
    @State private var loading = false
    @State private var approved = false
    private var game: Game { song.context.profile.game }

    var body: some View {
        let groups = Dictionary(grouping: rows, by: \.songIdentifier)
        let ids = groups.keys.sorted { lhs, rhs in
            if approved {
                let left = groups[lhs]?.first.flatMap { approvedDates[$0.candidateId] } ?? .distantPast
                let right = groups[rhs]?.first.flatMap { approvedDates[$0.candidateId] } ?? .distantPast
                if left != right { return left > right }
            }
            return (songs[lhs]?.title ?? lhs).localizedStandardCompare(songs[rhs]?.title ?? rhs) == .orderedAscending
        }
        List {
            if store.cloud.user == nil && !approved {
                Section {
                    if game == .maimai {
                        CommunityMessageCard(title: "需要登录", message: "登录后可参与社区别名投票。") {
                            Button("已登录后点此刷新") { Task { await load(force: true) } }.buttonStyle(.bordered)
                        }
                    } else {
                        CommunityMessageCard(title: "需要登录", message: "登录后可以投稿和参与社区别名投票。") {
                            NavigationLink { CloudAccountView() } label: {
                                Text("登录 Rhythmeta").font(.system(size: 14, weight: .semibold)).frame(maxWidth: .infinity)
                            }.buttonStyle(.borderedProminent)
                        }
                    }
                }
            }
            if let failure {
                CommunityMessageCard(title: "加载或投票失败", message: failure) {
                    Button("重试") { Task { await load(force: true) } }.buttonStyle(.bordered)
                }
            } else if loading && rows.isEmpty {
                HStack(spacing: 10) {
                    ProgressView()
                    Text(approved ? "正在加载已通过的别名…" : game == .maimai ? "正在加载公示列表…" : "正在加载…").foregroundStyle(.secondary)
                }
            } else if rows.isEmpty && (approved || game != .maimai || store.cloud.user != nil) {
                if approved {
                    CommunityMessageCard(title: "暂无已通过的别名", message: "别名通过投票并被采纳后会显示在这里。") { EmptyView() }
                } else if game == .maimai {
                    CommunityMessageCard(title: "当前没有公示中的别名", message: "请稍后再来，或先去歌曲详情页投稿别名。") { EmptyView() }
                } else {
                    CommunityMessageCard(title: "当前没有投票中的候选别名", message: "新的候选别名会在公示期显示于此。") { EmptyView() }
                }
            }
            ForEach(ids, id: \.self) { id in
                Section {
                    ForEach(groups[id] ?? [], id: \.candidateId) { row in
                        if approved { approvedRow(row) }
                        else {
                            CommunityCandidateRow(candidate: row, updatingID: busy, canVote: store.cloud.user != nil,
                                isAdmin: store.cloud.user?.isAdmin == true,
                                moderate: { act(row, support: $0, moderate: true) },
                                vote: { act(row, support: $0, moderate: false) })
                        }
                    }
                } header: {
                    header(id, count: groups[id]?.count ?? 0)
                }
            }
        }
        .navigationTitle("社区别名")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if game == .maimai {
                ToolbarItem(placement: .topBarTrailing) {
                    Button { approved.toggle() } label: {
                        Label(approved ? "已通过" : "候选", systemImage: "rectangle.2.swap").labelStyle(.titleAndIcon)
                    }
                }
            }
        }
        .task(id: BoardRequest(approved: approved, user: store.cloud.user?.id)) {
            rows = []
            await load()
        }
        .refreshable { await load(force: true) }
    }

    private struct BoardRequest: Equatable {
        let approved: Bool
        let user: String?
    }

    private func approvedRow(_ row: AliasCandidate) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Text(row.aliasText).font(.system(size: 16, weight: .semibold))
                Spacer(minLength: 8)
                if ownIDs.contains(row.candidateId) {
                    Text("我的投稿").font(.system(size: 11, weight: .semibold)).foregroundStyle(Color.accentColor)
                        .padding(.horizontal, 7).padding(.vertical, 3)
                        .background(Capsule().fill(Color.accentColor.opacity(0.14)))
                }
            }
            if let date = approvedDates[row.candidateId] {
                Text("通过时间 \(date.formatted(date: .abbreviated, time: .shortened))")
                    .font(.system(size: 11, weight: .medium)).foregroundStyle(.secondary)
            }
        }.padding(.vertical, 6)
    }

    private func header(_ id: String, count: Int) -> some View {
        HStack(spacing: 12) {
            if let item = songs[id] {
                Jacket(song: item, catalog: song.context.catalog, game: game, size: 46, radius: 9)
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(songs[id]?.title ?? id).font(.system(size: 14, weight: .semibold)).lineLimit(1).foregroundStyle(.primary)
                Text(approved ? "\(count) 个已通过别名" : "\(count) 个候选别名")
                    .font(.system(size: 11, weight: .medium)).foregroundStyle(.secondary)
            }
            Spacer()
        }.padding(.vertical, 4).textCase(nil)
    }

    private func load(force: Bool = false) async {
        guard game != .maimai || approved || store.cloud.user != nil else { loading = false; return }
        loading = true
        defer { loading = false }
        failure = nil
        do {
            let api = try store.cloud.client()
            if songs.isEmpty {
                let items = song.context.catalog.songs[song.context.profile.server] ?? []
                songs = Dictionary(items.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            }
            var result: [AliasCandidate] = []
            if approved {
                do { try await song.aliasesStore.refresh(store.cloud, force: force) }
                catch { failure = "加载失败，请稍后重试。" }
                let aliases = song.aliasesStore.snapshot?.rows ?? []
                let mine = api.user == nil ? [] : (try? await song.aliasesStore.refreshPersonal(store.cloud)) ?? []
                guard !Task.isCancelled else { return }
                ownIDs = Set(mine.map(\.candidateId))
                var dates: [String: Date] = [:]
                result = aliases.enumerated().map { index, alias in
                    let id = alias.candidateId.isEmpty ? "alias-\(index)" : alias.candidateId
                    if let value = alias.approvedAt {
                        dates[id] = (try? Date(value, strategy: .iso8601)) ?? (try? Date(value, strategy: .iso8601.time(includingFractionalSeconds: true)))
                    }
                    return AliasCandidate(candidateId: id, songIdentifier: alias.songIdentifier, aliasText: alias.aliasText,
                                   status: "approved", voteCloseAt: nil, supportCount: 0, opposeCount: 0, myVote: nil)
                }
                approvedDates = dates
                result.sort { (dates[$0.candidateId] ?? .distantPast) > (dates[$1.candidateId] ?? .distantPast) }
            } else {
                let cloud = store.cloud
                let cache = song.aliasesStore
                Task { try? await cache.refresh(cloud, force: force) }
                var ids = Set<String>()
                while !Task.isCancelled {
                    let page = try await api.board(game: game, offset: Int32(result.count))
                    let fresh = page.filter { ids.insert($0.candidateId).inserted }
                    result += fresh
                    if page.count < 100 || fresh.isEmpty { break }
                }
            }
            if !Task.isCancelled { rows = result }
        } catch { if !Task.isCancelled { failure = "加载失败，请稍后重试。" } }
    }

    private func act(_ row: AliasCandidate, support: Bool, moderate: Bool) {
        guard busy == nil else { return }
        busy = row.candidateId
        Task {
            defer { busy = nil }
            do {
                let api = try store.cloud.client()
                if moderate { try await api.moderate(game: game, id: row.candidateId, approve: support) }
                else { _ = try await api.vote(game: game, id: row.candidateId, support: support) }
                await load(force: moderate)
            } catch { failure = "投票失败，请稍后重试。" }
        }
    }
}
