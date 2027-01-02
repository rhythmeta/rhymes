import Foundation
import Shared

/// One decoded cue sample at the bank's sample rate.
///
/// `samples` is interleaved signed 16-bit PCM; `channels` is 1 (mono) or 2 (stereo). When
/// `loopEndFrame > loopStartFrame`, a looping voice wraps inside that sample range exactly like the
/// reference Web Audio buffer source.
nonisolated struct ChuniChartSfxSample: Sendable {
    let samples: [Int16]
    let channels: Int
    let loopStartFrame: Int
    let loopEndFrame: Int

    init(samples: [Int16], channels: Int = 1, loopStartFrame: Int = 0, loopEndFrame: Int = 0) {
        self.samples = samples
        self.channels = channels
        self.loopStartFrame = loopStartFrame
        self.loopEndFrame = loopEndFrame
    }
}

/// Independent of the music file's sample rate. All samples and loop points stay at 48 kHz.
nonisolated final class ChuniChartSfxSampleBank: Sendable {
    static let assetRate = 48_000
    let samples: [Int: ChuniChartSfxSample]

    init(samples: [Int: ChuniChartSfxSample]) {
        self.samples = samples
    }

    static func loadSync(ongeki: Bool, bundle: Bundle = .main) -> ChuniChartSfxSampleBank {
        do {
            let directory = try ChuniChartSfxCache.directory(ongeki: ongeki)
            let indices = ongeki ? Array(1...22) : ChuniChartSfxCache.cueIndices
            try ChuniChartSfxCache.ensure(directory: directory, cueIndices: indices, ongeki: ongeki, bundle: bundle)
            return try loadFromCacheDirectory(directory, indices: indices, ongeki: ongeki)
        } catch {
            return ChuniChartSfxSampleBank(samples: [:])
        }
    }

    static func loadFromCacheDirectory(_ directory: URL, indices: [Int], ongeki: Bool) throws -> ChuniChartSfxSampleBank {
        let loops = [3: (139_429, 180_563), 5: (139_429, 180_563), 12: (178_265, 262_589)]
        var loaded: [Int: ChuniChartSfxSample] = [:]
        for id in indices {
            let start = ongeki ? Int(IosOngekiStage.companion.loopStart(id: Int32(id))) : loops[id]?.0 ?? 0
            let end = ongeki ? Int(IosOngekiStage.companion.loopEnd(id: Int32(id))) : loops[id]?.1 ?? 0
            let pcm = try ChuniChartSfxCache.readPcm(directory: directory, index: id)
            loaded[id] = ChuniChartSfxSample(samples: pcm, channels: 2,
                                        loopStartFrame: start, loopEndFrame: min(end, pcm.count / 2))
        }
        return ChuniChartSfxSampleBank(samples: loaded)
    }
}
