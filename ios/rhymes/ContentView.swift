import SwiftUI
import Shared

struct ContentView: View {
    @Environment(AppStore.self) private var store
    @AppStorage("appearance") private var appearance = "system"

    @Namespace private var songTransitionNamespace
    @State private var songNavigation = SongNavigation()
    @State private var preparedSongs: PreparedSongs?
    @State private var creatingFirstProfile = false

    var body: some View {
        @Bindable var navigation = songNavigation
        Group {
            if store.restoring {
                ProgressView()
            } else if let library = store.library, library.profiles.isEmpty {
                Onboarding(createProfile: { creatingFirstProfile = true })
            } else if let player = store.library?.active {
                let key = PreparedSongs.Key(catalog: store.state(player.game).catalog, player: player)
                TabView {
                    Tab(L10n.text("主页"), systemImage: "house") {
                        HomeStack(player: player)
                    }
                    Tab(L10n.text("扫描"), systemImage: "viewfinder") {
                        NavigationStack {
                            if player.game == .ongeki {
                                ContentUnavailableView(L10n.text("text_this_feature_is_not_yet_available_in"), systemImage: "viewfinder")
                            } else {
                                ScannerPage(player: player).id(player)
                            }
                        }
                    }
                    Tab(L10n.text("歌曲"), systemImage: "magnifyingglass") {
                        NavigationStack { SongBrowser(player: player, prepared: preparedSongs) }.id(player)
                    }
                    Tab(L10n.text("设置"), systemImage: "gearshape") {
                        NavigationStack { SettingsPage(player: player) }
                    }
                }
                .fullScreenCover(item: $navigation.selection, onDismiss: navigation.finishDismissal) { item in
                    NavigationStack {
                        SongDetail(player: item.player, song: item.song, catalog: item.catalog, preferredType: item.preferredType)
                            .toolbar {
                                ToolbarItem(placement: .topBarLeading) {
                                    Button("返回", systemImage: "chevron.left") { navigation.selection = nil }
                                        .labelStyle(.iconOnly)
                                        .tint(.primary)
                                }
                            }
                    }
                    .navigationTransition(.zoom(sourceID: item.id, in: songTransitionNamespace))
                }
                .environment(\.songTransitionNamespace, songTransitionNamespace)
                .environment(songNavigation)
                .task(id: key) {
                    guard let catalog = key.catalog else { preparedSongs = nil; return }
                    guard preparedSongs?.key != key else { return }
                    let rows = try? await store.bridge.browse(
                        catalog: catalog, profile: player, text: "", filters: SongFilters(game: player.game).shared,
                        favorites: [], sort: key.sort, ascending: key.ascending, community: nil)
                    if !Task.isCancelled, let rows { preparedSongs = PreparedSongs(key: key, rows: rows) }
                }
            } else {
                ContentUnavailableView {
                    Label("无法读取玩家档案", systemImage: "exclamationmark.triangle")
                } description: {
                    Text("本机数据已保留。请检查存储空间后重试。")
                } actions: { Button("重试", action: store.restore) }
            }
        }
        .sheet(isPresented: $creatingFirstProfile) { ProfileEditor() }
        .preferredColorScheme(appearance == "system" ? nil : appearance == "light" ? .light : .dark)
        .alert("更改未保存", isPresented: Binding(get: { store.error != nil }, set: { if !$0 { store.error = nil } })) {
            Button("好") {}
        } message: { Text(store.error ?? "") }
    }
}
