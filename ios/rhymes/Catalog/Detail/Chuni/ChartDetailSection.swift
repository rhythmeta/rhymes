import Shared
import SwiftUI

struct ChartDetailSection: View {
    let sheet: DetailSheet
    let rating: Double?
    let bestScore: Int32?

    var body: some View {
        let tint = difficultyStyle(sheet.difficulty, type: sheet.type)
        VStack(spacing: 16) {
            let changes = sheet.changes
            if !changes.isEmpty { SongDetailConstantHistorySection(changes: changes) }
            if let notes = sheet.noteCounts { ChartNotesSection(notes: notes) }
            if sheet.type.lowercased() != "we", let constant = sheet.internalLevelValue ?? sheet.levelValue, constant > 0 {
                ChartRatingSection(constant: constant, rating: rating, bestScore: bestScore, tint: tint)
            }
        }
    }
}
