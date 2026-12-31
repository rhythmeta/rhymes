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
        } else if let result = best.ongeki {
            let level = result.platinum.map { OngekiRating.shared.platinumLevel(score: $0.int32Value, maximum: Int32((sheet.total ?? 0) * 2)) } ?? 0
            HStack(spacing: 4) {
                if !compact { Text(best.rank) }
                if level > 0 { PlatinumStars(level: Int(level)) }
                if let combo = best.fullCombo { Text(combo) }
                if let bell = best.fullChain { Text(bell) }
            }
            .font(.caption.bold()).foregroundStyle(.secondary)
        } else {
            ScoreStatusBadges(
                clear: best.clear, combo: best.fullCombo, chain: best.fullChain,
                tint: difficultyStyle(sheet.difficulty, type: sheet.type), rank: compact ? nil : best.rank, showClear: !compact
            )
        }
    }
}
