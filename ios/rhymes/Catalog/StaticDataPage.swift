import SwiftUI
import Shared

struct StaticDataPage: View {
    @Environment(AppStore.self) private var store

    @State private var scan: Bool

    init(scan: Bool = false) { _scan = State(initialValue: scan) }

    var body: some View {
        let states = Game.entries.compactMap { store.state($0).status }
        let checking = states.count < Game.entries.count || states.contains {
            $0.stage == .checking || $0.stage == .restoring
        }
        let busy = checking || states.contains { $0.busy }
        let hasUpdates = states.contains { $0.stage != .ready }

        List {
            Section {
                Picker("静态数据", selection: $scan) {
                    Text("曲库").tag(false)
                    Text("扫描").tag(true)
                }
                .pickerStyle(.segmented)
                .listRowInsets(EdgeInsets())
                .listRowSeparator(.hidden)
                .listRowBackground(Color.clear)
            }
            if scan {
                Section {
                    ForEach([Game.maimai, .chunithm], id: \.self) { game in
                        ScanModelRow(game: game, state: store.scanModels.state(game))
                    }
                } header: { Text("扫描模型") } footer: {
                    Text("按游戏分别下载，识别在本机完成。左滑可删除已安装的模型。")
                }
            } else {
                DownloadCards(compact: false)
            }
        }
        .pageTabList()
        .navigationTitle("静态数据")
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            if !scan {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("全部更新", systemImage: "arrow.down.to.line") {
                        store.updates.updateAll()
                    }
                    .labelStyle(.iconOnly)
                    .tint(.primary)
                    .disabled(busy || !hasUpdates)
                }
            }
        }
        .task(id: scan) {
            if scan { await store.scanModels.check() }
            else { try? await store.updates.checkAll() }
        }
        .refreshable {
            if scan { await store.scanModels.check(); return }
            guard !busy else { return }
            try? await store.updates.checkAll()
        }
    }
}

private func fileSize(_ bytes: Int64) -> String {
    if bytes < 1_000_000 { return "\(bytes / 1_000) KB" }
    return String(format: "%.2f MB", Double(bytes) / 1_000_000)
}

private func speed(_ bytes: Int64) -> String {
    bytes < 1_000 ? "\(bytes) B/s" : fileSize(bytes) + "/s"
}

struct DownloadCards: View {
    @Environment(AppStore.self) private var store
    let compact: Bool

    var body: some View {
        ForEach(Game.entries, id: \.self) { game in
            let data = store.state(game)
            if compact {
                DownloadRow(game: game, data: data, compact: true)
                    .padding(.horizontal, 16).padding(.vertical, 12)
                    .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 20))
            } else {
                Section {
                    DownloadRow(game: game, data: data, compact: false)
                    detail(L10n.text("本地 Bundle"), data.catalog?.manifest.version ?? L10n.text("未安装"))
                    let covers = data.covers
                    let count = L10n.format("@1 / @2 张", "\(covers?.saved ?? 0)", "\(covers?.total ?? 0)")
                    if let covers, covers.active {
                        TransferRow(detail: L10n.text("本地封面 ") + count, rate: covers.bytesPerSecond,
                                    progress: Double(covers.fraction))
                    } else {
                        HStack {
                            detail(L10n.text("本地封面"), data.catalog == nil ? L10n.text("未安装") : count)
                            if let covers, covers.failed > 0 {
                                Spacer()
                                Button("重试") { store.updates.retryCovers(game: game) }
                                    .buttonStyle(.borderless)
                                    .disabled(data.status?.busy != false)
                            }
                        }
                    }
                    if let remote = data.status?.remote {
                        HStack {
                            detail(L10n.text("最新 Bundle"), remote.version)
                            if let bytes = remote.bytes {
                                Spacer()
                                Text(fileSize(bytes.int64Value)).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
        }
    }

    private func detail(_ title: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title)
            Text(value).font(.subheadline).foregroundStyle(.secondary)
        }
    }
}

private struct DownloadRow: View {
    @Environment(AppStore.self) private var store
    let game: Game
    let data: GameData
    let compact: Bool

    private func message(_ status: BundleStatus) -> String {
        switch status.stage {
        case .restoring: L10n.text("正在读取本地曲库")
        case .checking: L10n.text("正在检查版本")
        case .available:
            (data.catalog == nil ? L10n.text("可下载") : L10n.text("发现新版本")) +
                (compact ? status.remote?.bytes.map { " · " + fileSize($0.int64Value) } ?? "" : "")
        case .downloading: L10n.text("正在下载")
        case .verifying: L10n.text("正在校验和解析曲库")
        case .applying: L10n.text("正在应用更新")
        case .ready: L10n.text("已是最新")
        case .failed: status.error ?? L10n.text("更新失败")
        case .cancelled: L10n.text("已取消下载")
        default: L10n.text("等待检查")
        }
    }

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(game.label).font(.body)
                    Text(data.status.map(message) ?? L10n.text("正在读取本地曲库"))
                        .font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                if let status = data.status {
                    control(status).frame(width: 44, height: 44)
                }
            }
            if let status = data.status, [.downloading, .verifying, .applying].contains(status.stage) {
                Divider()
                let downloading = status.stage == .downloading
                TransferRow(
                    detail: fileSize(status.downloaded) + (status.total.map { " / " + fileSize($0.int64Value) } ?? ""),
                    rate: downloading ? status.bytesPerSecond : nil,
                    progress: downloading ? status.progress?.doubleValue : nil
                )
            }
        }
    }

    @ViewBuilder private func control(_ status: BundleStatus) -> some View {
        if compact && status.stage == .ready {
            Image(systemName: "checkmark").font(.headline).foregroundStyle(.tint)
        } else if status.stage == .downloading {
            Button {
                store.updates.cancel(game: game)
            } label: {
                ZStack {
                    Circle().stroke(.tint.opacity(0.2), lineWidth: 2)
                    Circle().trim(from: 0, to: status.progress?.doubleValue ?? 0)
                        .stroke(.tint, lineWidth: 2).rotationEffect(.degrees(-90))
                    Image(systemName: "stop.fill").font(.caption)
                }.frame(width: 26, height: 26).frame(width: 44, height: 44).contentShape(.rect)
            }.buttonStyle(.borderless).accessibilityLabel(L10n.text("取消下载 ") + game.label)
        } else if status.busy {
            DelayedFeedback(active: true) { if $0 { ProgressView() } }
        } else {
            let retry = status.stage == .failed || status.stage == .cancelled
            let reinstall = status.stage == .ready
            let action = retry ? L10n.text("重试") : reinstall ? L10n.text("重新下载") : data.catalog == nil ? L10n.text("下载") : L10n.text("更新")
            Button {
                store.updates.update(game: game, reinstall: reinstall)
            } label: {
                Image(systemName: retry || reinstall ? "arrow.clockwise.circle" : "arrow.down.circle")
                    .font(.system(size: 26)).frame(width: 44, height: 44).contentShape(.rect)
            }.buttonStyle(.borderless).accessibilityLabel(action + " " + game.label)
        }
    }
}

private struct TransferRow: View {
    let detail: String
    let rate: Int64?
    let progress: Double?

    var body: some View {
        VStack(spacing: 8) {
            HStack {
                Text(detail)
                Spacer()
                if let rate { Text(speed(rate)).foregroundStyle(.secondary) }
            }
            .font(.subheadline).monospacedDigit()
            ProgressView(value: progress).progressViewStyle(.linear)
        }
    }
}
