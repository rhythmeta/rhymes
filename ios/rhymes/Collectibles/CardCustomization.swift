import Shared
import SwiftUI

struct CardCustomization: View {
    let mode: Int
    let patches: [CardPatch]
    @Binding var value: Int
    @Environment(\.dismiss) private var dismiss

    private var settings: CardAppearance { CardAppearance(value: Int32(value)) }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if !patches.isEmpty {
                        toggle(.attribute, "属性图标")
                        toggle(.rarity, "稀有度")
                        if patches.contains(where: { $0.id == 2 }) { toggle(.emblem, "所属徽标") }
                        if patches.contains(where: { $0.id == 3 }) { toggle(.name, "角色名与卡名") }
                    }
                    toggle(.power, "最大攻击力")
                    toggle(.stars, "星数")
                    toggle(.skill, "技能")
                } header: {
                    Text(L10n.text(mode == 0 ? "原图" : mode == 1 ? "普通印刷" : "镭射印刷"))
                } footer: {
                    if patches.isEmpty { Text("这张卡没有可分离的原图图层。") }
                }
                Section("解花标记") {
                    Picker("解花标记", selection: bloom) {
                        Text("隐藏").tag(Int32(0))
                        Text("解花").tag(Int32(1))
                        Text("超解花").tag(Int32(2))
                    }.pickerStyle(.segmented)
                }
                Section {
                    Button(L10n.text(patches.isEmpty ? "隐藏附加信息" : "全部隐藏")) { applyPreset(hideAll: true) }
                    Button("恢复默认") { applyPreset(hideAll: false) }
                }
            }
            .navigationTitle("自定义卡面")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成", systemImage: "checkmark") { dismiss() }
                }
            }
        }
    }

    private func applyPreset(hideAll: Bool) {
        value = Int(settings.preset(mode: Int32(mode), hideAll: hideAll, layered: !patches.isEmpty).value)
    }

    private var bloom: Binding<Int32> {
        Binding(get: { settings.bloom }, set: { value = Int(settings.withBloom(index: $0).value) })
    }

    private func toggle(_ label: CardLabel, _ title: LocalizedStringKey) -> some View {
        Toggle(title, isOn: Binding(get: { settings.shows(label: label) }, set: { enabled in
            if settings.shows(label: label) != enabled { value = Int(settings.toggle(label: label).value) }
        }))
    }
}
