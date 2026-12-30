import Shared
import SwiftUI

struct DetailFolderPicker: View {
    let sheet: DetailSheet
    @Environment(\.dismiss) private var dismiss
    @Environment(AppStore.self) private var store
    private var mai: Bool { sheet.context.profile.game == .maimai }
    @State private var summaries: [IosFolderSummary]?
    @State private var changes = Set<String>()
    @State private var saving = false
    @State private var actions = FolderActions()

    var body: some View {
        let profile = sheet.context.profile
        let initial = store.library.map { sheet.context.memberships(data: $0, chart: sheet.chart) } ?? []
        NavigationStack {
            List {
                Section {
                    Button("新建收藏夹", systemImage: "folder.badge.plus") { actions.edit() }
                }
                if let summaries {
                    if summaries.isEmpty {
                        ContentUnavailableView("collections_picker_empty", systemImage: "rectangle.stack",
                                               description: Text("新建收藏夹即可加入当前谱面。"))
                            .listRowBackground(Color.clear)
                    } else {
                        Section {
                            ForEach(summaries, id: \.folder.id) { summary in
                                row(summary, containsChart: initial.contains(summary.folder.id))
                            }
                        }
                    }
                }
            }
            .overlay { if summaries == nil { ProgressView() } }
            .task(id: store.library) {
                guard let data = store.library else { return }
                let rows = try? await IosCollections.shared.summaries(data: data, profile: profile, catalog: sheet.context.catalog)
                if !Task.isCancelled { summaries = rows ?? [] }
            }
            .modifier(FolderDialogs(actions: actions, game: profile.game,
                initialChart: SharedChart(songId: sheet.context.song.id, chartType: sheet.chart.type, difficulty: sheet.chart.difficulty)))
            .navigationTitle("collections_picker_title")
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
        .disabled(saving)
        .interactiveDismissDisabled(saving)
        .presentationDetents(mai ? [.large] : [.medium, .large])
    }

    private func row(_ summary: IosFolderSummary, containsChart: Bool) -> some View {
        let folder = summary.folder
        let selected = containsChart != changes.contains(folder.id)
        let count = Int(summary.count) + (selected ? 1 : 0) - (containsChart ? 1 : 0)
        return Button {
            changes.formSymmetricDifference([folder.id])
        } label: {
            HStack(spacing: 12) {
                FolderPreview(rows: summary.previews, catalog: sheet.context.catalog, game: sheet.context.profile.game)
                VStack(alignment: .leading, spacing: 3) {
                    Text(folder.name).foregroundStyle(.primary)
                    Text(L10n.format("@1 张谱面", "\(count)")).font(.caption).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
                Image(systemName: selected ? "checkmark.square.fill" : "square")
                    .font(.title3).foregroundStyle(selected ? Color.accentColor : .secondary).frame(width: 24)
            }.contentShape(.rect)
        }
        .buttonStyle(.plain).accessibilityIdentifier("collection-picker-" + folder.id)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func save() {
        if changes.isEmpty { dismiss(); return }
        guard !saving else { return }
        saving = true
        Task { [changes] in
            defer { saving = false }
            let saved = await store.save { data in
                let selected = sheet.context.memberships(data: data, chart: sheet.chart).symmetricDifference(changes)
                return try? sheet.context.updateFolders(data: data, chart: sheet.chart, selected: selected)
            }
            if saved { dismiss() }
        }
    }
}
