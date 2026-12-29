import Shared
import SwiftUI

struct BestScoreBadges: View {
    let sheet: DetailSheet
    let best: DetailRecord
    var compact = false

    var body: some View {
        if sheet.context.profile.game == .maimai {
            SongDetailScoreBadges(
                dxScore: best.dxScore, maxDxScore: (sheet.total ?? 0) * 3,
                fc: best.fc, fs: best.fs, playCount: best.playCount, rank: compact ? nil : best.rank
            )
        } else {
            ScoreStatusBadges(
                clear: best.clear, combo: best.fullCombo, chain: best.fullChain,
                tint: difficultyStyle(sheet.difficulty, type: sheet.type), rank: compact ? nil : best.rank, showClear: !compact
            )
        }
    }
}
