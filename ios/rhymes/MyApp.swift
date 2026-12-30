import SwiftUI

@main struct RhymesApp: App {
    @UIApplicationDelegateAdaptor(ScannerOrientationPolicy.self) private var orientationPolicy
    @State private var store: AppStore

    init() {
        L10n.install()
        _store = State(initialValue: AppStore())
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environment(store)
                .tint(.indigo)
        }
    }
}
