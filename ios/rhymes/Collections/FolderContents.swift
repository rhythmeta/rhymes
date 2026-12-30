import Shared
import SwiftUI

struct FolderContents: View {
    @Environment(AppStore.self) private var store
    let player: Profile
    let folder: BackupCollection
    let catalog: InstalledCatalog
    let rows: [IosFolderRow]?
    let plays: [String: [Play]]
    let actions: FolderActions
    let grid: Bool
    @Binding var columns: Int
    let reset: () -> Void

    var body: some View {
        if let rows {
            if rows.isEmpty {
                let hasItems = store.library?.collectionItems[player.game]?.contains { $0.collectionId == folder.id } == true
                if hasItems {
                    ContentUnavailableView {
                        Label("没有符合条件的谱面", systemImage: "magnifyingglass")
                    } description: {
                        Text("如需查看当前服务器不可玩的谱面，请在筛选中开启「显示不可玩歌曲」。")
                    } actions: {
                        Button("清除筛选", action: reset)
                    }
                } else {
                    ContentUnavailableView(L10n.text("还没有收藏谱面"), systemImage: "rectangle.stack",
                                           description: Text("在歌曲详情中选择谱面并加入收藏夹。"))
                }
            } else if grid {
                CoverGrid(items: rows, key: \.id, cover: { $0.song }, catalog: catalog, game: player.game,
                          header: { EmptyView() }, tile: { entry, size, _ in
                    row(entry, size: size)
                }, savedColumns: $columns)
            } else {
                List(rows, id: \.id) { entry in
                    row(entry, size: nil)
                        .listRowSeparator(.hidden)
                        .listRowInsets(EdgeInsets(top: 5, leading: 16, bottom: 5, trailing: 16))
                        .swipeActions(allowsFullSwipe: false) { remove(entry) }
                }.listStyle(.plain)
            }
        } else { ProgressView() }
    }

    private func remove(_ row: IosFolderRow) -> some View {
        Button("移出收藏夹", systemImage: "trash", role: .destructive) {
            actions.delete(folder, item: row.item)
        }
    }

    private func row(_ entry: IosFolderRow, size: CGFloat?) -> some View {
        Group {
            if let song = entry.song, let chart = entry.chart {
                SongDetailLink(player: player, song: song, catalog: catalog, preferredType: chart.type) {
                    SongRow(song: song, catalog: catalog, game: player.game,
                            plays: plays[song.id] ?? [], gridSize: size, scrollsText: player.game == .maimai, selectedChart: chart)
                }
            } else {
                Button { actions.delete(folder, item: entry.item) } label: {
                    VStack(alignment: .leading) {
                        Text(entry.item.songId).font(.headline).lineLimit(1)
                        Text(L10n.format("未找到谱面 · @1 @2", L10n.gameLabel(entry.item.chartType.uppercased()), "\(entry.item.difficulty.uppercased())"))
                            .font(.caption).foregroundStyle(.secondary).lineLimit(2)
                    }
                    .frame(width: size, height: size ?? 76)
                    .frame(maxWidth: .infinity)
                    .background(.thinMaterial, in: .rect(cornerRadius: size == nil ? 14 : 0))
                }.buttonStyle(.plain)
            }
        }.contextMenu { remove(entry) }
    }
}
