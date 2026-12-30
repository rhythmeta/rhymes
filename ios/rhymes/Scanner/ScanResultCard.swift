import Shared
import SwiftUI

struct ScanReviewItem: Identifiable {
    let id = UUID()
    let sheet: DetailSheet
    let draft: ScoreEntryDraft

    init(sheet: DetailSheet, reading: IosScanReading) {
        self.sheet = sheet
        var draft = ScoreEntryDraft(sheet: sheet, best: nil)
        if let value = reading.value?.doubleValue {
            let raw = draft.mai ? String(format: "%.4f", value) : String(Int(value))
            draft.value = draft.acceptValue(raw) ?? ""
        }
        if draft.mai {
            if let dx = reading.dx { draft.dx = draft.acceptDxScore(dx.stringValue) ?? "" }
            draft.combo = reading.combo.map(ThemeUtils.normalizeFC) ?? ""
            draft.sync = reading.sync.map(ThemeUtils.normalizeFS) ?? ""
        } else if let clear = reading.clear, !clear.isEmpty {
            draft.clear = clear.uppercased()
        }
        self.draft = draft
    }
}

struct ScanResultCard: View {
    let player: Profile
    let catalog: InstalledCatalog
    let reading: IosScanReading
    let edit: (ScanReviewItem) -> Void

    var body: some View {
        let context = IosSongDetail(profile: player, song: reading.song, catalog: catalog)
        if let chart = reading.chart {
            let sheet = DetailSheet(context: context, chart: chart)
            let item = ScanReviewItem(sheet: sheet, reading: reading)
            Button { edit(item) } label: {
                label(context, item: item)
            }.buttonStyle(.plain)
        } else if reading.isScore {
            label(context, item: nil)
        } else {
            SongDetailLink(player: player, song: reading.song, catalog: catalog) {
                label(context, item: nil)
            }
        }
    }

    @Environment(\.colorScheme) private var scheme

    private func label(_ context: IosSongDetail, item: ScanReviewItem?) -> some View {
        let accent = item?.sheet.tint(in: scheme) ?? AnyShapeStyle(.primary)
        let shape = RoundedRectangle(cornerRadius: 16)
        return HStack(spacing: 0) {
            if item != nil {
                RoundedRectangle(cornerRadius: 2).fill(accent).frame(width: 4).padding(.vertical, 4)
            }
            HStack(spacing: 12) {
                Jacket(song: reading.song, catalog: catalog, game: player.game, size: 40, radius: 8)
                    .shadow(color: .black.opacity(0.2), radius: 4, x: 0, y: 2)
                VStack(alignment: .leading, spacing: 3) {
                    if let item {
                        chartTitle(context.displayTitle, sheet: item.sheet, accent: accent)
                    } else {
                        Text(context.displayTitle).font(.system(size: 14, weight: .bold)).lineLimit(1)
                        Text(reading.isScore ? L10n.text("未匹配到谱面") : reading.song.artist)
                            .font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                if let item {
                    if !item.draft.value.isEmpty {
                        VStack(alignment: .trailing, spacing: 1) {
                            Text(item.draft.value + (item.draft.mai ? "%" : ""))
                                .font(.caption.bold().monospaced())
                            Text(item.draft.rank)
                                .font(.system(size: 10, weight: .black, design: .rounded)).foregroundStyle(accent)
                        }
                        .fixedSize(horizontal: true, vertical: false)
                    }
                    Text(item.draft.mai ? item.sheet.displayLevel : item.sheet.level)
                        .font(.title.weight(.black)).fontDesign(.rounded)
                        .foregroundStyle(accent).opacity(0.85).frame(minWidth: 44)
                        .fixedSize(horizontal: true, vertical: false)
                }
                if item != nil || !reading.isScore {
                    Image(systemName: "chevron.right").font(.caption.bold())
                        .foregroundStyle(.secondary.opacity(0.4)).accessibilityHidden(true)
                }
            }
            .padding(.leading, item == nil ? 16 : 12).padding(.trailing, 16)
        }
        .padding(.vertical, 14)
        .fixedSize(horizontal: false, vertical: true)
        .background(.ultraThinMaterial, in: shape)
        .overlay { shape.strokeBorder(accent, lineWidth: 1).opacity(item == nil ? 0.1 : 0.2) }
        .contentShape(shape)
        .accessibilityHint(item == nil ? (reading.isScore ? "" : L10n.text("查看歌曲详情")) : L10n.text("确认并录入成绩"))
    }

    @ViewBuilder private func chartTitle(_ title: String, sheet: DetailSheet, accent: AnyShapeStyle) -> some View {
        let badge = player.game == .maimai ? AnyShapeStyle(ThemeUtils.badgeColorForChartType(sheet.type, scheme)) : accent
        HStack(spacing: 4) {
            if player.game == .maimai || !["std", "standard"].contains(sheet.type.lowercased()) {
                Text(sheet.type.uppercased())
                    .font(.system(size: 8, weight: .black))
                    .padding(.horizontal, 4).padding(.vertical, 1)
                    .background(badge, in: .rect(cornerRadius: 3)).foregroundStyle(.white)
                    .fixedSize()
            }
            Text(title).font(.caption.bold()).lineLimit(1)
        }
        let difficulty = sheet.difficulty.lowercased() == "remaster" ? "RE: MASTER" : sheet.difficulty.uppercased()
        Text(sheet.type.lowercased() == "we" ? "WORLD'S END" : difficulty)
            .font(.footnote.bold()).fontDesign(.rounded).foregroundStyle(accent)
            .lineLimit(1).minimumScaleFactor(0.7)
    }
}
