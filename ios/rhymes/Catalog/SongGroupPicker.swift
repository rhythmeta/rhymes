import SwiftUI

struct SongGroupPicker: View {
    @Binding var showingRecent: Bool

    var body: some View {
        Picker("曲目分组", selection: $showingRecent) {
            Text("新曲").tag(true)
            Text("旧曲").tag(false)
        }
        .pickerStyle(.segmented)
        .listRowInsets(EdgeInsets())
        .listRowSeparator(.hidden)
        .listRowBackground(Color.clear)
    }
}
