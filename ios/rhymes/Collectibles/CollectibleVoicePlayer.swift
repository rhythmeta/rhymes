import AVFoundation
import Shared
import SwiftUI

enum CollectibleVoice: Equatable {
    case partner(PartnerAsset)
    case system(ChuniVoice)
}

@Observable final class CollectibleVoicePlayer {
    private(set) var current: CollectibleVoice?
    private(set) var player: AVAudioPlayer?
    private(set) var bubble: PartnerAsset?
    private(set) var playbackID = UUID()
    private(set) var fromPortrait = false

    func play(_ voice: CollectibleVoice?, tapped: Bool = false) {
        player?.stop()
        player = nil
        bubble = nil
        fromPortrait = tapped
        current = voice
        playbackID = UUID()
    }

    func playback(store: CatalogUpdates, toast: DetailToast) async {
        guard let voice = current else { return }
        do {
            let audio: AVAudioPlayer
            switch voice {
            case .partner(let asset):
                let path = try await IosCollectibles.shared.localFile(store: store.partners, asset: asset)
                try Task.checkCancellation()
                audio = try AVAudioPlayer(contentsOf: URL(filePath: path))
            case .system(let clip):
                let path = try await IosCollectibles.shared.localVoice(store: store.chuniCollectibles, voice: clip)
                try Task.checkCancellation()
                let data = try await Task.detached { try Self.decode(path) }.value
                try Task.checkCancellation()
                audio = try AVAudioPlayer(data: data)
            }
            guard audio.play() else { throw CocoaError(.fileReadCorruptFile) }
            player = audio
            if fromPortrait, case .partner(let asset) = voice, !asset.text.isEmpty { bubble = asset }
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
                toast.show(L10n.text("语音播放失败，请重试"))
            }
        }
    }

    // AVAudioPlayer needs a PCM container for the short Vorbis clips.
    nonisolated private static func decode(_ path: String) throws -> Data {
        let data = try Data(contentsOf: URL(filePath: path))
        guard data.count <= Int(Int32.max), ChuniChartOggValidator.isComplete(data) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        var samples: UnsafeMutablePointer<Int16>?
        var frames: Int32 = 0, channels: Int32 = 0, rate: Int32 = 0
        let ok = data.withUnsafeBytes { raw in
            chunithm_decode_vorbis(raw.bindMemory(to: UInt8.self).baseAddress, Int32(data.count),
                                    &samples, &frames, &channels, &rate)
        }
        defer { if let samples { chunithm_free_vorbis(samples) } }
        guard ok != 0, let samples, frames > 0, (1...2).contains(channels), (1...384000).contains(rate),
              let count = UInt32(exactly: Int(frames) * Int(channels) * 2), count <= UInt32.max - 36
        else { throw CocoaError(.fileReadCorruptFile) }
        var wav = Data("RIFF".utf8)
        func append<T: FixedWidthInteger>(_ value: T) {
            withUnsafeBytes(of: value.littleEndian) { wav.append(contentsOf: $0) }
        }
        append(count + 36)
        wav.append(Data("WAVEfmt ".utf8))
        append(UInt32(16))
        append(UInt16(1))
        append(UInt16(channels))
        append(rate)
        append(rate * channels * 2)
        append(UInt16(channels * 2))
        append(UInt16(16))
        wav.append(Data("data".utf8))
        append(count)
        wav.append(UnsafeRawPointer(samples).assumingMemoryBound(to: UInt8.self), count: Int(count))
        return wav
    }
}
