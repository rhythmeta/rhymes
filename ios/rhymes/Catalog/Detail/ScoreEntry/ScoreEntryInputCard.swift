import SwiftUI

struct ScoreEntryInputCard: View {
    @Binding var draft: ScoreEntryDraft
    @Binding var focused: Bool
    @Binding var dxFocused: Bool
    @ScaledMetric(relativeTo: .body) private var size = 17

    var body: some View {
        let rank = draft.rank
        Section("成绩") {
            VStack(spacing: 14) {
                Text(rank)
                    .font(.largeTitle.bold()).fontDesign(.rounded)
                    .foregroundStyle(draft.mai && rank != "—" ? RatingUtils.colorForRank(rank) : scoreRankColor(rank))
                    .accessibilityLabel(Text("score.entry.rank"))
                    .accessibilityValue(Text(rank == "—" ? String(localized: "score.entry.rank.pending") : rank))
                ScoreNumberField(text: $draft.value, focused: $focused,
                                 placeholder: draft.mai ? L10n.text("达成率 (%)") : draft.ongeki ? "TECHNICAL SCORE" : L10n.text("分数"),
                                 fontSize: size, decimal: draft.mai, acceptedText: draft.acceptValue)
                    .padding(.horizontal, 12).frame(minHeight: 46)
                    .background(Color(.tertiarySystemFill), in: .rect(cornerRadius: 12))
                    .accessibilityIdentifier("score-entry-score")
                if draft.mai || draft.ongeki {
                    let ps = draft.maxPlatinum > 0 ? "PLATINUM SCORE / \(draft.maxPlatinum)" : "PLATINUM SCORE"
                    let dx = draft.maxDxScore > 0 ? L10n.format("DX 分数 / @1", "\(draft.maxDxScore)") : L10n.text("DX 分数")
                    ScoreNumberField(text: draft.ongeki ? $draft.platinum : $draft.dx, focused: $dxFocused,
                                     placeholder: draft.ongeki ? ps : dx, fontSize: size,
                                     acceptedText: draft.ongeki ? draft.acceptPlatinum : draft.acceptDxScore)
                        .padding(.horizontal, 12).frame(minHeight: 46)
                        .background(Color(.tertiarySystemFill), in: .rect(cornerRadius: 12))
                }
            }
            .padding(.vertical, 4)
        }
    }
}
