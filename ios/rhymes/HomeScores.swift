import Shared
import SwiftUI

struct HomeScores: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(AppStore.self) private var store
    let player: Profile
    @State private var query = ""

    var body: some View {
        let history = store.library?.plays.filter { $0.profileId == player.id } ?? []
        Group {
            if history.isEmpty {
                ContentUnavailableView("暂无成绩", systemImage: "list.bullet.rectangle")
            } else {
                List {
                    rows(history.filter { query.isEmpty || $0.title.localizedStandardContains(query) }
                        .sorted { $0.playedAt > $1.playedAt })
                }.searchable(text: $query, prompt: "曲名")
            }
        }.navigationTitle("成绩查询")
    }

    private func rows(_ plays: [Play]) -> some View {
        ForEach(Array(plays.enumerated()), id: \.offset) { _, play in
            HStack {
                VStack(alignment: .leading) {
                    Text(play.title).font(.headline)
                    Text(play.chartType + " " + play.difficulty).font(.caption.bold())
                        .chartInk(.chart(play.difficulty, game: player.game, scheme: scheme))
                }
                Spacer()
                if let mai = play.result as? ResultValueMai {
                    Text(mai.achievement.formatted(.number.precision(.fractionLength(4))) + "%")
                } else if let chuni = play.result as? ResultValueChuni {
                    Text(chuni.score.formatted())
                }
            }.monospacedDigit()
        }
    }
}
