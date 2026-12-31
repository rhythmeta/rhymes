import Shared
import SwiftUI

struct ChartRatingSection: View {
    let constant: Double
    let rating: Double?
    let bestScore: Int32?
    let tint: AnyShapeStyle
    let game: Game
    @State private var combo: String?
    @State private var fullBell: Bool
    private var ongeki: Bool { game == .ongeki }
    private var digits: Int { ongeki ? 3 : 2 }
    private var title: String { ongeki ? L10n.text("ongeki_score_rating") : L10n.text("分数 → Rating") }

    init(constant: Double, rating: Double?, bestScore: Int32?, tint: AnyShapeStyle,
         game: Game = .chunithm, combo: String? = nil, fullBell: Bool = false) {
        self.constant = constant
        self.rating = rating
        self.bestScore = bestScore
        self.tint = tint
        self.game = game
        _combo = State(initialValue: combo == "AB+" ? "AB" : combo)
        _fullBell = State(initialValue: fullBell)
    }

    @State private var showAll = false
    @State private var expanded = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let all = DetailRankRow.rows(constant, game: game, combo: combo, fullBell: fullBell)
        let current = bestScore.flatMap { score in all.first { $0.score <= score } }
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                Button(action: toggleExpanded) {
                    Text(title).font(.caption.bold())
                        .lineLimit(1).minimumScaleFactor(0.75)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(.rect)
                }
                .accessibilityValue(expanded ? L10n.text("已展开") : L10n.text("已收起"))
                if current != nil {
                    HStack(spacing: 0) {
                        rangeButton(L10n.text("附近"), all: false)
                        rangeButton(L10n.text("全部"), all: true)
                    }
                }
                Button(action: toggleExpanded) {
                    HStack(spacing: 8) {
                        if let rating {
                            Text(rating, format: .number.precision(.fractionLength(digits)))
                                .font(.caption2.monospacedDigit().weight(.semibold))
                        }
                        Label(title, systemImage: "chevron.right")
                            .labelStyle(.iconOnly)
                            .font(.caption2.bold())
                            .rotationEffect(.degrees(expanded ? 90 : 0))
                    }.foregroundStyle(.secondary)
                }
            }
            .buttonStyle(.plain)
            .padding(.horizontal, 20)
            .padding(.vertical, 4)
            if expanded {
                if ongeki {
                    HStack(spacing: 6) {
                        ForEach(["FC", "AB"], id: \.self) { mark in
                            markButton(mark, selected: combo == mark) { combo = combo == mark ? nil : mark }
                        }
                        markButton("FULL BELL", selected: fullBell) { fullBell.toggle() }
                        Spacer()
                    }.padding(.horizontal, 20).padding(.top, 8)
                    Text("MAX · AB+ · FULL BELL").font(.caption2).foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 20).padding(.top, 4)
                }
                let rows = if let bestScore, !showAll {
                    DetailRankRow.near(all, score: bestScore)
                } else {
                    all
                }
                VStack(spacing: 0) {
                    HStack(spacing: 6) {
                        Text("等级").frame(width: 36, alignment: .leading)
                        Text("分数").frame(maxWidth: .infinity, alignment: .leading)
                        Text("Rating").frame(width: 50, alignment: .trailing)
                        Text("差值").frame(width: 44, alignment: .trailing)
                    }.font(.system(size: 9, weight: .bold)).foregroundStyle(.secondary)
                        .padding(.horizontal, 20).padding(.vertical, 4)
                    ForEach(Array(rows.enumerated()), id: \.element.rank) { index, row in
                        HStack(spacing: 6) {
                            ChuniTintBadge(text: row.rank, tint: AnyShapeStyle(scoreRankColor(row.rank)), font: .caption2.bold())
                                .frame(width: 36, alignment: .leading)
                            Text(Int(row.score).formatted()).font(.system(size: 11, design: .monospaced)).frame(maxWidth: .infinity, alignment: .leading)
                            if ongeki {
                                RatingValue(game: game, value: row.rating, size: 12, single: true)
                                    .frame(width: 50, alignment: .trailing)
                            } else {
                                Text(row.rating, format: .number.precision(.fractionLength(digits)))
                                    .font(.system(size: 12, weight: .bold, design: .monospaced)).frame(width: 50, alignment: .trailing)
                            }
                            Text(row.delta > 0 ? "↑\(row.delta.formatted(.number.precision(.fractionLength(digits))))" : "")
                                .font(.system(size: 9, weight: .medium, design: .monospaced)).foregroundStyle(.secondary)
                                .frame(width: 44, alignment: .trailing)
                        }.padding(.horizontal, 20).padding(.vertical, 5)
                            .background {
                                if row == current { Rectangle().fill(tint.opacity(0.16)) }
                                else if index.isMultiple(of: 2) { Color.primary.opacity(0.02) }
                            }
                            .accessibilityElement(children: .combine)
                            .accessibilityAddTraits(row == current ? [.isSelected] : [])
                    }
                }
                .padding(.top, 4)
            }
        }
    }

    private func markButton(_ text: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(text).font(.caption.bold()).padding(.horizontal, 10).padding(.vertical, 6)
                .foregroundStyle(selected ? tint : AnyShapeStyle(.secondary))
                .background(selected ? AnyShapeStyle(tint.opacity(0.14)) : AnyShapeStyle(.primary.opacity(0.05)), in: .capsule)
        }.buttonStyle(.plain).accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func rangeButton(_ title: String, all: Bool) -> some View {
        let selected = showAll == all
        return Button {
            withAnimation(reduceMotion ? nil : .spring(duration: 0.35, bounce: 0.2)) {
                showAll = all
                expanded = true
            }
        } label: {
            Text(title).font(.caption2)
                .foregroundStyle(selected ? tint : AnyShapeStyle(.secondary))
                .padding(.horizontal, 7)
                .padding(.vertical, 5)
                .background(selected ? AnyShapeStyle(tint.opacity(0.12)) : AnyShapeStyle(Color.clear), in: .rect(cornerRadius: 8))
        }
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }

    private func toggleExpanded() {
        withAnimation(reduceMotion ? nil : .spring(duration: 0.35, bounce: 0.2)) { expanded.toggle() }
    }
}
