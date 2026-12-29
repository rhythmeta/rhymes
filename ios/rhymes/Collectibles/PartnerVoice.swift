import AVFoundation
import Shared
import SwiftUI

@Observable final class PartnerVoice {
    private(set) var current: PartnerAsset?
    private(set) var player: AVAudioPlayer?
    private(set) var bubble: PartnerAsset?
    private(set) var playbackID = UUID()
    private(set) var fromPortrait = false

    func play(_ voice: PartnerAsset?, tapped: Bool = false) {
        player?.stop()
        player = nil
        bubble = nil
        fromPortrait = tapped
        current = voice
        playbackID = UUID()
    }

    func playback(store: PartnerStore, toast: DetailToast) async {
        guard let voice = current else { return }
        do {
            let path = try await IosCollectibles.shared.localFile(store: store, asset: voice)
            try Task.checkCancellation()
            let audio = try AVAudioPlayer(contentsOf: URL(filePath: path))
            guard audio.play() else { throw CocoaError(.fileReadCorruptFile) }
            player = audio
            if fromPortrait && !voice.text.isEmpty { bubble = voice }
            while audio.isPlaying { try await Task.sleep(for: .milliseconds(100)) }
            try Task.checkCancellation()
            player = nil
            current = nil
            if bubble != nil {
                try await Task.sleep(for: .milliseconds(2200))
                bubble = nil
            }
        } catch {
            if !Task.isCancelled {
                play(nil)
                toast.show("语音播放失败，请重试")
            }
        }
    }
}
