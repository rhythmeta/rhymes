import Shared
import SwiftUI

struct BestSettingsSheet: View {
    let player: Profile
    let data: GameData
    @Binding var options: BestOptions
    private var game: Game { player.game }

    var body: some View {
        let defaults = BestOptions(game: game)
        let index = data.versions
        FilterFormSheet(title: L10n.text("Best 表设置"), canReset: options != defaults, reset: { options = defaults }) {
            Section {
                Toggle(isOn: $options.theoretical) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(game == .ongeki ? L10n.text("理论 B110") : L10n.text("理论 B50"))
                        Text("显示当前版本的理论最高 Rating").font(.footnote).foregroundStyle(.secondary)
                    }
                }
                Picker("游戏版本", selection: $options.version) {
                    Text("自动").tag(String?.none)
                    ForEach(index.serverOptions(game: game, server: player.server), id: \.self) { version in
                        Text(index.serverBadge(game: game, server: player.server, version: version)).tag(Optional(version))
                    }
                }.tint(.secondary)
                if game == .maimai {
                    Picker("计算定数", selection: $options.constant) {
                        ForEach([BestOptions.Constant.server, .fitted, .version], id: \.self) { mode in
                            Text(mode == .server ? L10n.text(mode.rawValue) : L10n.format("使用@1", L10n.text(mode.rawValue))).tag(mode)
                        }
                    }.tint(.secondary)
                }
            }
            if game != .ongeki {
                Section {
                    BestCapacitySlider(title: L10n.text("旧曲"), value: $options.old, standard: defaults.old)
                    BestCapacitySlider(title: L10n.text("新曲"), value: $options.recent, standard: defaults.recent)
                } header: {
                    Text("容量设置")
                } footer: {
                    Text(L10n.format("当前总计 @1 首", "\(options.old + options.recent)"))
                }
            }
            BestFilters(game: game, catalog: data.catalog, categories: data.catalog?.filterCategories.filter {
                !$0.localizedCaseInsensitiveContains("utage") && !$0.contains("宴")
            } ?? [], options: $options)
        }
    }
}
