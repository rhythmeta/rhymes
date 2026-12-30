import Shared
import SwiftUI

struct DanCourseCard<Rows: View>: View {
    let course: DanCourse
    let category: String
    @ViewBuilder let rows: () -> Rows
    @Environment(\.colorScheme) private var scheme

    private var accent: Color {
        let name = course.name.isEmpty ? category : course.name
        if course.life != nil {
            return course.tracks.contains { ["MASTER", "ULTIMA", "WE"].contains($0.difficulty) } ? .purple : .orange
        }
        return course.trueDan || name.localizedCaseInsensitiveContains("master") ||
            name.contains { "超檄橙暁晓桃櫻樱紫菫白雪輝辉熊華华爽煌舞霸".contains($0) } ? .purple : .orange
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if !course.name.isEmpty {
                Text(course.name).font(.headline.bold()).fontDesign(.rounded)
                    .padding(.horizontal, 12).padding(.vertical, 8)
                    .background(accent.opacity(0.11), in: .rect(cornerRadius: 14))
                    .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(accent.opacity(0.16)) }
                    .accessibilityAddTraits(.isHeader)
            }
            requirements
            if !course.note.isEmpty { Text(course.note).font(.footnote).foregroundStyle(.secondary) }
            VStack(spacing: 8) { rows() }
        }
        .padding(14).frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 18))
    }

    @ViewBuilder private var requirements: some View {
        let life = Color(hex: scheme == .dark ? "FF82A2" : "BC315D")
        let heal = Color(hex: scheme == .dark ? "68CE90" : "197746")
        if let amount = course.life {
            FilterFlowLayout(spacing: 5) {
                ScoreTintBadge(text: L10n.format("@1 血", "\(amount.intValue)"), tint: life)
                if let recovery = course.recoveryLabel() { ScoreTintBadge(text: recovery, tint: heal) }
                ScoreTintBadge(text: course.damageLabel() + L10n.text(" 扣血"), tint: scoreRankColor("S"))
            }
        } else if let raw = course.requirements, !raw.isEmpty {
            let parts = raw.components(separatedBy: "｜").map { $0.trimmingCharacters(in: .whitespaces) }
            let hp = parts[0].filter { !"❤♥".contains($0) }.trimmingCharacters(in: .whitespaces)
            VStack(alignment: .leading, spacing: 5) {
                FilterFlowLayout(spacing: 5) {
                    ScoreTintBadge(text: "Life " + hp, tint: life)
                    if parts.count > 2 { ScoreTintBadge(text: "Heal " + parts[2], tint: heal) }
                }
                if parts.count > 1 {
                    let values = parts[1].components(separatedBy: "/").map { $0.trimmingCharacters(in: .whitespaces) }
                    FilterFlowLayout(spacing: 5) {
                        ForEach(0..<3, id: \.self) { i in
                            let label = ["Great", "Good", "Miss"][i]
                            let value = values.indices.contains(i) ? values[i] : "-0"
                            ScoreTintBadge(text: label + " " + value, tint: [life, heal, Color.secondary][i])
                        }
                    }
                }
            }
        }
    }
}
