import Shared
import SwiftUI

struct ScanModelRow: View {
    let game: Game
    let state: ScanModelState
    @State private var confirming = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text(game.label).font(.headline)
                    Text(status).font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                if state.checking {
                    ProgressView()
                } else if state.progress != nil {
                    Button("取消", action: state.cancel)
                } else if state.installed == nil || state.update || state.error != nil {
                    Button(state.error != nil ? L10n.text("重试") : state.update ? L10n.text("更新") : L10n.text("下载")) {
                        if state.installed != nil && state.error != nil { Task { await state.check() } }
                        else { state.download() }
                    }
                } else {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                }
            }
            if let bytes = state.progress, state.size > 0 {
                ProgressView(value: Double(bytes), total: Double(state.size))
            }
            if let error = state.error { Text(error).foregroundStyle(.secondary).font(.footnote) }
        }
        .buttonStyle(.borderless)
        .padding(.vertical, 4)
        .swipeActions(allowsFullSwipe: false) {
            if !state.busy && (state.installed != nil || state.damaged) {
                Button("删除", systemImage: "trash", role: .destructive) { confirming = true }
            }
        }
        .confirmationDialog(L10n.format("删除 @1 扫描模型？", "\(game.label)"), isPresented: $confirming, titleVisibility: .visible) {
            Button("删除", role: .destructive, action: state.clear)
        } message: { Text("再次识别歌曲和成绩前需要重新下载。") }
    }

    private var status: String {
        if let bytes = state.progress {
            guard state.size > 0 else { return L10n.text("正在准备下载…") }
            if bytes >= state.size { return L10n.text("正在校验并编译模型…") }
            return "\(size(bytes)) / \(size(state.size))"
        }
        if state.checking { return L10n.text("正在检查…") }
        let label = state.update ? L10n.text("可更新") : state.installed == nil ? L10n.text("未安装") : L10n.text("已安装")
        return state.size > 0 ? label + " · " + size(state.size) : label
    }

    private func size(_ bytes: Int64) -> String {
        ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file)
    }
}
