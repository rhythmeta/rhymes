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
                    Button(state.error != nil ? "重试" : state.update ? "更新" : "下载") {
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
        .confirmationDialog("删除 \(game.label) 扫描模型？", isPresented: $confirming, titleVisibility: .visible) {
            Button("删除", role: .destructive, action: state.clear)
        } message: { Text("再次识别歌曲和成绩前需要重新下载。") }
    }

    private var status: String {
        if let bytes = state.progress {
            guard state.size > 0 else { return "正在准备下载…" }
            if bytes >= state.size { return "正在校验并编译模型…" }
            return "\(size(bytes)) / \(size(state.size))"
        }
        if state.checking { return "正在检查…" }
        let label = state.update ? "可更新" : state.installed == nil ? "未安装" : "已安装"
        return state.size > 0 ? label + " · " + size(state.size) : label
    }

    private func size(_ bytes: Int64) -> String {
        ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file)
    }
}
