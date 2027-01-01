import Shared
import SwiftUI

struct ChartNotesSection: View {
    let notes: NoteCounts
    var game: Game = .chunithm

    var body: some View {
        let shares = notes.breakdown(game: game)
        let ongeki = game == .ongeki
        let sum = max(1, shares.reduce(0) { $0 + Int(ongeki ? $1.weighted : $1.count) })
        let entries = shares.map { share in
            NoteCountBreakdown(label: share.name, count: share.count,
                               fraction: Double(ongeki ? share.weighted : share.count) / Double(sum))
        }
        if !entries.isEmpty {
            let count = notes.total?.intValue
            let total = game == .ongeki ? count?.formatted() ?? "—" : (count.flatMap { $0 > 0 ? $0 : nil } ?? sum).formatted()
            DetailDisclosure(title: L10n.text("音符统计"), trailingValue: total,
                             trailingPreview: AnyView(noteBar(entries))) {
                ViewThatFits(in: .horizontal) {
                    rows(entries)
                    ScrollView(.horizontal) { rows(entries) }.scrollIndicators(.hidden)
                }
                .padding(.horizontal, 20)
            }
        }
    }

    @ViewBuilder private func rows(_ entries: [NoteCountBreakdown]) -> some View {
        if game == .ongeki && entries.count > 3 {
            VStack(spacing: 8) {
                legend(Array(entries.prefix(3)))
                legend(Array(entries.dropFirst(3)))
            }
        } else {
            legend(entries)
        }
    }

    private func legend(_ entries: [NoteCountBreakdown]) -> some View {
        HStack(alignment: .top, spacing: 10) {
            ForEach(entries, id: \.label) { item in
                VStack(spacing: 2) {
                    HStack(spacing: 4) {
                        Circle().fill(noteColor(item.label))
                            .frame(width: game == .ongeki ? 10 : 6, height: game == .ongeki ? 10 : 6)
                            .accessibilityHidden(true)
                        Text(item.label).font(.caption2.bold()).foregroundStyle(.secondary)
                    }
                    Text(item.count.formatted()).font(.caption2.monospacedDigit().bold())
                    if game != .ongeki {
                        Text(item.fraction, format: .percent.precision(.fractionLength(0...1)))
                            .font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
                    }
                }
                .fixedSize(horizontal: true, vertical: false)
                .frame(maxWidth: .infinity)
                .accessibilityElement(children: .combine)
            }
        }
    }

    private func noteBar(_ entries: [NoteCountBreakdown]) -> some View {
        let segments = entries.filter { $0.fraction > 0 }
        let gap: CGFloat = game == .ongeki ? 2 : 0
        return GeometryReader { geometry in
            let width = max(0, geometry.size.width - gap * CGFloat(max(0, segments.count - 1)))
            HStack(spacing: gap) {
                ForEach(segments, id: \.label) { item in
                    Rectangle().fill(noteColor(item.label)).frame(width: width * item.fraction)
                }
            }
        }
        .frame(height: 8)
        .clipShape(Capsule())
        .accessibilityHidden(true)
    }

    private func noteColor(_ label: String) -> Color {
        if game == .ongeki, let color = ChartInk.ongekiNotes[label] { return color }
        return switch label {
        case "TAP": .pink
        case "HOLD": .orange
        case "SLIDE": .blue
        case "AIR": .green
        default: .cyan
        }
    }

    private struct NoteCountBreakdown {
        let label: String
        let count: Int32
        let fraction: Double
    }
}
