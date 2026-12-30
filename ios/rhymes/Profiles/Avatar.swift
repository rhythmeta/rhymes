import SwiftUI
import Shared

struct Avatar: View {
    let game: Game
    let file: String?
    var preview: UIImage? = nil
    var size: CGFloat = 48

    private var preset: URL? {
        guard game == .maimai, let file, let id = MaiPresetAvatar.shared.fromFile(name: file)?.int32Value,
              file == MaiPresetAvatar.shared.reference(id: id) else { return nil }
        return URL(string: MaiPresetAvatar.shared.url(id: id))
    }

    var body: some View {
        Group {
            if let preview {
                Image(uiImage: preview).resizable().scaledToFill()
            } else if let file, IosCloud.companion.isLocalAvatar(name: file) {
                placeholder.overlay {
                    // The switcher animates from 40 to 60 pt. Keep one decoded image throughout.
                    LocalThumbnail(path: AppStore.directory.appending(path: file).path(percentEncoded: false),
                                   size: max(60, size))
                }
            } else if let preset {
                CollectibleImage(url: preset, fill: true) { placeholder }.id(preset)
            } else {
                placeholder
            }
        }
        .frame(width: size, height: size).clipShape(.circle).accessibilityHidden(true)
    }

    private var placeholder: some View {
        Circle().fill(game.color.opacity(0.1))
            .overlay {
                Image(systemName: "person.circle.fill")
                    .resizable().scaledToFit().foregroundStyle(game.color.opacity(0.65))
            }
    }
}
