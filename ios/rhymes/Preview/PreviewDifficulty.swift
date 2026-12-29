import Shared
import SwiftUI

struct PreviewSheet: Identifiable {
    let choice: PreviewChoice
    var id: String { choice.sheet.difficulty }
    var label: String {
        let level = choice.sheet.level()
        switch level {
        case "WE", "宴": return id.trimmingCharacters(in: .whitespaces).isEmpty ? level : id
        case "Re:M": return "ReM"
        default: return level
        }
    }
}

struct PreviewDifficulty: View {
    let options: [PreviewSheet]
    let selectedID: String?
    let onSelect: (PreviewSheet) -> Void

    var body: some View {
        Picker("难度", selection: Binding(
            get: { selectedID ?? "" },
            set: { id in
                if let sheet = options.first(where: { $0.id == id }) { onSelect(sheet) }
            }
        )) {
            ForEach(options) { sheet in Text(sheet.label).tag(sheet.id) }
        }
        .pickerStyle(.segmented)
    }
}
