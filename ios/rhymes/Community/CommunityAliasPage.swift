import Shared
import SwiftUI

struct CommunityAliasPage: View {
    let player: Profile
    var fromDetail = false
    @Environment(AppStore.self) private var store
    @State private var approved = false

    private struct Session: Hashable {
        let id: String?
        let admin: Bool
    }

    var body: some View {
        let cloud = store.cloud
        let session = Session(id: cloud.user?.id, admin: cloud.user?.isAdmin == true)
        AliasBoard(player: player, catalog: store.state(player.game).catalog, fromDetail: fromDetail,
                   approved: $approved, board: AliasBoardModel(game: player.game, cloud: cloud))
            .id(session)
            .navigationTitle("社区别名")
            .navigationBarTitleDisplayMode(.large)
    }
}

private struct AliasBoard: View {
    let player: Profile
    let catalog: InstalledCatalog?
    let fromDetail: Bool
    @Binding var approved: Bool
    @State var board: AliasBoardModel
    @Environment(AppStore.self) private var store
    @State private var songs: [String: CatalogSong] = [:]
    @State private var approvedGroups: [ApprovedGroup] = []

    private struct ApprovedGroup: Identifiable {
        let id: String
        let aliases: [CommunityAliasSyncRow]
        let latest: String
    }

