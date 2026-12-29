import Shared
import SwiftUI

struct Profiles: View {
    @Environment(AppStore.self) private var store
    @State private var editor: Editor?

    private struct Editor: Identifiable {
        let profile: Profile?
        let id = UUID()
    }

    var body: some View {
        List {
            ForEach(Game.entries, id: \.self) { game in
                let profiles = store.library?.profiles.filter { $0.game == game } ?? []
                if !profiles.isEmpty {
                    Section(game.label) {
                        ForEach(profiles, id: \.id) { profile in
                            ProfileRow(profile: profile, current: store.library?.activeId == profile.id) {
                                editor = Editor(profile: profile)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("用户档案")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("新建档案", systemImage: "plus") { editor = Editor(profile: nil) }
                    .labelStyle(.iconOnly).tint(.primary)
            }
        }
        .sheet(item: $editor) { ProfileEditor($0.profile) }
    }
}
