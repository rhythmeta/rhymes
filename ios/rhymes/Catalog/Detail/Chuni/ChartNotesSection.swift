import Shared
import SwiftUI

struct ChartNotesSection: View {
    let notes: NoteCounts
    var game: Game = .chunithm

    var body: some View {
        let shares = notes.breakdown(game: game)
        let sum = max(1, shares.reduce(0) { $0 + Int($1.count) })
        let entries = shares.map { NoteCountBreakdown(label: $0.name, count: $0.count, fraction: Double($0.count) / Double(sum)) }
        if !entries.isEmpty {
            let count = notes.total?.intValue
            let total = game == .ongeki ? count?.formatted() ?? "—" : (count.flatMap { $0 > 0 ? $0 : nil } ?? sum).formatted()
            DetailDisclosure(title: L10n.text("音符统计"), trailingValue: total,
                             trailingPreview: AnyView(noteBar(entries))) {
                ViewThatFits(in: .horizontal) {
                    legend(entries)
                    ScrollView(.horizontal) { legend(entries) }.scrollIndicators(.hidden)
                }
                .padding(.horizontal, 20)
            }
        }
    }

    private func legend(_ entries: [NoteCountBreakdown]) -> some View {
        HStack(alignment: .top, spacing: 10) {
            ForEach(entries, id: \.label) { item in
                VStack(spacing: 2) {
                    HStack(spacing: 4) {
                        Circle().fill(noteColor(item.label)).frame(width: 6, height: 6)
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
        GeometryReader { geometry in
            HStack(spacing: 0) {
                ForEach(entries, id: \.label) { item in
                    noteColor(item.label).frame(width: geometry.size.width * item.fraction)
                }
            }
        }
        .frame(height: 8)
        .clipShape(Capsule())
        .accessibilityHidden(true)
    }

    private func noteColor(_ label: String) -> Color {
        switch label {
        case "TAP": .pink
        case "HOLD": .orange
        case "SLIDE": .blue
        case "AIR": .green
        case "TOTAL": .purple
        case "BELL": .yellow
        default: .cyan
        }
    }

    private struct NoteCountBreakdown {
        let label: String
        let count: Int32
        let fraction: Double
    }
}
