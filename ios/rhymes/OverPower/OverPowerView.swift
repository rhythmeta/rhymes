import Shared
import SwiftUI

struct OverPowerView: View {
    let player: Profile
    let report: OverPowerReport?
    let failed: Bool
    @Environment(AppStore.self) private var store
    @State private var hot = false
    @State private var byLevel = false
    @State private var recorded = true
    @State private var selectedLevel: String?
    @State private var songOrder = OverPowerOrder(field: .remaining, ascending: false)
    @State private var levelOrder = OverPowerOrder(field: .level, ascending: false)

    var body: some View {
        List {
            Picker("统计范围", selection: $hot) {
                Text("全曲").tag(false)
                Text("HOT·新曲").tag(true)
            }
            .pickerStyle(.segmented)
            .listRowInsets(EdgeInsets())
            .listRowBackground(Color.clear)

            if let catalog = store.state(player.game).catalog, let report {
                let scope = hot ? report.hot : report.all
                if scope.songs.isEmpty {
                    Text("当前范围没有可统计的歌曲").foregroundStyle(.secondary)
                } else {
                    Section {
                        OverPowerSummaryView(points: scope.points, coverage: L10n.text("已记录歌曲"),
                                             recorded: scope.recordedCount, total: scope.songs.count)
                    }
                    Section {
                        Picker("歌曲明细", selection: $byLevel) {
                            Text("歌曲明细").tag(false)
                            Text("按谱面等级").tag(true)
                        }.pickerStyle(.segmented)
                        if !byLevel {
                            Picker("成绩记录", selection: $recorded) {
                                Text("已记录").tag(true)
                                Text("未记录").tag(false)
                            }
                            .pickerStyle(.menu)
                            .tint(.secondary)
                            .accessibilityIdentifier("overpower-record-filter")
                        }
                    }
                    Section {
                        if byLevel {
                            ForEach(levelOrder.levels(scope: scope), id: \.level) { level in
                                Button { selectedLevel = level.level } label: {
                                    VStack(alignment: .leading, spacing: 6) {
                                        HStack {
                                            Text("Lv. " + level.level).font(.headline)
                                            Spacer()
                                            Text(level.points.rateText).monospacedDigit()
                                            Image(systemName: "chevron.right").font(.caption).foregroundStyle(.tertiary)
                                        }
                                        ProgressView(value: level.points.percent, total: 100)
                                        Text(L10n.format("已记录谱面 @1 / @2", "\(level.recordedCount)", "\(level.charts.count)"))
                                            .font(.caption).foregroundStyle(.secondary)
                                    }.padding(.vertical, 4).contentShape(.rect)
                                }.buttonStyle(.plain)
                            }
                        } else {
                            let songs = songOrder.songs(scope: scope, recorded: recorded)
                            if songs.isEmpty { Text("没有符合条件的歌曲").foregroundStyle(.secondary) }
                            ForEach(songs, id: \.songId) { song in
                                OverPowerScoreRow(player: player, catalog: catalog, chart: song.displayChart, points: song.points, songTotal: true)
                            }
                        }
                    }
                }
            } else if store.state(player.game).catalog == nil {
                MissingCatalog(game: player.game)
            } else if failed {
                ContentUnavailableView(L10n.text("无法读取 OVER POWER"), systemImage: "exclamationmark.triangle")
            } else {
                ProgressView(L10n.text("正在加载…"))
            }
        }
        .pageTabList()
        .navigationTitle("OVER POWER")
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                OverPowerSortMenu(order: byLevel ? $levelOrder : $songOrder, levels: byLevel)
            }
        }
        .navigationDestination(item: $selectedLevel) { level in
            if let catalog = store.state(player.game).catalog, let report {
                OverPowerLevelView(player: player, catalog: catalog, level: level, hot: hot, report: report)
            } else {
                ProgressView()
            }
        }
    }
}
