import CoreGraphics
import Foundation
import Shared

nonisolated struct ConstantPoster: Sendable {
    struct Cell: Sendable {
        let id: String
        let title: String
        let path: String?
        let difficulty: String
        let badge: String
        let score: String?
        let rank: String?
        let combo: String?
        let sync: String?
    }

    struct Group: Sendable {
        let label: String
        let cells: [Cell]
    }

    let mai: Bool
    let scores: Bool
    let special: Bool
    let dark: Bool
    let title: String
    let version: String
    let range: String
    let filters: [(label: String, value: String)]
    let groups: [Group]
    let date: String
    var rowHeight: CGFloat { scores ? 165 : 129 }
    // maimai packs short groups side by side. CHUNITHM keeps a full row per group.
    private func frames(start: CGFloat) -> [CGRect] {
        var x: CGFloat = 0
        var y = start
        var bottom = start
        return groups.map { group in
            let columns = min(12, group.cells.count)
            let width: CGFloat = mai ? 222 + CGFloat(columns - 1) * 104.5 : 1372
            if x + width > 1372 { x = 0; y = bottom }
            let height = 28 + CGFloat((group.cells.count + 11) / 12) * rowHeight
            let frame = CGRect(x: x, y: y, width: width, height: height)
            x += width + 32
            bottom = frame.maxY
            return frame
        }
    }

    @MainActor init(player: Profile, catalog: InstalledCatalog, bridge: IosLibrary, sections: [ConstantSection],
                    filters: SongFilters, special: Bool, scores: Bool, dark: Bool, lower: Double, upper: Double) {
        let mai = player.game == .maimai
        self.mai = mai
        self.scores = scores
        self.special = special
        self.dark = dark
        title = special ? (mai ? L10n.text("宴谱定数表") : L10n.text("WE 定数表")) : L10n.text("定数表")
        let label = mai ? catalog.versions.current(player.game, player.server)
            : special ? "WORLD'S END" : catalog.filterVersions.last ?? ""
        version = [label, player.server.label].filter { !$0.isEmpty }.joined(separator: " · ")
        let locale = Locale(identifier: "en_US_POSIX")
        let formatter = DateFormatter()
        formatter.locale = locale
        formatter.dateFormat = "yyyy.MM.dd"
        date = formatter.string(from: .now)
        if mai {
            let values = special ? sections.flatMap { $0.charts.compactMap { $0.chart.constant?.doubleValue } } : []
            let low = values.min() ?? lower
            let high = values.max() ?? upper
            range = low == high ? String(format: "%.1f", locale: locale, low)
                : String(format: "%.1f–%.1f", locale: locale, low, high)
        } else if special {
            range = "★1–5"
        } else if lower.rounded() == lower && upper.rounded() == upper {
            range = "\(Int(lower))–\(Int(upper))"
        } else {
            range = String(format: "%.1f–%.1f", locale: locale, lower, upper)
        }
        var parts: [(String, String)] = []
        if filters.favorites { parts.append((L10n.text("仅显示喜爱歌曲"), "")) }
        if filters.unavailable { parts.append((L10n.text("显示不可玩歌曲"), "")) }
        if filters.hideDeleted { parts.append((L10n.text("隐藏删除曲"), "")) }
        if !filters.categories.isEmpty { parts.append((L10n.text("分类"), filters.categories.sorted().joined(separator: " / "))) }
        if !filters.versions.isEmpty { parts.append((L10n.text("版本"), filters.versions.sorted().joined(separator: " / "))) }
        self.filters = parts
        groups = sections.map { section in
            var charts = section.charts
            if !mai && scores {
                charts.sort {
                    (($0.best?.result as? ResultValueChuni)?.score ?? -1) > (($1.best?.result as? ResultValueChuni)?.score ?? -1)
                }
            }
            return Group(label: section.label, cells: charts.map { entry in
                let play = scores ? entry.best : nil
                let type = mai ? (entry.chart.type.lowercased() == "dx" ? "DX" : "STD") : entry.chart.difficulty.uppercased()
                let score: String?
                if let value = play?.result as? ResultValueMai {
                    score = String(format: "%.4f", locale: locale, value.achievement)
                } else if let value = play?.result as? ResultValueChuni {
                    score = Int(value.score).formatted(.number.grouping(.automatic).locale(Locale(identifier: "en_US")))
                } else { score = nil }
                let path = bridge.cover(catalog: catalog, song: entry.song)
                return Cell(id: entry.song.id, title: entry.title, path: path?.hasPrefix("/") == true ? path : nil,
                            difficulty: entry.chart.difficulty, badge: entry.marker ?? type,
                            score: score, rank: play.map { ChartDetailsKt.rank($0.result).name },
                            combo: play?.combo, sync: play?.sync)
            })
        }
    }

    @concurrent func file() async throws -> URL {
        let layout = ConstantFilterLayout(self)
        let start = layout.headerHeight + 26
        let frames = frames(start: start)
        let height = Float((frames.last?.maxY ?? start) + 88)
        // Match Android's single-precision scaling before rounding to physical pixels.
        let scale: Float = min(3840 / 1460, 16383 / height, sqrt(56_000_000 / (1460 * height)))
        try Task.checkCancellation()
        let data = try PosterRenderer.encode(width: Int((1460 * scale).rounded()), height: Int((height * scale).rounded()),
                                              scale: CGFloat(scale), quality: mai ? 80 : 92) { context in
            var canvas = ConstantCanvas(context: context, document: self, palette: .init(dark: dark))
            try canvas.draw(height: CGFloat(height), frames: frames, layout: layout)
        }
        return try BestImageExport.write(data, prefix: "rhymes-constants")
    }
}
