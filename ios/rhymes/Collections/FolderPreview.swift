import Shared
import SwiftUI

struct FolderPreview: View {
    let rows: [IosFolderRow]
    let catalog: InstalledCatalog?
    let game: Game

    var body: some View {
        Group {
            if rows.isEmpty {
                Image(systemName: "folder.fill").font(.title2).foregroundStyle(.tint)
            } else if rows.count == 1 {
                cover(rows[0], width: 52, height: 52)
            } else {
                HStack(spacing: 2) {
                    ForEach(0..<2, id: \.self) { column in
                        VStack(spacing: 2) {
                            let split = rows.count > column + 2
                            cover(rows[column], width: 25, height: split ? 25 : 52)
                            if split { cover(rows[column + 2], width: 25, height: 25) }
                        }
                    }
                }
            }
        }
        .frame(width: 52, height: 52)
        .clipShape(.rect(cornerRadius: 10))
        .accessibilityHidden(true)
    }

    @ViewBuilder private func cover(_ row: IosFolderRow, width: CGFloat, height: CGFloat) -> some View {
        if let song = row.song, let catalog {
            Jacket(song: song, catalog: catalog, game: game, size: max(width, height), radius: 0)
                .frame(width: width, height: height).clipped()
                .overlay {
                    if let level = row.chart?.level(), level == "ULT" || level == "WE" {
                        ChartInk(level: level, base: .clear, surface: .bar)
                            .mask { RoundedRectangle(cornerRadius: 5).strokeBorder(lineWidth: 2) }
                    }
                }
        }
    }
}
