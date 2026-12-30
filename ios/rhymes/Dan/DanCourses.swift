import Shared
import SwiftUI

struct DanCourses: View {
    let player: Profile
    let catalog: InstalledCatalog
    let version: String
    let category: DanClass
    @Environment(AppStore.self) private var store
    @Environment(SongNavigation.self) private var navigation
    @AppStorage("dan.hardestFirst") private var hardestFirst = false
    @State private var advanced = false
    @State private var regularScroll = ScrollPosition()
    @State private var advancedScroll = ScrollPosition()
    @State private var detail: IosDan?
    @State private var failure: String?
    @State private var choices: Choices?
    @State private var pending: SongNavigation.Selection?

    private struct Choices: Identifiable {
        let id = UUID()
        let title: String
        let tracks: [DanTrack]
    }

    private var mai: Bool { player.game == .maimai }

    var body: some View {
        let regular = category.courses.filter { !mai || !$0.trueDan }
        let special = category.courses.filter { mai && $0.trueDan }
        let tabs = !regular.isEmpty && !special.isEmpty
        let group = advanced || regular.isEmpty ? special : regular
        let courses = mai && hardestFirst ? DanCatalogKt.hardestFirst(group) : group
        ScrollView {
            VStack(alignment: .leading, spacing: PageTabLayout.spacing) {
                if tabs {
                    Picker("段位", selection: $advanced) {
                        Text("普通段位").tag(false)
                        Text("真段位").tag(true)
                    }.pickerStyle(.segmented)
                }
                LazyVStack(alignment: .leading, spacing: 14) {
                    if !mai {
                        Text(catalog.versions.badge(game: player.game, version: version))
                            .font(.subheadline.bold()).foregroundStyle(.secondary).accessibilityAddTraits(.isHeader)
                    }
                    if let detail {
                        if courses.isEmpty { ContentUnavailableView(L10n.text("暂无段位数据"), systemImage: "medal") }
                        ForEach(courses.indices, id: \.self) { i in
                            let course = courses[i]
                            DanCourseCard(course: course, category: category.name) {
                                ForEach(course.tracks.indices, id: \.self) { slot in
                                    row(course.tracks[slot], detail: detail)
                                }
                            }
                        }
                    } else if let failure {
                        ContentUnavailableView(L10n.text("无法读取段位数据"), systemImage: "medal", description: Text(failure))
                    } else {
                        ProgressView().frame(maxWidth: .infinity)
                    }
                }
            }.padding(.horizontal, 14).padding(.top, tabs ? PageTabLayout.spacing : 10).padding(.bottom, 24)
        }
        .scrollPosition(advanced ? $advancedScroll : $regularScroll)
        .background(Color(.systemGroupedBackground))
        .navigationTitle(category.name)
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            if mai {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu(L10n.text("段位排序"), systemImage: "arrow.up.arrow.down") {
                        Picker("段位排序", selection: $hardestFirst) {
                            Text("由易到难").tag(false)
                            Text("由难到易").tag(true)
                        }
                    }.tint(.primary)
                }
            }
        }
        .onChange(of: hardestFirst) {
            regularScroll.scrollTo(y: 0)
            advancedScroll.scrollTo(y: 0)
        }
        .task(id: store.library) {
            guard let library = store.library else { return }
            do {
                let data = try await IosDan.companion.load(catalog: catalog, profile: player, version: version,
                                                           category: category, library: library)
                try Task.checkCancellation()
                detail = data
            } catch {
                if !Task.isCancelled { failure = error.localizedDescription }
            }
        }
        .sheet(item: $choices, onDismiss: openPending) { selection in
            NavigationStack {
                ScrollView {
                    LazyVStack(spacing: 8) {
                        if selection.tracks.isEmpty {
                            ContentUnavailableView(L10n.text("没有符合条件的谱面"), systemImage: "music.note.list")
                        } else if let detail {
                            ForEach(selection.tracks.indices, id: \.self) { i in
                                row(selection.tracks[i], detail: detail, inSheet: true)
                            }
                        }
                    }.padding(14)
                }
                .background(Color(.systemGroupedBackground))
                .navigationTitle(selection.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("关闭", systemImage: "xmark") { choices = nil }.tint(.primary)
                    }
                }
            }.presentationDragIndicator(.visible)
        }
    }

    @ViewBuilder private func row(_ track: DanTrack, detail: IosDan, inSheet: Bool = false) -> some View {
        let entry = detail.entry(track: track)
        let label = DanTrackRow(track: track, entry: entry, catalog: catalog, game: player.game)
        if let pool = entry.pool {
            Button { choices = Choices(title: pool.poolTitle(), tracks: pool.charts) } label: { label }
                .buttonStyle(.plain)
        } else if let match = entry.match, !match.variants.isEmpty {
            Button { choices = Choices(title: track.title, tracks: match.variants) } label: { label }
                .buttonStyle(.plain)
        } else if let song = entry.match?.song {
            let type = entry.match?.sheetKey.flatMap { key in
                song.charts.first { $0.key(song: song.id, game: player.game) == key }?.type
            } ?? track.type
            if inSheet {
                Button {
                    pending = .init(id: UUID(), player: player, song: song, catalog: catalog, preferredType: type)
                    choices = nil
                } label: { label }.buttonStyle(.plain)
            } else {
                SongDetailLink(player: player, song: song, catalog: catalog, preferredType: type) { label }
            }
        } else {
            label
        }
    }

    private func openPending() {
        if let pending { navigation.open(pending) }
        pending = nil
    }
}
