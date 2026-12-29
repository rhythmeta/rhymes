import Shared
import SwiftUI

struct ScoreEntryBestCard: View {
    let sheet: DetailSheet
    let best: DetailRecord

    var body: some View {
        Section("score.entry.currentBest") {
            VStack(alignment: .leading, spacing: 8) {
                Text(best.displayValue)
                    .font(.title3.bold()).fontDesign(.rounded).monospacedDigit()
                BestScoreBadges(sheet: sheet, best: best)
            }
            .padding(.vertical, 4)
            .accessibilityElement(children: .combine)
        }
    }
}
