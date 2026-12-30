import Shared
import SwiftUI

struct DanList: View {
    let player: Profile
    @Environment(AppStore.self) private var store

    var body: some View {
        Group {
            if let catalog = store.state(player.game).catalog, let versions = catalog.dan?.versions, !versions.isEmpty {
                List {
                    ForEach(versions, id: \.name) { version in
                        Section {
                            ForEach(version.classes, id: \.id) { category in
                                NavigationLink {
                                    DanCourses(player: player, catalog: catalog, version: version.name, category: category)
                                } label: {
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text(category.name).font(.headline).fontDesign(.rounded)
                                        Text("\(category.courses.count) 个\(player.game == .maimai ? "段位" : "课程")")
                                            .font(.caption).foregroundStyle(.secondary)
                                    }.padding(.vertical, 4)
                                }
                            }
                        } header: {
                            Text(catalog.versions.badge(game: player.game, version: version.name))
                                .font(.subheadline.bold()).textCase(nil)
                        }
                    }
                }
            } else {
                ContentUnavailableView {
                    Label("暂无段位数据", systemImage: "medal")
                } description: {
                    Text("请更新静态数据以加载段位曲目。")
                } actions: {
                    NavigationLink("静态数据") { StaticDataPage() }.buttonStyle(.borderedProminent)
                }
            }
        }
        .navigationTitle("段位认定")
        .navigationBarTitleDisplayMode(.large)
    }
}
