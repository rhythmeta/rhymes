import SwiftUI

@main struct RhymesApp: App {
    @State private var store = AppStore()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environment(store)
                .tint(.indigo)
        }
    }
}
