import SwiftUI

struct ScoreEntryStatusMenu: View {
    let title: String
    let symbol: String
    let options: [String]
    @Binding var selection: String

    var body: some View {
        Picker(selection: $selection) {
            ForEach(options, id: \.self) { value in
                Text(value.isEmpty ? L10n.text("无") : value == "SYNC" ? "Sync" : L10n.gameLabel(value)).tag(value)
            }
        } label: {
            Label(title, systemImage: symbol)
        }
        .pickerStyle(.menu)
        .tint(.secondary)
    }
}
