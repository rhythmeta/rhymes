import Shared
import SwiftUI

struct DetailSong {
    let context: IosSongDetail
    let community: SongCommunity
    let aliasesStore: CommunityAliases
    var communityAliases: [String] { aliasesStore.index?.aliases(catalog: context.catalog, song: raw) ?? [] }
    let bridge: IosLibrary
    var raw: CatalogSong { context.song }
    var id: String { raw.id }
    var title: String { raw.title }
    var displayTitle: String { context.displayTitle }
    var artist: String { raw.artist }
    var bpm: Double? { raw.bpm?.doubleValue }
    var category: String { raw.category }
    var releaseDate: String? { raw.releaseDate?.isEmpty == false ? raw.releaseDate : nil }
    var version: String? { raw.version }
    var isLocked: Bool { raw.locked }
    var aliases: [String] { bridge.aliases(catalog: context.catalog, song: raw) }
    var songId: Int { Int(id) ?? raw.charts.first?.providerId?.intValue ?? 0 }
    var sheets: [DetailSheet] { raw.charts.map { DetailSheet(context: context, chart: $0) } }
    func badge(_ version: String) -> String { context.catalog.versions.badge(game: context.profile.game, version: version) }
    var url: URL? {
        guard let path = bridge.cover(catalog: context.catalog, song: raw) else { return nil }
        return path.hasPrefix("/") ? URL(filePath: path) : URL(string: path)
    }
}

struct ChartConstantHistoryEntry {
    let version: String
    let constant: Double
    let change: Double?
}

struct DetailSheet: Identifiable {
    let context: IosSongDetail
    let chart: CatalogChart
    var id: String { type + ":" + difficulty }
    var type: String { chart.type }
    var difficulty: String { chart.difficulty }
    var songId: Int { chart.providerId?.intValue ?? 0 }
    var version: String? { chart.version }
    var level: String { chart.levelLabel ?? "—" }
    var noteDesigner: String? { chart.designer }
    var internalLevelValue: Double? { chart.constant?.doubleValue }
    var levelValue: Double? { chart.filterLevel?.doubleValue }
    var ratingLevel: Double? { internalLevelValue ?? levelValue }
    var displayLevel: String { chart.internalLevel ?? level }
    var noteCounts: NoteCounts? { chart.notes }
    var toleranceNotes: NoteCounts? {
        guard let notes = noteCounts else { return nil }
        let game = context.profile.game
        guard !notes.breakdown(game: game).isEmpty else { return nil }
        if game == .maimai { return (tap ?? 0) > 0 ? notes : nil }
        return (total ?? 0) > 0 ? notes : nil
    }

    func tint(in scheme: ColorScheme, vertical: Bool = false) -> AnyShapeStyle {
        if context.profile.game != .chunithm {
            return AnyShapeStyle(ChartInk.chart(chart.level(), game: context.profile.game, scheme: scheme, detail: true).base)
        }
        return difficultyStyle(difficulty, type: type, vertical: vertical)
    }

    var total: Int? { chart.notes?.total?.intValue }
    var tap: Int? { chart.notes?.tap?.intValue }
    var hold: Int? { chart.notes?.hold?.intValue }
    var slide: Int? { chart.notes?.slide?.intValue }
    var touch: Int? { chart.notes?.touch?.intValue }
    var breakCount: Int? { chart.notes?.breakCount?.intValue }
    var worldsEndLabel: String {
        let count = min(5, level.filter { $0 == "☆" }.count)
        return count == 0 ? level : String(repeating: "★", count: count) + String(repeating: "☆", count: 5 - count)
    }
    var current: String { context.profile.gameVersion ?? context.catalog.versions.current(context.profile.game, context.profile.server) }
    var afterCircle: Bool {
        let versions = context.catalog.versions.options(game: .maimai)
        guard let circle = versions.firstIndex(where: { $0.lowercased() == "circle" }),
              let version = versions.firstIndex(of: current) else { return false }
        return version <= circle
    }
    func badge(_ name: String) -> String { context.catalog.versions.badge(game: .maimai, version: name) }
    var changes: [ChartConstantHistoryEntry] {
        chart.changes(versions: context.catalog.versions, game: context.profile.game).map {
            ChartConstantHistoryEntry(version: $0.version, constant: $0.value, change: $0.change?.doubleValue)
        }
    }
    func best(_ store: AppStore) -> DetailRecord? {
        guard let data = store.library, let play = context.summary(rows: context.scores(data: data, chart: chart)) else { return nil }
        return DetailRecord(raw: play, rank: context.rank(play: play))
    }
    func history(_ store: AppStore) -> [DetailRecord] {
        guard let data = store.library else { return [] }
        return context.history(data: data, chart: chart).map {
            DetailRecord(raw: $0.play, rank: context.rank(play: $0.play), isBest: $0.isBest)
        }
    }
    func remove(_ record: DetailRecord, store: AppStore) {
        Task { await store.save { context.delete(data: $0, play: record.raw) } }
    }
    func record(_ store: AppStore, value: Double, dx: Int = 0, combo: String?, sync: String?, clear: String? = nil,
                platinum: Int32 = -1) async -> Bool {
        func status(_ text: String?) -> String? { text?.isEmpty == false ? text : nil }
        let time = Int64(Date.now.timeIntervalSince1970 * 1000)
        return await store.save { data in
            guard data.profiles.contains(where: { $0.id == context.profile.id }) else { return nil }
            return try? context.record(data: data, chart: chart, value: value, dx: Int32(clamping: dx),
                combo: status(combo), sync: status(sync), clear: status(clear), current: current, time: time,
                platinum: platinum)
        }
    }
}

struct DetailRecord: Identifiable {
    let raw: Play
    let rank: String
    var isBest = false
    var id: String { raw.recordId ?? String(describing: ObjectIdentifier(raw)) }
    var playedAt: Int64 { raw.playedAt }
    var playDate: Date { Date(timeIntervalSince1970: Double(playedAt) / 1000) }
    var achievementDate: Date { playDate }
    var rate: Double { (raw.result as? ResultValueMai)?.achievement ?? 0 }
    var ongeki: ResultValueOngeki? { raw.result as? ResultValueOngeki }
    var score: Int32 { ongeki?.score ?? (raw.result as? ResultValueChuni)?.score ?? 0 }
    var numericValue: Double { raw.result is ResultValueMai ? rate : Double(score) }
    var displayValue: String { raw.result.scoreText }
    var dxScore: Int { raw.dxScore?.intValue ?? 0 }
    var fc: String? { raw.combo }
    var fs: String? { raw.sync }
    var playCount: Int? { raw.playCount?.intValue }
    var fullCombo: String? { raw.combo }
    var fullChain: String? { raw.sync }
    var clear: String? { raw.clear }
}

extension ResultValue {
    var scoreText: String {
        if let mai = self as? ResultValueMai {
            return mai.achievement.formatted(.number.precision(.fractionLength(4))) + "%"
        }
        if let ongeki = self as? ResultValueOngeki { return Int(ongeki.score).formatted() }
        guard let chuni = self as? ResultValueChuni else { return "—" }
        return Int(chuni.score).formatted()
    }
}
