import SwiftUI
import Shared

struct MaiChartDetails: View {
    let sheet: DetailSheet
    let mainChartVersion: String?
    let stat: ChartFit?
    let currentScore: DetailRecord?
    @State private var isNotesExpanded = false
    @State private var isRatingExpanded = false
    @State private var showAllRatingRows = false
    @Environment(\.colorScheme) private var colorScheme

    private var diffColor: Color {
        ChartInk.chart(sheet.chart.level(), game: .maimai, scheme: colorScheme, detail: true).base
    }
    private var supportsRatingTable: Bool {
        let type = sheet.type.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return type == "dx" || type == "std" || type == "standard"
    }


    private var resolvedMetadata: DetailSheet { sheet }
    private var additionVersion: String? {
        guard let version = resolvedMetadata.version?.trimmingCharacters(in: .whitespacesAndNewlines),
              !version.isEmpty else {
            return nil
        }
        guard let mainChartVersion = mainChartVersion?.trimmingCharacters(in: .whitespacesAndNewlines),
              !mainChartVersion.isEmpty else {
            return version
        }
        return version.caseInsensitiveCompare(mainChartVersion) == .orderedSame ? nil : version
    }


    private var constantChanges: [ChartConstantHistoryEntry] { sheet.changes }
    @ViewBuilder
    private var chartStatsGrid: some View {
        if let stat = stat {
            HStack(spacing: 0) {
                chartStatItem(
                    title: "song.detail.stats.fitDiff",
                    value: stat.fitDifficulty?.doubleValue.formatted(.number.precision(.fractionLength(2))) ?? "N/A",
                    design: .rounded
                )

                statDivider

                chartStatItem(
                    title: "song.detail.stats.avgRate",
                    value: stat.avg.map { $0.doubleValue.formatted(.number.precision(.fractionLength(4))) + "%" } ?? "N/A",
                    design: .monospaced
                )

                statDivider

                chartStatItem(
                    title: "song.detail.stats.sampleCount",
                    value: "\(stat.cnt?.intValue ?? 0)",
                    design: .rounded
                )
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 14))
            .overlay(
                RoundedRectangle(cornerRadius: 14)
                    .strokeBorder(diffColor.opacity(0.10), lineWidth: 1)
            )
            .padding(.horizontal, 16)
            .padding(.top, 2)
            .padding(.bottom, 4)
        }
    }

    private func chartStatItem(title: LocalizedStringKey, value: String, design: Font.Design) -> some View {
        VStack(spacing: 2) {
            Text(title)
                .font(.system(size: 10, weight: .medium))
                .foregroundStyle(.secondary)
                .lineLimit(1)
                .minimumScaleFactor(0.85)

            Text(value)
                .font(.system(size: 17, weight: .semibold, design: design))
                .foregroundStyle(.primary)
                .lineLimit(1)
                .minimumScaleFactor(0.82)
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 8)
        .padding(.vertical, 6)
    }

    private var statDivider: some View {
        Rectangle()
            .fill(diffColor.opacity(0.10))
            .frame(width: 1, height: 28)
    }

    @ViewBuilder
    var body: some View {
        VStack(spacing: 16) {
            if let additionVersion {
                SongDetailChartVersionRow(version: sheet.badge(additionVersion), tint: diffColor)
            }

            // Current best score
            BestChartSummaryView(sheet: sheet, best: currentScore)

            // Chart Stats
            chartStatsGrid

            if !constantChanges.isEmpty {
                SongDetailConstantHistorySection(changes: constantChanges)
            }

            SongDetailNoteStatisticsSection(sheet: sheet, isExpanded: $isNotesExpanded)

            // Achievement -> Rating table
            if supportsRatingTable,
               let level = resolvedMetadata.ratingLevel,
               level > 0 {
                ratingTable(level: level)
            }
        }
    }

    // MARK: - Rating Table

    private func ratingTable(level: Double) -> some View {
        let score = currentScore
        let currentRating: Int? = score.flatMap { score -> Int? in
            guard score.rate > 0 else { return nil }
            return Int(MaiRating.shared.calculate(internalLevel: level, achievement: score.rate, fc: score.fc, afterCircle: sheet.afterCircle))
        }
        return SongDetailRatingTableSection(
            level: level,
            currentAchievement: score?.rate,
            currentRating: currentRating,
            tint: diffColor,
            isExpanded: $isRatingExpanded,
            showAllRows: $showAllRatingRows
        )
    }
}
