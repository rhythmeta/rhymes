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
        FilterFormSheet(title: "Best 表设置", canReset: options != defaults, reset: { options = defaults }) {
            Section {
                Toggle(isOn: $options.theoretical) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text("理论 B50")
                        Text("显示当前版本的理论最高 Rating").font(.footnote).foregroundStyle(.secondary)
                    }
                }
                Picker("游戏版本", selection: $options.version) {
                    Text("自动").tag(String?.none)
                    ForEach(index.options(game: game), id: \.self) { version in
                        Text(index.badge(game: game, version: version)).tag(Optional(version))
                    }
                }.tint(.secondary)
                if game == .maimai {
                    Picker("计算定数", selection: $options.constant) {
                        ForEach([BestOptions.Constant.server, .fitted, .version], id: \.self) { mode in
                            Text(mode == .server ? mode.rawValue : "使用" + mode.rawValue).tag(mode)
                        }
                    }.tint(.secondary)
                }
            }
            Section {
                BestCapacitySlider(title: "旧曲", value: $options.old, standard: defaults.old)
                BestCapacitySlider(title: "新曲", value: $options.recent, standard: defaults.recent)
            } header: {
                Text("容量设置")
            } footer: {
                Text("当前总计 \(options.old + options.recent) 首")
            }
            BestFilters(game: game, categories: data.catalog?.filterCategories.filter {
                !$0.localizedCaseInsensitiveContains("utage") && !$0.contains("宴")
            } ?? [], options: $options)
        }
    }
}
