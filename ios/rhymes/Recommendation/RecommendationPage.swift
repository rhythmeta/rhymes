import Shared
import SwiftUI

struct RecommendationPage: View {
    let player: Profile
    @Environment(AppStore.self) private var store
    @State private var model = RecommendationStore()
    @State private var showingRecent = true

    var body: some View {
        Group {
            if let catalog = store.state(player.game).catalog, let library = store.library {
                recommendations(.init(player: player, catalog: catalog, library: library))
            } else {
                MissingCatalog(game: player.game)
            }
        }
        .navigationTitle("吃分推荐")
        .navigationBarTitleDisplayMode(.large)
    }

    private func recommendations(_ request: RecommendationStore.Request) -> some View {
        let entries = showingRecent ? model.recent : model.old
        let visible = showingRecent ? model.visibleRecent : model.visibleOld
        return List {
            Section {
                SongGroupPicker(showingRecent: $showingRecent)
            }
            Section {
                if let error = model.error {
                    ContentUnavailableView("无法加载推荐", systemImage: "exclamationmark.circle",
                                           description: Text(error))
                        .listRowBackground(Color.clear)
                } else if !model.ready(for: request) {
                    DelayedFeedback(active: true) { show in
                        if show { ProgressView("正在加载…") }
                    }
                    .frame(maxWidth: .infinity, minHeight: 160)
                    .listRowBackground(Color.clear)
                } else if entries.isEmpty {
                    ContentUnavailableView("暂无推荐", systemImage: "sparkles",
                        description: Text("你的 B50 数据不足，或当前没有明显的可吃分歌曲。"))
                        .frame(maxWidth: .infinity, minHeight: 320)
                        .listRowBackground(Color.clear)
                } else {
                    ForEach(entries.prefix(visible), id: \.key) { entry in
                        SongDetailLink(player: player, song: entry.song, catalog: request.catalog,
                                       preferredType: entry.chart.type) {
                            RecommendationRow(entry: entry, game: player.game, catalog: request.catalog)
                        }
                    }
                    if visible < entries.count {
                        ProgressView()
                            .frame(maxWidth: .infinity)
                            .listRowSeparator(.hidden)
                            .id(visible)
                            .onAppear {
                                let next = min(visible + 10, entries.count)
                                if showingRecent { model.visibleRecent = next }
                                else { model.visibleOld = next }
                            }
                    }
                }
            }.id(showingRecent)
        }
        .listStyle(.insetGrouped)
        .contentMargins(.top, SongGroupPicker.verticalSpacing, for: .scrollContent)
        .listSectionSpacing(SongGroupPicker.verticalSpacing)
        .task(id: request) { await model.load(request, bridge: store.bridge) }
        .refreshable { await model.load(request, bridge: store.bridge, refresh: true) }
    }
}
