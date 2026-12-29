import Shared
import SwiftUI

struct ScoreEntryHeader: View {
    let sheet: DetailSheet
    @Environment(\.colorScheme) private var scheme
    @ScaledMetric(relativeTo: .body) private var accentHeight = 44

    private var mai: Bool { sheet.context.profile.game == .maimai }
    private var tint: AnyShapeStyle { sheet.tint(in: scheme) }

    private var level: String {
        if let value = sheet.internalLevelValue, value > 0 {
            return value.formatted(.number.precision(.fractionLength(1)))
        }
        return sheet.type.lowercased() == "we" ? sheet.worldsEndLabel : sheet.level
    }

    var body: some View {
        HStack(spacing: 12) {
            Capsule().fill(tint).frame(width: 4, height: accentHeight)
            VStack(alignment: .leading, spacing: 3) {
                Text(sheet.context.displayTitle).font(.headline)
                Text(sheet.context.song.artist).font(.footnote).foregroundStyle(.secondary)
            }
            .lineLimit(1)
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 3) {
                Text(sheet.difficulty.lowercased() == "remaster" ? "Re:MASTER" : sheet.difficulty.uppercased())
                    .font(.subheadline.bold())
                HStack(spacing: 6) {
                    if mai { Text(sheet.type.uppercased()).font(.footnote.bold()) }
                    Text(level).font(.headline).monospacedDigit()
                }
            }
            .foregroundStyle(tint).lineLimit(1).minimumScaleFactor(0.7).layoutPriority(1)
        }
        .padding(16)
        .background(tint.opacity(scheme == .dark ? 0.2 : 0.1))
        .accessibilityElement(children: .combine)
        .listRowInsets(EdgeInsets())
    }
}
