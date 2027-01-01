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
            OngekiScoreBadges(combo: best.fullCombo, bell: best.fullChain, rank: compact ? nil : best.rank,
                              stars: level > 0 ? Int(level) : -1, playCount: best.playCount, font: compact ? .caption2.bold() : .caption.bold())
        } else {
            ScoreStatusBadges(
                clear: best.clear, combo: best.fullCombo, chain: best.fullChain,
                tint: difficultyStyle(sheet.difficulty, type: sheet.type), rank: compact ? nil : best.rank, showClear: !compact
            )
        }
    }
}

struct OngekiScoreBadges: View {
    let combo: String?
    let bell: String?
    var rank: String?
    var stars = -1
    var playCount: Int?
    var font: Font = .caption.bold()

    var body: some View {
        FilterFlowLayout(spacing: 4) {
            if let rank { ScoreRankBadge(rank: rank, font: font) }
            if stars >= 0 { PlatinumStarBadge(level: stars, font: font) }
            if let combo, !combo.isEmpty {
                ScoreRankBadge(rank: combo == "FC" ? "A" : "S", label: combo, font: font)
            }
            if let bell, !bell.isEmpty {
                ScoreRankBadge(rank: "AA", label: bell, font: font)
            }
            if let playCount {
                ScoreTintBadge(text: "PC: \(playCount)", tint: .teal, font: font)
            }
        }
    }
}

struct PlatinumStarBadge: View {
    let level: Int
    var font: Font = .caption.bold()
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let tint = Color(hex: ThemeUtils.dxStarBadgeHex(min(5, level), highContrastOnLight: scheme == .light))
        PlatinumStars(level: level).scoreBadgeStyle(tint: tint, font: font)
    }
}
