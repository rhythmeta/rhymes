import SwiftUI
import Shared

struct ProfileRow: View {
    @Environment(AppStore.self) private var store
    let profile: Profile
    let current: Bool
    let edit: () -> Void
    @State private var deleting = false

    var body: some View {
        Button {
            if !current { Task { await store.select(profile) } }
        } label: {
            HStack(spacing: 14) {
                Avatar(game: profile.game, file: profile.avatarFile, size: 48)
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(profile.name).font(.headline).lineLimit(1)
                        Text(profile.server.label).font(.caption).fixedSize()
                            .padding(.horizontal, 6).padding(.vertical, 2)
                            .foregroundStyle(profile.server.color)
                            .background(profile.server.color.opacity(0.15), in: .capsule)
                        if current {
                            Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                                .font(.caption).accessibilityHidden(true)
                        }
                    }
                    Text(store.subtitle(profile)).font(.caption).foregroundStyle(.secondary).lineLimit(2)
                }
                Spacer(minLength: 0)
                if current {
                    Text("当前档案").font(.caption2).foregroundStyle(.green)
                        .padding(.horizontal, 8).padding(.vertical, 3)
                        .background(.green.opacity(0.1), in: .capsule).fixedSize()
                }
            }
            .padding(.vertical, 4).contentShape(.rect)
        }
        .buttonStyle(.plain)
        .overlay(alignment: .trailing) {
            Color.clear.frame(width: 44, height: 44).allowsHitTesting(false)
                .confirmationDialog("删除档案？", isPresented: $deleting, titleVisibility: .visible) {
                    if !current {
                        Button("删除", role: .destructive) { store.delete(profile) }
                    }
                    Button("取消", role: .cancel) {}
                } message: {
                    Text(L10n.format("将删除「@1」的档案、头像和全部本地成绩。此操作无法撤销。", "\(profile.name)"))
                }
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            if !current { Button("删除", systemImage: "trash") { deleting = true }.tint(.red) }
            Button("编辑", systemImage: "pencil", action: edit).tint(.blue)
        }
        .contextMenu {
            Button("编辑", systemImage: "pencil", action: edit)
            if !current {
                Button("删除", systemImage: "trash", role: .destructive) { deleting = true }
            }
        }
    }
}
