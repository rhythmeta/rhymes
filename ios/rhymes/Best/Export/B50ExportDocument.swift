import Foundation
import Shared
import CoreGraphics
import UIKit

nonisolated struct B50ExportLabels {
    let player: String
    let version: String
    let noScores: String
    let emptyDescription: String
    let filterTitle = L10n.text("筛选成绩")
    let configurationTitle = L10n.text("计算配置")
    let theoreticalTitle = L10n.text("理论 B50")
    let defaultConstant = L10n.text("默认定数")
    let fittedConstant = L10n.text("拟合定数")
    let versionConstant = L10n.text("版本定数")
    let filterGroupLabels = ["difficulty": L10n.text("难度"), "level": L10n.text("定数"), "genre": L10n.text("分类"), "type": L10n.text("类型"),
                             "rank": L10n.text("评级"), "stars": L10n.text("DX 星"), "fc": "FC", "fs": "FS"]
}

nonisolated struct PosterBucket {
    let key: String
    let count: Int32
    let color: CGColor
    let proportion: CGFloat
}

// The Kotlin entries are immutable. Resolve cover paths before handing the snapshot to Core Graphics.
nonisolated struct B50ExportDocument: @unchecked Sendable {
    let mai: Bool
    let ongeki: Bool
    let platinum: [BestPosterEntry]
    let contributions: [Double]
    let platinumAverage: Double
    let ongekiFilters: String
    let recent: [BestPosterEntry]
    let old: [BestPosterEntry]
    let paths: [ObjectIdentifier: String]
    let rating: Double
    let labels: B50ExportLabels
    let options: BestOptions
    let date = Date.now
    let ranks: [PosterBucket]
    let secondary: [PosterBucket]
    let filterSummary: B50ExportFilterLayout?
    let fallbackAvatar: CGImage?
    let avatarURL: URL?
    let dark: Bool

    var entries: [BestPosterEntry] { recent + old + platinum }
    var ratingLabel: String { mai ? String(Int(rating)) : String(format: ongeki ? "%.3f" : "%.2f", rating) }
    var center: CGFloat { (165 + (mai && filterSummary == nil ? 220 : 228)) / 2 }
    var headerBottom: CGFloat {
        if ongeki { return options.theoretical || !ongekiFilters.isEmpty ? 292 : 228 }
        return mai ? (filterSummary?.backgroundBottom ?? 220) : (options.difficulties.isEmpty ? 228 : 292)
    }
    var sectionTop: CGFloat { headerBottom + (mai && entries.isEmpty && filterSummary == nil ? 0 : 24) }
    var height: CGFloat {
        sectionTop + B50ExportLayout.sectionHeight(recent.count) + B50ExportLayout.sectionHeight(old.count)
            + B50ExportLayout.sectionHeight(platinum.count) + (entries.isEmpty ? 240 : 0) + B50ExportLayout.footerHeight
    }

    func badge(_ isNew: Bool) -> String {
        if mai { return "B\(isNew ? recent.count : old.count)" }
        return isNew ? "N\(options.recent)" : "B\(options.old)"
    }

    func ratingText(_ isNew: Bool, platinum: Bool = false) -> String {
        if ongeki { return String(format: "%.3f", contributions[platinum ? 2 : isNew ? 1 : 0]) }
        let rows = isNew ? recent : old
        if mai { return String(rows.reduce(0) { $0 + Int($1.rating) }) }
        let slots = Int32(isNew ? options.recent : options.old)
        return String(format: "%.2f", ChuniPosterStats.shared.sectionAverage(entries: rows, slotCount: slots))
    }

    @MainActor init(player: Profile, table: BestPoster, options: BestOptions, ceiling: Double?, version: String, dark: Bool) {
        let mai = player.game == .maimai
        self.mai = mai
        let ongeki = player.game == .ongeki
        self.ongeki = ongeki
        platinum = table.platinum
        contributions = table.contributions.map(\.doubleValue)
        platinumAverage = table.platinumAveragePercent
        ongekiFilters = ongeki ? options.settings.ongekiPosterFilters(ceiling: ceiling ?? 0) : ""
        self.options = options
        self.dark = dark
        rating = table.rating
        recent = table.recent
        old = table.old
        let all = recent + old
        paths = Dictionary((all + platinum).compactMap { entry in entry.jacketPath.map { (ObjectIdentifier(entry), $0) } },
                           uniquingKeysWith: { first, _ in first })
        let name = player.name.trimmingCharacters(in: .whitespacesAndNewlines)
        labels = B50ExportLabels(player: name.isEmpty && mai ? L10n.text("玩家") : name,
            version: [version, player.server.label].filter { !$0.isEmpty }.joined(separator: " · "),
            noScores: mai ? L10n.text("暂无成绩") : L10n.text("暂无可用的成绩"),
            emptyDescription: ongeki ? L10n.text("记录成绩后再导出 Best 110") : mai ? L10n.text("调整收录数量或记录成绩，生成你的 Best。") : L10n.text("导入成绩或手动记录后再导出 Best 50"))
        fallbackAvatar = ongeki ? UIImage(named: player.game.markAsset)?.withTintColor(
            UIColor(red: 207 / 255, green: 81 / 255, blue: 133 / 255, alpha: 1)
        ).cgImage : nil
        if let file = player.avatarFile, IosCloud.companion.isLocalAvatar(name: file) {
            avatarURL = AppStore.directory.appending(path: file)
        } else if mai, let file = player.avatarFile, let id = MaiPresetAvatar.shared.fromFile(name: file)?.int32Value {
            avatarURL = URL(string: MaiPresetAvatar.shared.url(id: id))
        } else { avatarURL = nil }

        if mai {
            let calculator = Best50ExportDistributionCalculator.shared
            let groups = calculator.calculate(entries: all)
            ranks = groups.ranks.buckets.map {
                let index = calculator.rankOrder.firstIndex(of: $0.key) ?? 0
                return PosterBucket(key: $0.key, count: $0.count, color: B50ExportPalette.rankColors[index],
                                    proportion: CGFloat($0.proportion))
            }
            secondary = groups.dxStars.buckets.map {
                PosterBucket(key: $0.key, count: $0.count, color: B50ExportPalette.starColors[Int($0.key) ?? 0],
                             proportion: CGFloat($0.proportion))
            }
            var typography = B50ExportTypography()
            filterSummary = B50ExportFilterSummary.layout(filters: options, theoretical: options.theoretical,
                constantMode: options.constant, labels: labels, measure: { typography.measure($0, size: $1, weight: $2) })
        } else {
            func buckets(_ values: [ChuniPosterStats.Bucket]) -> [PosterBucket] {
                values.map {
                    PosterBucket(key: $0.key, count: $0.count,
                                 color: B50ExportPalette.color(String(format: "%06X", $0.color & 0xffffff)),
                                 proportion: CGFloat($0.count) / CGFloat(max(1, all.count)))
                }
            }
            ranks = buckets(ChuniPosterStats.shared.rankBuckets(entries: all))
            secondary = buckets(ChuniPosterStats.shared.constantBuckets(entries: all))
            filterSummary = nil
        }
    }
}
