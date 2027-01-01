import Shared
import SwiftUI

struct PlateFilterSheet: View {
    let game: Game
    let groups: [PlateGroup]
    @Binding var selection: PlateSelection

    private var defaults: PlateSelection { PlateSelection(game: game).resolved(in: groups, game: game) }

    private var versions: [PlateGroup] {
        let goal = selection.goal
        let candidates = groups.filter { game == .maimai || $0.goals.contains(goal) }
        if selection.ranked {
            return candidates.map { ($0, $0.progress(goal: goal, difficulty: selection.difficulty)) }
                .sorted { $0.1 > $1.1 }.map(\.0)
        }
        let newest = candidates.reversed()
        return newest.filter { !$0.classic } + newest.filter(\.classic)
    }

    var body: some View {
        FilterFormSheet(title: L10n.text("筛选牌子"), canReset: selection != defaults, reset: { selection = defaults }) {
            Section("快速筛选") {
                Toggle("只看未完成", isOn: $selection.remaining)
                Picker("版本排序", selection: $selection.ranked) {
                    Text("完成度优先").tag(true)
                    Text("最新版本优先").tag(false)
                }.tint(.secondary)
            }
            if let group = groups.first(where: { $0.name == selection.version }) {
                Section("版本") {
                    FilterChoices(options: versions.map(\.name), selection: choice(group.name) { name in
                        if let next = groups.first(where: { $0.name == name }) { selection.select(next) }
                    }, displayValue: { name in
                        guard let item = groups.first(where: { $0.name == name }) else { return name }
                        return game == .ongeki ? item.prefix + " · " + item.displayName : item.displayName
                    },
                    singleSelection: true)
                }
                Section {
                    FilterChoices(options: group.difficulties, selection: choice(selection.difficulty) { selection.difficulty = $0 },
                                  displayValue: PlateSelection.label, tint: {
                        $0.isEmpty ? ChartInk(level: "", base: .blue) : ChartInk.chart($0, game: game, scheme: .light)
                    }, singleSelection: true)
                } header: {
                    Text("难度")
                } footer: {
                    if selection.goal == .forever {
                        Text("难度仅筛选下方谱面，Forever 进度按全部难度统计。")
                    }
                }
                Section {
                    let goals = game == .maimai ? group.goals : PlateGoal.entries.filter { goal in
                        groups.contains { $0.goals.contains(goal) }
                    }
                    FilterChoices(options: goals.map(\.label), selection: choice(selection.goal.label) { label in
                        guard let goal = goals.first(where: { $0.label == label }) else { return }
                        var next = selection
                        next.goal = goal
                        selection = next.resolved(in: groups, game: game)
                    }, singleSelection: true)
                } header: {
                    Text(game == .ongeki ? L10n.text("plate_metric") : L10n.text("牌子类型"))
                } footer: {
                    Text(game == .ongeki ? L10n.text("ongeki_plate_rule") : selection.goal.localizedRequirement)
                }
            }
        }
    }

    private func choice(_ value: String, change: @escaping (String) -> Void) -> Binding<Set<String>> {
        Binding(get: { [value] }, set: { if let next = $0.first, next != value { change(next) } })
    }
}
