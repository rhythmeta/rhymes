import CoreGraphics
import Foundation
import Shared

nonisolated extension ConstantCanvas {
    private func buckets(_ values: [String], _ keys: [(String, String)], total: Int, includeZero: Bool = true) -> [PosterBucket] {
        let counts = Dictionary(grouping: values, by: { $0 })
        return keys.compactMap { key, hex in
            let count = counts[key]?.count ?? 0
            guard includeZero || count > 0 else { return nil }
            return PosterBucket(key: L10n.gameLabel(key), count: Int32(count), color: color(hex),
                                proportion: CGFloat(count) / CGFloat(max(1, total)))
        }
    }

    private func rankBuckets(_ entries: [Cell], unplayed: Bool) -> [PosterBucket] {
        let counts = Dictionary(grouping: entries, by: { $0.rank ?? "未游玩" })
        let keys = ChartDetailsKt.chartRanks.map(\.name) + (unplayed ? ["未游玩"] : [])
        return keys.enumerated().compactMap { index, key in
            guard let count = counts[key]?.count else { return nil }
            let ink = key == "未游玩" ? palette.subtle : B50ExportPalette.rankColors[index]
            return PosterBucket(key: L10n.gameLabel(key), count: Int32(count), color: ink, proportion: CGFloat(count) / CGFloat(entries.count))
        }
    }

    mutating func distributions(_ entries: [Cell]) {
        let total = entries.count
        if document.scores {
            let ranks = rankBuckets(entries, unplayed: false)
            distribution(ranks, L10n.text("RANK 分布"), 580, 380)
            if !isMai && ranks.isEmpty {
                text(L10n.text("暂无成绩"), x: 580, baseline: 223, size: 9, color: palette.subtle)
            }
            let combos = isMai ? [("AP+", "b88f4d"), ("AP", "d0b77e"), ("FC+", "75a18e"), ("FC", "a5bfab")]
                : document.ongeki ? [("AB+", "c2682f"), ("AB", "b89b3c"), ("FC", "6fa578")]
                : [("AJC", "c2682f"), ("AJ", "b89b3c"), ("FC", "6fa578")]
            let syncs = isMai ? [("FDX+", "cb936e"), ("FDX", "c4a465"), ("FS+", "829fc0"), ("FS", "a8bace"), ("SYNC", "8a909b")]
                : document.ongeki ? [("FB", "879fbd")]
                : [("金 FC", "b09155"), ("铂 FC", "93a3b6"), ("彩 FC", "aa78cc")]
            distribution(buckets(entries.compactMap(\.combo), combos, total: total), isMai ? L10n.text("FC / AP 分布") : document.ongeki ? L10n.text("FC / AB 分布") : L10n.text("FC / AJ 分布"), 1002, 194)
            distribution(buckets(entries.compactMap(\.sync), syncs, total: total), isMai ? L10n.text("同步状态分布") : document.ongeki ? L10n.text("FB 分布") : L10n.text("FULL CHAIN 分布"), 1222, 194)
        } else if utage {
            distribution([PosterBucket(key: "UTAGE", count: Int32(total), color: pink, proportion: 1)], L10n.text("谱面类型"), 900, 516)
        } else if isMai {
            let types = entries.map { $0.badge == "DX" ? "DX" : "STANDARD" }
            distribution(buckets(types, [("DX", "cb907d"), ("STANDARD", "75a18e")], total: total), L10n.text("谱面类型"), 900, 516)
        } else if we {
            let stars = document.groups.flatMap { Array(repeating: $0.label, count: $0.cells.count) }
            let keys = [("★1", "7fa1a3"), ("★2", "9aa87e"), ("★3", "c2a469"), ("★4", "c08d7a"), ("★5", "b06a8f")]
            distribution(buckets(stars, keys, total: total, includeZero: false), L10n.text("星级分布"), 900, 516)
        } else {
            let keys = [("BASIC", "4eae79"), ("ADVANCED", "e2a142"), ("EXPERT", "e27782"), ("MASTER", "9d7bcc"), ("ULTIMA", "bd4b62"), ("LUNATIC", "929dae")]
            distribution(buckets(entries.map { $0.difficulty.uppercased() }, keys, total: total, includeZero: false), L10n.text("难度分布"), 900, 516)
        }
    }

    private mutating func distribution(_ buckets: [PosterBucket], _ title: String, _ x: CGFloat, _ width: CGFloat) {
        text(title, x: x, baseline: 188, size: 9, color: palette.secondary, weight: 600, maxWidth: width)
        let bar = CGRect(x: x, y: 199, width: width, height: 7)
        roundedRect(bar, color: palette.line, radius: 3.5)
        context.saveGState()
        clip(bar, radius: 3.5)
        var cursor = x
        for bucket in buckets where bucket.count > 0 {
            let part = bucket.proportion * width
            roundedRect(CGRect(x: cursor, y: 199, width: part, height: 7), color: bucket.color)
            line(from: CGPoint(x: cursor, y: 199), to: CGPoint(x: cursor, y: 206), color: palette.header, width: 0.7)
            cursor += part
        }
        context.restoreGState()
        cursor = x
        var baseline: CGFloat = 222
        for bucket in buckets {
            let label = "\(bucket.key) · \(bucket.count)"
            let advance = measure(label, size: 8, weight: 500) + 19
            if cursor > x && cursor + advance > x + width {
                cursor = x
                baseline += 13
            }
            circle(x: cursor + 2, y: baseline - 3, radius: 2.2, color: bucket.color)
            text(label, x: cursor + 9, baseline: baseline, size: 8, color: palette.secondary, weight: 500)
            cursor += advance
        }
    }

    mutating func ranks(_ entries: [Cell], top: CGFloat, height: CGFloat) {
        let buckets = rankBuckets(entries, unplayed: true)
        let bar = CGRect(x: 58, y: top + 100, width: 6, height: height - 112)
        let step = bar.height / CGFloat(max(1, buckets.count))
        let align = buckets.allSatisfy { $0.proportion * bar.height >= 10 }
        tracked("RANK", x: 58, baseline: top + 92, size: 6.5, color: palette.secondary, weight: 600, tracking: 1)
        roundedRect(bar, color: palette.line, radius: 3)
        var y = bar.minY
        for (i, bucket) in buckets.enumerated() {
            let part = bucket.proportion * bar.height
            context.saveGState()
            clip(bar, radius: 3)
            roundedRect(CGRect(x: 58, y: y, width: 6, height: part), color: bucket.color)
            line(from: CGPoint(x: 58, y: y), to: CGPoint(x: 64, y: y), color: palette.background, width: 0.6)
            context.restoreGState()
            let size = min(8, step * 0.78)
            let count = String(bucket.count)
            let ascent = max(inkBounds(bucket.key, size: size, weight: 500).maxY, inkBounds(count, size: size, weight: 650).maxY)
            let baseline = align ? y + ascent : bar.minY + (CGFloat(i) + 0.5) * step + 2.7
            text(bucket.key, x: 74, baseline: baseline, size: size, color: palette.secondary, weight: 500, maxWidth: 59)
            text(count, x: 146, baseline: baseline, size: size, color: palette.primary, weight: 650, alignment: .right)
            y += part
        }
    }
}
