import SwiftUI
import Shared

struct Avatar: View {
    let game: Game
    let file: String?
    var preview: UIImage? = nil
    var size: CGFloat = 48

    private var image: UIImage? {
        if let preview { return preview }
        guard let file, IosCloud.companion.isLocalAvatar(name: file) else { return nil }
        return UIImage(contentsOfFile: AppStore.directory.appending(path: file).path(percentEncoded: false))
    }

    private var preset: URL? {
        guard game == .maimai, let file, let id = MaiPresetAvatar.shared.fromFile(name: file)?.int32Value,
              file == MaiPresetAvatar.shared.reference(id: id) else { return nil }
        return URL(string: MaiPresetAvatar.shared.url(id: id))
    }

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image).resizable().scaledToFill()
            } else if let preset {
                AsyncImage(url: preset) { image in
                    image.resizable().scaledToFill()
                } placeholder: { placeholder }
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
