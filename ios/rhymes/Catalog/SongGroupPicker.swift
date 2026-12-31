import SwiftUI

enum PageTabLayout {
    static let spacing: CGFloat = 8
}

extension View {
    func songGroupPickerRow() -> some View {
        pickerStyle(.segmented)
            .listRowInsets(EdgeInsets())
            .listRowSeparator(.hidden)
            .listRowBackground(Color.clear)
    }

    func pageTabList() -> some View {
        listStyle(.insetGrouped)
            .contentMargins(.top, PageTabLayout.spacing, for: .scrollContent)
            .listSectionSpacing(PageTabLayout.spacing)
    }
}

struct SongGroupPicker: View {
    @Binding var showingRecent: Bool

    var body: some View {
        Picker("曲目分组", selection: $showingRecent) {
            Text("新曲").tag(true)
            Text("旧曲").tag(false)
        }
        .songGroupPickerRow()
    }
}
