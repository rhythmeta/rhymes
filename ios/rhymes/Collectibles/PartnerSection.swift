import Shared
import SwiftUI

struct PartnerSection: View {
    let id: Int32
    let store: PartnerStore
    let audio: PartnerVoice
    @State private var media: PartnerMedia?
    @State private var animation: PartnerAnimation?
    @State private var failed = false
    @State private var attempt = 0
    @State private var page = 1
    private let pageSize = 10
    private var voices: [PartnerAsset] { media?.voices ?? [] }

    var body: some View {
        Section("动态立绘") {
            VStack(spacing: 12) {
                if let animation {
                    PartnerPortrait(animation: animation, speak: randomVoice) {
                        if let bubble = audio.bubble {
                            line(bubble).padding(10).frame(maxWidth: 238)
                                .background(.regularMaterial, in: .rect(cornerRadius: 14))
                                .padding(6).allowsHitTesting(false)
                        }
                    }
                } else if failed {
                    Button("重新加载立绘") { attempt += 1 }
                } else {
                    ProgressView().frame(height: 360)
                }
            }
            .frame(maxWidth: .infinity)
            .task(id: attempt) {
                failed = false
                do {
                    try await IosCollectibles.shared.media(store: store, id: id) { snapshot in
                        guard !Task.isCancelled else { return }
                        media = snapshot
                        page = min(page, 1 + max(0, snapshot.voices.count - 1) / pageSize)
                    }
                } catch { if !Task.isCancelled { failed = true } }
            }
            .task(id: "\(attempt)-\(media?.animation.file ?? "")") {
                guard let asset = media?.animation else { return }
                do {
                    let path = try await IosCollectibles.shared.localFile(store: store, asset: asset)
                    try Task.checkCancellation()
                    let result = try await PartnerAnimation.load(path)
                    if !Task.isCancelled { animation = result }
                } catch { if !Task.isCancelled { failed = true } }
            }
        }
        if !voices.isEmpty {
            Section("搭档语音 · \(voices.count) 条") {
                let totalPages = (voices.count + pageSize - 1) / pageSize
                let pageVoices = voices.dropFirst((page - 1) * pageSize).prefix(pageSize)
                pagination(totalPages)
                ForEach(pageVoices, id: \.file) { voice in
                    let active = audio.current == voice
                    Button { audio.play(active ? nil : voice) } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(voice.label)
                                if !voice.text.isEmpty { line(voice).foregroundStyle(.secondary) }
                            }.multilineTextAlignment(.leading)
                            Spacer()
                            if active && audio.player == nil { ProgressView() }
                            else {
                                Image(systemName: active ? "stop.fill" : "play.fill")
                                    .accessibilityLabel(active ? "停止" : "播放")
                            }
                        }.contentShape(.rect)
                    }.buttonStyle(.plain)
                }
                pagination(totalPages)
            }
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

    private func line(_ asset: PartnerAsset) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(asset.text)
            if let translation = asset.translations["zh-Hans"], !translation.isEmpty, translation != asset.text {
                Text(translation)
            }
        }.font(.subheadline)
    }

    private func randomVoice() {
        let spoken = voices.filter { !$0.text.isEmpty }
        let choices = spoken.isEmpty ? voices : spoken
        guard let voice = choices.filter({ $0 != audio.current }).randomElement() ?? choices.first,
              let index = voices.firstIndex(of: voice) else { return }
        page = index / pageSize + 1
        audio.play(voice, tapped: true)
    }

}
