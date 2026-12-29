import SwiftUI

struct SongMetadataItems: View {
    let song: DetailSong
    let version: String?
    let grid: Bool
    @Environment(DetailToast.self) private var toast

    var body: some View {
        if let bpm = song.bpm {
            let value = String(Int(bpm))
            SongMetadataPill(icon: "metronome", value: value, label: "song.detail.metadata.bpm", fillsWidth: grid)
                .modifier(SongDetailCopyAction(text: value) { copy($0, label: "song.detail.metadata.bpm") })
                .accessibilityIdentifier("song-copy-bpm")
        }
        SongMetadataPill(icon: "square.grid.2x2", value: song.category, fillsWidth: grid)
            .modifier(SongDetailCopyAction(text: song.category) { copy($0, label: "song.detail.metadata.category") })
            .accessibilityIdentifier("song-copy-category")
        if let version {
            SongMetadataPill(icon: "clock", value: song.badge(version), fillsWidth: grid)
                .modifier(SongDetailCopyAction(text: version) { copy($0, label: "song.detail.metadata.version") })
                .accessibilityIdentifier("song-copy-version")
        }
        if let date = song.releaseDate {
            let parts = date.split(separator: "-")
            let compact = parts.count == 3 ? "\(parts[0].suffix(2))/\(parts[1])/\(parts[2])" : date
            SongMetadataPill(icon: "calendar", value: grid ? date : compact, fillsWidth: grid)
                .modifier(SongDetailCopyAction(text: date) { copy($0, label: "song.detail.metadata.releaseDate") })
                .accessibilityIdentifier("song-copy-date")
        }
    }

    private func copy(_ text: String, label: String.LocalizationValue) {
        UIPasteboard.general.string = text
        toast.show(String(localized: "song.detail.copy.success \(String(localized: label))"))
    }
}