    var body: some View {
        ScrollViewReader { proxy in
            List {
                Section {
                    Picker("社区别名", selection: $approved) {
                        Text("候选").tag(false)
                        Text("已通过").tag(true)
                    }
                    .pickerStyle(.segmented)
                    .listRowSeparator(.hidden)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                    .id("tabs")
                }
                if let message = board.syncFailure {
                    Section {
                        CommunityMessageCard(title: L10n.text("别名同步失败"), message: message) {
                            Button("重新同步") { Task { await board.synchronize() } }
                                .buttonStyle(.bordered).disabled(board.syncing || board.updating != nil)
                        }
                    }
                }
                if approved { approvedList } else { candidateList }
            }
            .pageTabList()
            .overlay {
                if showLoading { ProgressView().allowsHitTesting(false) }
            }
            .onChange(of: approved) { proxy.scrollTo("tabs", anchor: .top) }
            .refreshable { await board.refresh() }
        }
        .modifier(DetailToastModifier(toast: board.toast))
        .onChange(of: catalog, initial: true) {
            let rows = catalog?.songs[player.server] ?? []
            songs = Dictionary(rows.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            groupApproved()
        }
        .onChange(of: board.cache.snapshot) { groupApproved() }
        .task { if !board.started { await board.refresh(force: false) } }
    }

    @ViewBuilder private var candidateList: some View {
        let user = store.cloud.user
        let groups = Dictionary(grouping: board.candidates, by: \.songIdentifier)
        let ids = groups.keys.sorted(by: titleOrder)
        if user == nil {
            Section {
                CommunityMessageCard(title: L10n.text("需要登录"), message: String(localized: "community.alias.section.loginHint")) {
                    NavigationLink { CloudAccountView() } label: {
                        Text("登录 Rhythmeta").frame(maxWidth: .infinity)
                    }.buttonStyle(.borderedProminent)
                }
            }
        }
        if let message = board.failure {
            Section {
                CommunityMessageCard(title: L10n.text("加载失败"), message: message) {
                    Button("重试") { Task { await board.load() } }.buttonStyle(.bordered)
                }
            }
        } else if user != nil && ids.isEmpty && !showLoading {
            ContentUnavailableView(L10n.text("当前没有公示中的别名"), systemImage: "bubble.left.and.bubble.right",
                                   description: Text("新的候选别名会在公示期显示于此。"))
                .listRowBackground(Color.clear)
        }
        ForEach(ids, id: \.self) { id in
            let rows = groups[id] ?? []
            Section {
                songHeader(id, count: rows.count)
                ForEach(rows, id: \.candidateId) { row in
                    CommunityCandidateRow(candidate: row, updatingID: board.updating,
                        canVote: user != nil && !board.loading && row.status == "voting",
                        isAdmin: user?.isAdmin == true && !board.syncing,
                        moderate: { update(row, support: $0, moderate: true) },
                        vote: { update(row, support: $0, moderate: false) })
                }
            }
        }
        if board.more {
            Button {
                Task { await board.load(append: true) }
            } label: {
                HStack {
                    if board.loading { ProgressView() } else { Text("加载更多") }
                }.frame(maxWidth: .infinity)
            }.disabled(board.busy)
        }
    }

    @ViewBuilder private var approvedList: some View {
        if approvedGroups.isEmpty && !showLoading && board.syncFailure == nil {
            ContentUnavailableView(L10n.text("暂无已通过的别名"), systemImage: "bubble.left.and.bubble.right",
                                   description: Text("通过审核的社区别名会显示在这里。"))
                .listRowBackground(Color.clear)
        }
        ForEach(approvedGroups) { group in
            Section {
                songHeader(group.id, count: group.aliases.count)
                ForEach(group.aliases, id: \.aliasText) { alias in
                    let mine = board.mine.contains(.init(group.id, alias.aliasText))
                    approvedRow(alias, mine: mine)
                }
            }
        }
    }

    private func approvedRow(_ row: CommunityAliasSyncRow, mine: Bool) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Text(row.aliasText).font(.body.weight(.semibold))
                Spacer(minLength: 8)
                if mine {
                    Text("我投稿的").font(.caption.weight(.semibold)).foregroundStyle(Color.accentColor)
                        .padding(.horizontal, 7).padding(.vertical, 3)
                        .background(Color.accentColor.opacity(0.14), in: .capsule)
                }
            }
            if let raw = row.approvedAt,
               let date = (try? Date(raw, strategy: .iso8601)) ?? (try? Date(raw, strategy: .iso8601.time(includingFractionalSeconds: true))) {
                Text(L10n.format("通过时间 @1", "\(date.formatted(date: .abbreviated, time: .shortened))"))
                    .font(.caption).foregroundStyle(.secondary)
            }
        }.padding(.vertical, 4)
    }

    private var showLoading: Bool {
        if approved {
            return approvedGroups.isEmpty && board.syncFailure == nil && (board.syncing || !board.started)
        }
        return board.candidates.isEmpty && board.failure == nil && (board.loading || !board.started)
    }

    @ViewBuilder private func songHeader(_ id: String, count: Int) -> some View {
        let item = songs[id]
        let header = HStack(spacing: 12) {
            if let item, let catalog {
                Jacket(song: item, catalog: catalog, game: player.game, size: 46, radius: 10)
            } else {
                Image(systemName: "music.note").frame(width: 46, height: 46)
                    .background(.quaternary, in: .rect(cornerRadius: 10))
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(item?.displayTitle(game: player.game) ?? id).font(.headline).lineLimit(2)
                Text(approved ? L10n.format("@1 个已通过别名", "\(count)") : L10n.format("@1 个候选别名", "\(count)"))
                    .font(.caption).foregroundStyle(.secondary)
            }
            Spacer(minLength: 0)
            if item != nil && !fromDetail {
                Image(systemName: "chevron.right").font(.caption.bold()).foregroundStyle(.tertiary)
            }
        }.padding(.vertical, 4).contentShape(.rect)
        if let item, let catalog {
            if fromDetail {
                NavigationLink { SongDetail(player: player, song: item, catalog: catalog) } label: { header }
            } else {
                SongDetailLink(player: player, song: item, catalog: catalog) { header }
            }
        } else { header }
    }

    private func titleOrder(_ lhs: String, _ rhs: String) -> Bool {
        let left = songs[lhs]?.title ?? lhs
        let right = songs[rhs]?.title ?? rhs
        let order = left.localizedStandardCompare(right)
        return order == .orderedSame ? lhs < rhs : order == .orderedAscending
    }

    private func groupApproved() {
        let rows = board.cache.snapshot?.rows ?? []
        let groups = Dictionary(grouping: rows, by: \.songIdentifier)
        approvedGroups = groups.map { id, entries in
            let aliases = entries.sorted { ($0.approvedAt ?? "") > ($1.approvedAt ?? "") }
            return ApprovedGroup(id: id, aliases: aliases, latest: aliases.first?.approvedAt ?? "")
        }.sorted {
            $0.latest == $1.latest ? titleOrder($0.id, $1.id) : $0.latest > $1.latest
        }
    }

    private func update(_ row: AliasCandidate, support: Bool, moderate: Bool) {
        Task { await board.update(row, support: support, moderate: moderate) }
    }
}
