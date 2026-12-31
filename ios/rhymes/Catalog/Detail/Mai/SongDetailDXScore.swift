import SwiftUI
import Shared

struct SongDetailDXScore: View {
    let dxScore: Int
    let maxDxScore: Int

    var platinum = false

    private var progress: DXScoreStarProgress? {
        guard platinum else { return DXScoreStars.progress(score: dxScore, maximum: maxDxScore) }
        guard maxDxScore > 0 else { return nil }
        let rating = OngekiRating.shared
        let maximum = Int32(maxDxScore)
        let level = rating.platinumLevel(score: Int32(dxScore), maximum: maximum)
        let minimum = rating.platinumMinimum(maximum: maximum, level: level)?.intValue ?? 0
        let next = rating.platinumMinimum(maximum: maximum, level: level + 1)?.intValue
        return DXScoreStarProgress(stars: Int(level), pointsAboveMinimum: dxScore - minimum,
                                   pointsToNextStar: next.map { $0 - dxScore })
    }

    @ViewBuilder private func label(_ level: Int) -> some View {
        if platinum && level > 0 {
            PlatinumStars(level: level)
        } else {
            Text("\(level)★")
        }
    }

    var body: some View {
        VStack(alignment: .trailing) {
            Text(maxDxScore > 0 ? "\(dxScore) / \(maxDxScore)" : "\(dxScore)")
                .font(.subheadline)

            if let progress {
                let pointsToMaximum = max(0, maxDxScore - dxScore)
                VStack(alignment: .trailing, spacing: 0) {
                    HStack(spacing: 2) {
                        label(progress.stars)
                        Text("+\(progress.pointsAboveMinimum)")
                        if let remaining = progress.pointsToNextStar {
                            Text("·")
                            label(progress.stars + 1)
                            Text("-\(remaining)")
                        }
                    }
                    Text("MAX -\(pointsToMaximum)")
                }
                .font(.caption)
                .foregroundStyle(.secondary)
            }
        }
        .monospacedDigit()
        .lineLimit(1)
        .minimumScaleFactor(0.75)
    }
}

struct PlatinumStars: View {
    let level: Int

    var body: some View {
        if level == 6 {
            HStack(spacing: 0) {
                Text("5")
                Text("★").bold()
                    .foregroundStyle(LinearGradient(colors: [.pink, .orange, .yellow, .mint, .cyan, .purple],
                                                    startPoint: .topLeading, endPoint: .bottomTrailing))
                    .shadow(color: .black.opacity(0.4), radius: 0.5)
            }
            .fixedSize()
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("彩五星")
        } else {
            Text("\(level)★")
        }
    }
}
