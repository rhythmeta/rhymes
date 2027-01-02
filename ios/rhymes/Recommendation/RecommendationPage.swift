import Shared
import SwiftUI

struct RecommendationPage: View {
    let player: Profile
    @Environment(AppStore.self) private var store
    @State private var model = RecommendationStore()
    @State private var group = 0
    @State private var order = 0
    private var ongeki: Bool { player.game == .ongeki }
    private var chuni: Bool { player.game == .chunithm }

    var body: some View {
        Group {
            if let catalog = store.state(player.game).catalog, let library = store.library {
                recommendations(.init(player: player, catalog: catalog, library: library, order: order))
            } else {
                MissingCatalog(game: player.game)
            }
        }
        .navigationTitle("吃分推荐")
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            if ongeki || chuni {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu(L10n.text("排序"), systemImage: "arrow.up.arrow.down") {
                        Picker("排序", selection: $order) {
                            Text("综合推荐").tag(0)
                            Text("距离目标最近").tag(1)
                            if ongeki { Text("预计涨分最高").tag(3) }
                            Text("直接涨分").tag(2)
                        }
                    }.tint(.primary)
                }
            }
        }
    }

    private var emptyDescription: Text {
        if order == 2 {
            return Text("本组暂无能直接涨分的谱面，切换到综合推荐可查看累计涨分目标。")
        }
        if chuni || ongeki { return Text("当前分组没有能提高 Rating 的目标。") }
        return Text("你的 B50 数据不足，或当前没有明显的可吃分歌曲。")
    }

    private func recommendations(_ request: RecommendationStore.Request) -> some View {
        let entries = [model.recent, model.old, model.platinum][group]
        let missing = group == 2 ? model.missingPlatinum : []
        return List {
            if model.ready(for: request), model.error == nil, let progress = model.progress {
                Section { RatingProgressCard(progress: progress) }
            }
            Section {
                Picker("曲目分组", selection: $group) {
                    Text("新曲").tag(0)
                    Text("旧曲").tag(1)
                    if ongeki { Text("白金分").tag(2) }
                }.songGroupPickerRow()
            }
            Section {
                if let error = model.error {
                    ContentUnavailableView(L10n.text("无法加载推荐"), systemImage: "exclamationmark.circle",
                                           description: Text(error))
                        .listRowBackground(Color.clear)
                } else if !model.ready(for: request) {
                    DelayedFeedback(active: true) { show in
                        if show { ProgressView(L10n.text("正在加载…")) }
                    }
                    .frame(maxWidth: .infinity, minHeight: 160)
                    .listRowBackground(Color.clear)
                } else if entries.isEmpty && missing.isEmpty {
                    ContentUnavailableView(L10n.text("暂无推荐"), systemImage: "sparkles",
                        description: emptyDescription)
                        .frame(maxWidth: .infinity, minHeight: 320)
                        .listRowBackground(Color.clear)
                } else {
                    rows(entries, section: group, catalog: request.catalog)
                }
            }.id(group)
            if model.ready(for: request), model.error == nil, !missing.isEmpty {
                Section("未录入白金分") {
                    rows(missing, section: 3, catalog: request.catalog)
                }
            }
        }
        .pageTabList()
        .task(id: request) { await model.load(request, bridge: store.bridge) }
        .refreshable { await model.load(request, bridge: store.bridge, refresh: true) }
    }

    @ViewBuilder private func rows(_ entries: [Recommendation], section: Int, catalog: InstalledCatalog) -> some View {
        let visible = model.visible[section]
        ForEach(entries.prefix(visible), id: \.key) { entry in
            SongDetailLink(player: player, song: entry.song, catalog: catalog, preferredType: entry.chart.type) {
                RecommendationRow(entry: entry, game: player.game, catalog: catalog)
            }
        }
        if visible < entries.count {
            ProgressView()
                .frame(maxWidth: .infinity)
                .listRowSeparator(.hidden)
                .id(visible * 4 + section)
                .onAppear { model.visible[section] = min(visible + 10, entries.count) }
        }
    }
}

private struct RatingProgressCard: View {
    let progress: RecommendationProgress
    private var digits: Int { progress.game == .ongeki ? 5 : 4 }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                RatingValue(game: progress.game, value: progress.current, size: 21, fractionDigits: digits)
                Image(systemName: "arrow.right").font(.subheadline.bold()).foregroundStyle(.secondary)
                RatingValue(game: progress.game, value: progress.next, size: 21, fractionDigits: digits)
                Spacer(minLength: 0)
                Text(verbatim: "\(progress.percent)%").font(.subheadline).foregroundStyle(.secondary)
            }
            .lineLimit(1).minimumScaleFactor(0.7).monospacedDigit()
            ProgressView(value: Double(progress.fraction))
            Text(L10n.format("距离下一档还需累计 @1 单曲 Rating",
                             progress.needed.formatted(.number.precision(.fractionLength(progress.game == .ongeki ? 3 : 4)))))
                .font(.footnote).foregroundStyle(.secondary)
        }
        .padding(.vertical, 6)
        .accessibilityElement(children: .combine)
    }
}
