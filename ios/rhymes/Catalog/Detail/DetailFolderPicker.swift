import Shared
import SwiftUI

struct DetailFolderPicker: View {
    let sheet: DetailSheet
    @Environment(\.dismiss) private var dismiss
    @Environment(AppStore.self) private var store
    private var mai: Bool { sheet.context.profile.game == .maimai }
    private var folders: [BackupCollection] { store.library.map { sheet.context.folders(data: $0) } ?? [] }
    private var initial: Set<String> { store.library.map { sheet.context.memberships(data: $0, chart: sheet.chart) } ?? [] }
    @State private var selected = Set<String>()

    var body: some View {
        NavigationStack {
            List {
                if folders.isEmpty {
                    ContentUnavailableView(mai ? String(localized: "collections_picker_empty") : "还没有收藏夹", systemImage: "rectangle.stack",
                                           description: mai ? nil : Text("前往主页的「收藏夹」新建一个，再回来收下这张谱面。"))
                        .listRowBackground(Color.clear)
                }
                ForEach(folders, id: \.id) { collection in
                    let isSelected = selected.contains(collection.id)
                    let items = (store.library?.collectionItems[sheet.context.profile.game] ?? []).filter { $0.collectionId == collection.id }
                    let containsChart = initial.contains(collection.id)
                    Button {
                        if isSelected { selected.remove(collection.id) } else { selected.insert(collection.id) }
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: isSelected ? "checkmark.square.fill" : "square")
                                .font(.title3).foregroundStyle(isSelected ? Color.accentColor : .secondary).frame(width: 24)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(collection.name).foregroundStyle(.primary)
                                Text("\(items.count + (isSelected ? 1 : 0) - (containsChart ? 1 : 0)) 张谱面")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer(minLength: 0)
                        }.contentShape(.rect)
                    }
                    .buttonStyle(.plain).accessibilityIdentifier("collection-picker-" + collection.id)
                    .accessibilityAddTraits(isSelected ? .isSelected : [])
                }
            }
            .navigationTitle(mai ? String(localized: "collections_picker_title") : "加入收藏夹")
            .navigationBarTitleDisplayMode(mai ? .automatic : .inline)
            .toolbar {
                if mai {
                    ToolbarItem(placement: .confirmationAction) { Button("完成", action: save) }
                    ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                } else {
                    ToolbarItem(placement: .topBarLeading) { Button("取消", systemImage: "xmark") { dismiss() }.tint(.primary) }
                    ToolbarItem(placement: .topBarTrailing) { Button("完成", systemImage: "checkmark", action: save).tint(.primary) }
                }
            }
        }
        .presentationDetents(mai ? [.large] : [.medium, .large])
        .onAppear { selected = initial }
    }

    private func save() {
        guard let data = store.library,
              let updated = try? sheet.context.updateFolders(data: data, chart: sheet.chart, selected: selected),
              store.save(updated) else { return }
        dismiss()
    }
}
