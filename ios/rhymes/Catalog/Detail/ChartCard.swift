import SwiftUI
import Shared

struct ChartCard: View {
    @Environment(AppStore.self) private var store
    let sheet: DetailSheet
    let mainChartVersion: String?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var expanded = false
    @State private var recording = false
    @State private var collections = false

    private var mai: Bool { sheet.context.profile.game == .maimai }

    var body: some View {
        let isWorldsEnd = sheet.type.lowercased() == "we"
        let levelLabel = mai ? sheet.displayLevel : isWorldsEnd
            ? sheet.worldsEndLabel
            : (sheet.internalLevelValue ?? (sheet.context.profile.game == .ongeki ? nil : sheet.levelValue)).map { $0.formatted(.number.precision(.fractionLength(1))) } ?? sheet.level
        let color = sheet.tint(in: scheme)
        let best = sheet.best(store)
        let rating = best?.raw.rating
        VStack(spacing: 0) {
            Button {
                withAnimation(reduceMotion ? nil : .spring(response: 0.35, dampingFraction: 0.8)) { expanded.toggle() }
            } label: {
                HStack(spacing: 0) {
                    RoundedRectangle(cornerRadius: 2).fill(sheet.tint(in: scheme, vertical: true))
                        .frame(width: 4).padding(.vertical, 4)
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(sheet.difficulty.lowercased() == "remaster" ? "Re:MASTER" : sheet.difficulty.uppercased()).font(.system(size: 13, weight: .bold, design: .rounded)).foregroundStyle(color)
                                .lineLimit(1).minimumScaleFactor(0.75)
                            if let designer = sheet.noteDesigner, !designer.isEmpty {
                                MarqueeText(text: designer, font: .system(size: 11), color: .secondary)
                                    .frame(height: 15)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .layoutPriority(-1)
                        if !expanded, let best {
                            VStack(alignment: .trailing, spacing: 1) {
                                Text(best.displayValue).font(.system(size: 12, weight: .bold, design: .monospaced))
                                    .lineLimit(1).minimumScaleFactor(0.75)
                                BestScoreBadges(sheet: sheet, best: best, compact: true)
                            }
                            .fixedSize(horizontal: true, vertical: false)
                        }
                        Text(levelLabel)
                            .font(.system(size: isWorldsEnd ? 18 : 28, weight: .black, design: .rounded))
                            .foregroundStyle(color.opacity(0.85))
                            .lineLimit(1).minimumScaleFactor(0.75)
                            .frame(minWidth: 44)
                        Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold))
                            .foregroundStyle(.secondary.opacity(0.4)).rotationEffect(.degrees(expanded ? 180 : 0))
                    }.padding(.leading, 12).padding(.trailing, 16)
                }.padding(.vertical, 14).contentShape(.rect)
            }
            .buttonStyle(.plain)
            .modifier(ChartCollectionGesture(expanded: expanded, showingCollections: $collections))
            .accessibilityIdentifier("chart-card-" + sheet.id)
            .accessibilityValue(expanded ? L10n.text("已展开") : L10n.text("已收起"))
            if expanded {
                VStack(spacing: 16) {
                    Rectangle().fill(color.opacity(0.12)).frame(height: 1).padding(.horizontal, 16)
                    if mai {
                        MaiChartDetails(sheet: sheet, mainChartVersion: mainChartVersion, stat: sheet.chart.fit, currentScore: best)
                    } else {
                        BestChartSummaryView(sheet: sheet, best: best)
                        if sheet.context.profile.game == .chunithm {
                            ChartDetailSection(sheet: sheet, rating: rating, bestScore: best?.score)
                        } else {
                            if let notes = sheet.noteCounts { ChartNotesSection(notes: notes, game: .ongeki) }
                            if let constant = sheet.internalLevelValue, constant > 0 {
                                ChartRatingSection(constant: constant, rating: rating, bestScore: best?.score,
                                                   tint: color, game: .ongeki, combo: best?.fullCombo, fullBell: best?.fullChain == "FB")
                                    .id(best?.raw)
                            }
                        }
                    }
                    if let notes = sheet.toleranceNotes {
                        ChartToleranceSection(notes: notes, game: sheet.context.profile.game, tint: color)
                    }
                    let history = sheet.history(store)
                    if !history.isEmpty {
                        ScoreHistorySection(sheet: sheet, history: history, tint: color)
                    }
                    ChartActions(tint: color, collectionTitle: "collections_picker_title",
                                 record: { recording = true }, showingCollections: $collections)
                }.padding(.bottom, 14)
                    .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .background(.ultraThinMaterial, in: .rect(cornerRadius: 16))
        .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(color.opacity(0.15)) }
        .sheet(isPresented: $recording) { ScoreEntryView(sheet: sheet, best: sheet.best(store)) }
        .sheet(isPresented: $collections) { DetailFolderPicker(sheet: sheet) }
    }
}
