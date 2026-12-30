import SwiftUI
import PhotosUI
import Shared

struct ProfileAvatarSection: View {
    let game: Game
    @Binding var file: String?
    @Binding var cropped: UIImage?
    @Binding var loading: Bool
    @Binding var failure: String?
    @State private var selected: PhotosPickerItem?
    @State private var source: Source?

    private struct Source: Identifiable {
        let id = UUID()
        let image: UIImage
    }

    private var hasAvatar: Bool { file != nil || cropped != nil }

    var body: some View {
        Section {
            VStack(spacing: 14) {
                Group {
                    if hasAvatar {
                        Avatar(game: game, file: file, preview: cropped, size: 100)
                    } else {
                        Circle().fill(.secondary.opacity(0.1))
                            .overlay { Image(systemName: "person.fill").font(.system(size: 40)).foregroundStyle(.secondary) }
                    }
                }
                .frame(width: 100, height: 100)
                .overlay { Circle().stroke(.primary.opacity(0.1)) }
                .shadow(color: .black.opacity(0.05), radius: 5, y: 2)
                .overlay {
                    DelayedFeedback(active: loading) { visible in
                        if visible {
                            ProgressView().controlSize(.small).padding(8).background(.regularMaterial, in: .circle)
                        }
                    }
                }
                .accessibilityHidden(true)
                ViewThatFits {
                    HStack(spacing: 8) { actions }
                    VStack(spacing: 8) { actions }
                }
            }
            .frame(maxWidth: .infinity).padding(.vertical, 10).listRowBackground(Color.clear)
        }
        .sheet(item: $source) { item in
            NavigationStack {
                AvatarCropEditorView(originalImage: item.image) { cropped = $0 }
            }
        }
        .task(id: selected) {
            guard let selected else { return }
            loading = true
            defer { loading = false; self.selected = nil }
            guard let data = try? await selected.loadTransferable(type: Data.self),
                  let image = UIImage(data: data),
                  let small = await image.byPreparingThumbnail(ofSize: CGSize(width: 2048, height: 2048)) else {
                if !Task.isCancelled { failure = L10n.text("无法读取照片，请重新选择。") }
                return
            }
            if !Task.isCancelled { source = Source(image: small) }
        }
    }

    @ViewBuilder private var actions: some View {
        PhotosPicker(selection: $selected, matching: .images) {
            Text("更换头像").font(.caption.bold()).foregroundStyle(.primary)
                .padding(.horizontal, 12).padding(.vertical, 8)
                .background(.primary.opacity(0.08), in: .capsule).fixedSize()
        }.buttonStyle(.plain).disabled(loading)
        Button(role: .destructive) { file = nil; cropped = nil } label: {
            Text("清除头像").font(.caption.bold()).foregroundStyle(.red)
                .padding(.horizontal, 12).padding(.vertical, 8)
                .background(.red.opacity(0.12), in: .capsule).fixedSize()
        }.buttonStyle(.plain).disabled(loading || !hasAvatar).opacity(hasAvatar ? 1 : 0.45)
    }
}
