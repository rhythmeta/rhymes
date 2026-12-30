import Shared
import SwiftUI

struct PartnerSection: View {
    let id: Int32
    let store: PartnerStore
    let audio: CollectibleVoicePlayer
    @State private var media: PartnerMedia?
    @State private var animation: PartnerAnimation?
    @State private var failed = false
    @State private var attempt = 0
    @State private var page = 1
    private var voices: [PartnerAsset] { media?.voices ?? [] }

    var body: some View {
        Section("动态立绘") {
            VStack(spacing: 12) {
                if let animation {
                    PartnerPortrait(animation: animation, speak: randomVoice) {
                        if let bubble = audio.bubble {
                            PartnerLine(asset: bubble).padding(10).frame(maxWidth: 238)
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
                        page = min(page, 1 + max(0, snapshot.voices.count - 1) / VoiceSection.pageSize)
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
            VoiceSection(title: L10n.text("搭档语音"), voices: voices.map(CollectibleVoice.partner), audio: audio, page: $page)
        }
    }

    private func randomVoice() {
        let spoken = voices.filter { !$0.text.isEmpty }
        let choices = spoken.isEmpty ? voices : spoken
        guard let voice = choices.filter({ CollectibleVoice.partner($0) != audio.current }).randomElement() ?? choices.first,
              let index = voices.firstIndex(of: voice) else { return }
        page = index / VoiceSection.pageSize + 1
        audio.play(.partner(voice), tapped: true)
    }

}
