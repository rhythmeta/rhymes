import Shared
import SwiftUI

@Observable final class ChuniCollection {
    private(set) var index: IosChuniIndex?
    private(set) var failed = false
    private(set) var loading = false

    func load(_ source: ChuniCollectibleStore) async {
        guard !loading else { return }
        loading = true
        failed = false
        defer { loading = false }
        do {
            try await IosCollectibles.shared.load(store: source) { self.index = $0 }
        } catch {
            guard !Task.isCancelled else { return }
            if index == nil { index = IosCollectibles.shared.builtins() }
            failed = true
        }
    }
}
