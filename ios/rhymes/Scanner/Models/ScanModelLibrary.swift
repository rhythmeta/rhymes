import Foundation
import Observation
import Shared

final class ScanModelLibrary {
    let mai = ScanModelState(.maimai)
    let chuni = ScanModelState(.chunithm)

    func state(_ game: Game) -> ScanModelState { game == .maimai ? mai : chuni }

    func check() async {
        async let first: Void = mai.check()
        async let second: Void = chuni.check()
        _ = await (first, second)
    }
}

@Observable final class ScanModelState {
    private let storage: ScanModelStorage
    private(set) var installed: ScanInstallation?
    private(set) var remote: [ModelManifestEntry]?
    private(set) var error: String?
    private(set) var checking = false
    private(set) var progress: Int64?
    private(set) var damaged = false
    private var restored = false
    @ObservationIgnored private var restoration: Task<Void, Never>?
    @ObservationIgnored private var operation: Task<Void, Never>?
    @ObservationIgnored private var token = UUID()

    init(_ pack: ScanPack) { storage = ScanModelStorage(pack) }

    var size: Int64 { (remote ?? installed?.entries ?? []).reduce(0) { $0 + $1.size } }
    var update: Bool { installed != nil && remote != nil && installed?.entries != remote }
    var restoring: Bool { !restored && installed == nil }
    var busy: Bool { checking || progress != nil }

    func restore() async {
        if let restoration { await restoration.value; return }
        guard !restored, !busy else { return }
        checking = true
        // A page disappearing must not invalidate a usable offline installation.
        let task = Task {
            defer { checking = false; restored = true; restoration = nil }
            do { installed = try await storage.restore() }
            catch { damaged = true; self.error = L10n.text("本地模型不可用，请重新下载。") }
        }
        restoration = task
        await task.value
    }

    func check() async {
        await restore()
        guard !Task.isCancelled, !busy else { return }
        checking = true
        defer { checking = false }
        do {
            remote = try await storage.inspect()
            if !damaged { error = nil }
        } catch {
            if !Task.isCancelled { self.error = installed == nil ? L10n.text("无法获取模型清单，请重试。") : L10n.text("无法检查更新，仍可离线使用。") }
        }
    }

    func download() {
        guard !busy else { return }
        let id = UUID()
        token = id
        progress = 0
        error = nil
        operation = Task {
            defer { token = UUID(); progress = nil; operation = nil }
            do {
                if remote == nil { remote = try await storage.inspect() }
                guard let remote else { throw ScanModelError.manifest }
                installed = try await storage.install(remote) { [self] bytes in
                    Task { @MainActor in
                        guard self.token == id else { return }
                        self.progress = max(self.progress ?? 0, bytes)
                    }
                }
                damaged = false
                restored = true
            } catch {
                if !Task.isCancelled {
                    self.error = error.localizedDescription
                    remote = nil
                }
            }
        }
    }

    func cancel() { operation?.cancel() }

    func clear() {
        guard !busy else { return }
        checking = true
        Task {
            defer { checking = false }
            do {
                try await storage.clear()
                installed = nil
                damaged = false
                error = nil
            } catch { self.error = L10n.text("清理失败，请重试。") }
        }
    }
}
