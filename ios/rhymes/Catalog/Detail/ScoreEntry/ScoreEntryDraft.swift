import Foundation
import Shared

struct ScoreEntryDraft: Equatable {
    let mai: Bool
    let maxDxScore: Int
    var value = ""
    var dx = ""
    var combo = ""
    var sync = ""
    var clear = "CLEAR"

    init(sheet: DetailSheet, best: DetailRecord?) {
        mai = sheet.context.profile.game == .maimai
        maxDxScore = (sheet.total ?? 0) * 3
        guard let best else { return }
        if mai {
            let rate = best.rate.formatted(.number.locale(Locale(identifier: "en_US_POSIX")).precision(.fractionLength(4)))
            value = acceptRate(rate) ?? ""
            if best.dxScore > 0 { dx = acceptDxScore(String(best.dxScore)) ?? "" }
            combo = best.fc.map(ThemeUtils.normalizeFC) ?? ""
            sync = best.fs.map(ThemeUtils.normalizeFS) ?? ""
        } else {
            value = String(best.score)
            clear = best.clear ?? "CLEAR"
            combo = best.fullCombo ?? ""
            sync = best.fullChain ?? ""
        }
    }

    var result: Double? {
        guard !value.isEmpty, acceptValue(value) != nil, acceptDxScore(dx) != nil else { return nil }
        return Double(value)
    }

    var rank: String {
        guard let result else { return "—" }
        return ChartDetailsKt.chartRanks.first {
            mai ? result >= $0.achievement : result >= Double($0.score)
        }?.name ?? "—"
    }

    func acceptValue(_ raw: String) -> String? {
        if mai { return acceptRate(raw) }
        if raw.isEmpty { return "" }
        let digits = raw.replacing(",", with: "").trimmingCharacters(in: .whitespaces)
        guard digits.count <= 7, digits.allSatisfy(\.isNumber),
              let score = Int32(digits), (0...1_010_000).contains(score) else { return nil }
        return digits
    }

    private func acceptRate(_ raw: String) -> String? {
        if raw.isEmpty { return "" }
        let normalized = raw.replacing(",", with: ".")
        let text = normalized.hasPrefix(".") ? "0" + normalized : normalized
        let parts = text.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count <= 2, parts[0].count <= 3,
              parts.count == 1 || parts[1].count <= 4,
              parts.allSatisfy({ $0.utf8.allSatisfy { (48...57).contains($0) } }),
              let rate = Double(text), (0...101).contains(rate) else { return nil }
        return text
    }

    func acceptDxScore(_ raw: String) -> String? {
        if raw.isEmpty { return "" }
        guard raw.utf8.allSatisfy({ (48...57).contains($0) }), let score = Int32(raw),
              maxDxScore == 0 || score <= maxDxScore else { return nil }
        return raw
    }
}
