import Shared
import SwiftUI

private extension CollectibleVoice {
    var key: String {
        switch self {
        case .partner(let asset): asset.file
        case .system(let clip): clip.path
        }
    }
}

struct VoiceSection: View {
    static let pageSize = 10
    let title: String
    let voices: [CollectibleVoice]
    var labels: [String: String] = [:]
    let audio: CollectibleVoicePlayer
    @Binding var page: Int

    var body: some View {
        Section(L10n.format("@1 · @2 条", "\(title)", "\(voices.count)")) {
            let totalPages = (voices.count + Self.pageSize - 1) / Self.pageSize
            let pageVoices = voices.dropFirst((page - 1) * Self.pageSize).prefix(Self.pageSize)
            pagination(totalPages)
            ForEach(pageVoices, id: \.key) { voice in
                let active = audio.current == voice
                Button { audio.play(active ? nil : voice) } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            switch voice {
                            case .partner(let asset):
                                Text(asset.label)
                                if !asset.text.isEmpty { PartnerLine(asset: asset).foregroundStyle(.secondary) }
                            case .system(let clip):
                                Text(labels[clip.cue] ?? clip.cue)
                            }
                        }.multilineTextAlignment(.leading)
                        Spacer()
                        if active && audio.player == nil { ProgressView() }
                        else {
                            Image(systemName: active ? "stop.fill" : "play.fill")
                                .accessibilityLabel(active ? L10n.text("停止") : L10n.text("播放"))
                        }
                    }.contentShape(.rect)
                }.buttonStyle(.plain)
            }
            pagination(totalPages)
        }
    }

    @ViewBuilder private func pagination(_ totalPages: Int) -> some View {
        if totalPages > 1 {
            PageControls(page: $page, totalPages: totalPages)
                .frame(maxWidth: .infinity)
                .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
                .alignmentGuide(.listRowSeparatorTrailing) { $0[.trailing] }
                .listRowInsets(.vertical, 0)
        }
    }

}

struct PartnerLine: View {
    let asset: PartnerAsset

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(asset.text)
            if let translation = asset.translations[L10n.language], !translation.isEmpty, translation != asset.text {
                Text(translation)
            }
        }.font(.subheadline)
    }
}
