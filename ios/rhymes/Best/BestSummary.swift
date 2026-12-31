import Shared
import SwiftUI

struct BestSummary: View {
    let table: BestPoster
    let game: Game
    let settings: BestSettings

    @Environment(\.colorScheme) private var scheme
    private var mai: Bool { game == .maimai }
    private var recentAccent: Color { Color(hex: scheme == .dark ? "#FF90AE" : "#C03865") }
    private var oldAccent: Color { Color(hex: scheme == .dark ? "#8BBEFF" : "#326BC2") }

    var body: some View {
        if game == .ongeki {
            ongekiSummary
        } else {
            standardSummary
        }
    }

    private var ongekiSummary: some View {
        let groups = [table.old, table.recent, table.platinum]
        let colors = [oldAccent, recentAccent, Color.teal]
        let amounts = table.contributions.map { $0.doubleValue }
        let total = amounts.reduce(0, +)
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(L10n.text("玩家 Rating")).font(.subheadline).foregroundStyle(.secondary)
                    RatingValue(game: game, value: table.rating, size: 38)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 3) {
                    ForEach(0..<3, id: \.self) { index in
                        Text(["B50", "N10", "P50"][index] + String(format: "  %.3f", amounts[index]))
                            .foregroundStyle(colors[index])
                    }
                }.font(.subheadline.monospacedDigit())
            }
            GeometryReader { proxy in
                HStack(spacing: 0) {
                    ForEach(0..<3, id: \.self) { index in
                        Rectangle().fill(colors[index])
                            .frame(width: total > 0 ? proxy.size.width * amounts[index] / total : 0)
                    }
                }
            }.frame(height: 8).background(.quaternary).clipShape(.capsule)
            HStack {
                ForEach(0..<3, id: \.self) { index in
                    let count = groups[index].count
                    let capacity = [50, 10, 50][index]
                    VStack(spacing: 4) {
                        Text(L10n.format("@1 占比", ["B50", "N10", "P50"][index]) + String(format: " %.1f%%", total > 0 ? amounts[index] / total * 100 : 0))
                            .foregroundStyle(colors[index])
                        Text("\(count) / \(capacity)").foregroundStyle(.secondary)
                    }.frame(maxWidth: .infinity)
                }
            }.font(.footnote.monospacedDigit())
        }
        .lineLimit(1).minimumScaleFactor(0.7).padding(16)
        .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 18))
    }

    private var standardSummary: some View {
        let recent = table.recent
        let old = table.old
        let all = recent + old
        let newSum = recent.reduce(0.0) { $0 + $1.rating }
        let oldSum = old.reduce(0.0) { $0 + $1.rating }
        let total = newSum + oldSum
        let average = total / Double(max(all.count, 1))
        let fraction = total > 0 ? newSum / total : 0
        let oldFraction = total > 0 ? oldSum / total : 0
        let newLabel = settings.recentTitle(game)
        let oldLabel = settings.oldTitle

        return VStack(spacing: 10) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(mai ? "DX Rating" : L10n.text("玩家 Rating")).font(.subheadline).foregroundStyle(.secondary)
                    RatingValue(game: game, value: table.rating, size: 38)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 3) {
                    Text(mai ? L10n.format("旧曲：@1", "\(Int(oldSum))") : "\(oldLabel)  " + groupRating(oldSum, slots: settings.old))
                        .foregroundStyle(oldAccent)
                    Text(mai ? L10n.format("新曲：@1", "\(Int(newSum))") : "\(newLabel)  " + groupRating(newSum, slots: settings.recent))
                        .foregroundStyle(recentAccent)
                    Text(String(format: mai ? L10n.text("平均单曲：%.1f") : L10n.text("平均 %.2f"), average))
                        .font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
                }
                .font(.subheadline.monospacedDigit())
            }
            GeometryReader { proxy in
                Rectangle().fill(total > 0 ? oldAccent : Color.primary.opacity(0.08))
                    .overlay(alignment: .leading) {
                        Rectangle().fill(recentAccent).frame(width: proxy.size.width * fraction)
                    }
            }
            .frame(height: 8).clipShape(.capsule)
            HStack {
                Text((mai ? L10n.text("新曲") : L10n.format("@1 占比", "\(newLabel)")) + String(format: " %.1f%%", fraction * 100))
                    .foregroundStyle(recentAccent)
                Spacer()
                Text((mai ? L10n.text("旧曲") : L10n.format("@1 占比", "\(oldLabel)")) + String(format: " %.1f%%", oldFraction * 100))
                    .foregroundStyle(oldAccent)
            }.font(.footnote)
            VStack(spacing: 4) {
                columns("", score: mai ? L10n.text("平均达成率") : L10n.text("平均分数"), dx: L10n.text("DX 分数达成率"), stars: L10n.text("DX 星"))
                    .foregroundStyle(.secondary)
                stats("B", all, .primary)
                if mai { stats("B", recent, recentAccent) }
                stats("B", old, oldAccent)
                if !mai { stats("N", recent, recentAccent) }
            }
            .font(.footnote.monospacedDigit().weight(.medium))
        }
        .lineLimit(1).minimumScaleFactor(0.7)
        .padding(16)
        .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 18))
    }

    private func groupRating(_ sum: Double, slots: Int32) -> String {
        String(format: "%.2f", sum / Double(slots))
    }

    private func stats(_ prefix: String, _ entries: [BestPosterEntry], _ tint: Color) -> some View {
        let metrics = mai ? Best50StatsCalculator.shared.calculate(entries: entries) : nil
        let score = mai ? metrics.map { String(format: "%.4f%%", $0.averageAchievement) }
            : ChuniPosterStats.shared.sectionMetrics(entries: entries).map { Int($0.averageScore).formatted() }
        let dx = metrics.flatMap { $0.hasDxData ? $0 : nil }
        return columns(prefix + String(entries.count), score: score ?? "—",
                       dx: dx.map { String(format: "%.2f%%", $0.dxAchievement) } ?? "—",
                       stars: dx.map { "\($0.dxStars) ★" } ?? "—", tint: tint)
            .background(tint.opacity(0.085), in: .rect(cornerRadius: 9))
    }

    private func columns(_ title: String, score: String, dx: String, stars: String, tint: Color = .primary) -> some View {
        HStack(spacing: 4) {
            Text(title).foregroundStyle(tint).frame(width: 38, alignment: .leading)
            Text(score).frame(minWidth: 0, maxWidth: .infinity, alignment: .trailing)
            if mai {
                Text(dx).frame(minWidth: 0, maxWidth: .infinity, alignment: .trailing)
                Text(stars).frame(width: 40, alignment: .trailing)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 5)
    }
}
