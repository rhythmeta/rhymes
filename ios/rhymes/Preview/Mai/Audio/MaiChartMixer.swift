import Foundation

/// Pure, sample-accurate mixer for one music PCM stream plus the chart's SFX voices.
///
/// The mix timeline is the music PCM frame position. Events are addressed in frames (see
/// `MaiChartMixEvents`) and are started at their exact sample offset inside a mix buffer, so
/// high-density sections cannot bunch several hits into one UI frame.
///
/// Like the reference implementation the class is single-threaded: the engine drives it from the
/// audio render callback only, and publishes commands through its own mailbox, so no lock is needed
/// around the mixing hot path.
nonisolated final class MaiChartMixer: ChartOutputMixer, @unchecked Sendable {
    static let defaultMaxVoices = 32
    static let defaultFadeReserve = 8
    static let defaultMonoFadeMs = 15.0
    static let defaultEvictFadeMs = 8.0
    static let defaultMaxFramesPerBuffer = 2_048
    private static let softKnee: Float = 0.7

    let sampleRate: Int
    let maxFramesPerBuffer: Int

    private let resampler = MaiChartPlaybackResampler(maxOutputFrames: ChartAudioGraph.chunkFrames)
    private let bank: MaiChartSfxSampleBank
    private let monoFadeFrames: Int
    private let voicePool: MaiChartVoicePool
    private var musicBuffer: [Int16]
    private var mixBuffer: [Float]
    private var layerVolumes: [Float] = [1, 1]

    private var musicSource: ChartPcmTrack?
    private var events: [MaiChartMixEvent] = []
    private var touchHoldEvents: [MaiChartMixEvent] = []
    private var eventCursor = 0

    private(set) var currentFrame: Int64 = 0

    var musicVolume: Float = 1
    var answerVolume: Float = 1
    var judgeVolume: Float = 1
    var sfxEnabled: Bool = true


    init(
        sampleRate: Int,
        bank: MaiChartSfxSampleBank,
        maxVoices: Int = MaiChartMixer.defaultMaxVoices,
        reserve: Int = MaiChartMixer.defaultFadeReserve,
        monoFadeMs: Double = MaiChartMixer.defaultMonoFadeMs,
        evictFadeMs: Double = MaiChartMixer.defaultEvictFadeMs,
        maxFramesPerBuffer: Int = MaiChartMixer.defaultMaxFramesPerBuffer
    ) {
        self.sampleRate = sampleRate
        self.bank = bank
        monoFadeFrames = max(1, Int(monoFadeMs * Double(sampleRate) / 1000.0))
        self.maxFramesPerBuffer = max(64, maxFramesPerBuffer)
        voicePool = MaiChartVoicePool(
            maxVoices: max(1, maxVoices),
            reserve: max(2, reserve),
            evictFadeFrames: max(1, Int(evictFadeMs * Double(sampleRate) / 1000.0))
        )
        let frames = maxFramesPerBuffer
        musicBuffer = [Int16](repeating: 0, count: frames * 2)
        mixBuffer = [Float](repeating: 0, count: frames * 2)
    }

    func applyVolumes(_ live: ChartAudioControl<MaiChartMixEvent>.Snapshot) {
        musicVolume = live.musicVolume
        answerVolume = live.answerVolume
        judgeVolume = live.judgeVolume
        sfxEnabled = live.sfxEnabled
    }

    func sourceFrame(for frame: Int64, trackRate: Int, outputRate: Int) -> Int64 { frame }

    func setSpeed(_ value: Double) {
        if abs(resampler.step - value) > 0.000_001 { resampler.setStep(value) }
    }

    var hasTail: Bool { false }

    func render(into out: inout [Float], frames: Int, playing: Bool) -> Int64 {
        resampler.render(into: &out, frames: frames, mixer: self)
    }

    func setMusicSource(_ source: ChartPcmTrack?) {
        musicSource = source
    }

    /// Publishes a new event list (chart load, offset change). The cursor is re-anchored at the
    /// current frame so past events are not replayed; a touch-hold that covers the current frame is
    /// restored as a looping voice.
    func setEvents(_ newEvents: [MaiChartMixEvent]) {
        events = newEvents.sorted { $0.frame < $1.frame }
        touchHoldEvents = events.filter(\.hasTouchHoldLoop)
        reanchorCursor()
        restoreTouchHold()
    }

    func seekToFrame(_ frame: Int64) {
        resampler.reset(atFrame: frame)
        currentFrame = max(0, frame)
        voicePool.stopAll()
        reanchorCursor()
        restoreTouchHold()
    }

    /// Stops every voice (pause, mute transition, page leave).
    func pause() {
        voicePool.stopAll()
    }

    /// Re-anchors after a pause: restores a touch-hold that covers the current frame.
    func restoreAtCurrentFrame() {
        restoreTouchHold()
    }

    /// Renders `frames` frames of interleaved stereo into `out` and advances the timeline.
    /// Returns the music frame of the start of the rendered buffer.
    @discardableResult
    func render(_ out: inout [Int16], frames: Int) -> Int64 {
        precondition(frames >= 1 && frames <= maxFramesPerBuffer, "frames=\(frames) outside 1...\(maxFramesPerBuffer)")
        precondition(out.count >= frames * 2, "output buffer too small")
        let bufferStart = currentFrame

        for index in 0..<(frames * 2) { mixBuffer[index] = 0 }

        voicePool.updateLoops(bufferStartFrame: bufferStart, fadeFrames: monoFadeFrames)
        triggerEvents(bufferStart: bufferStart, frames: frames)

        layerVolumes[0] = answerVolume
        layerVolumes[1] = judgeVolume
        // Standing gain compensation: N simultaneous voices would otherwise grow the sum with N.
        let baseGain = 1 / (Float(max(voicePool.audibleVoices, 1)).squareRoot())
        voicePool.render(
            into: &mixBuffer,
            frames: frames,
            bufferStartFrame: bufferStart,
            layerVolumes: layerVolumes,
            voiceBaseGain: baseGain
        )

        addMusic(bufferStart: bufferStart, frames: frames)

        writeOutput(&out, frames: frames)
        currentFrame += Int64(frames)
        return bufferStart
    }

    func release() {
        voicePool.stopAll()
        musicSource?.close()
        musicSource = nil
    }

    // MARK: - Events

    private func triggerEvents(bufferStart: Int64, frames: Int) {
        let bufferEnd = bufferStart + Int64(frames)
        while eventCursor < events.count && events[eventCursor].frame < bufferEnd {
            let event = events[eventCursor]
            eventCursor += 1
            if !sfxEnabled {
                continue
            }
            let offset = Int(min(max(event.frame - bufferStart, 0), Int64(frames - 1)))
            if event.playsAnswer {
                if let sample = bank.sample(.answer) {
                    voicePool.start(
                        sample: sample,
                        layerIndex: 0,
                        monoGroupIndex: -1,
                        frame: event.frame,
                        offsetInBuffer: offset,
                        isLooping: false,
                        loopEnd: -1,
                        monoFadeFrames: monoFadeFrames
                    )
                }
            }
            for kindOrdinal in event.judgeKinds {
                guard let kind = MaiChartSfxKind.kind(forOrdinal: kindOrdinal) else { continue }
                guard let sample = bank.sample(kind) else {
                    continue
                }
                let looping = kind == .touchHold && event.hasTouchHoldLoop
                voicePool.start(
                    sample: sample,
                    layerIndex: 1,
                    monoGroupIndex: kind.isMono ? kindOrdinal : -1,
                    frame: event.frame,
                    offsetInBuffer: offset,
                    isLooping: looping,
                    loopEnd: looping ? event.touchHoldEndFrame : -1,
                    monoFadeFrames: monoFadeFrames
                )
            }
        }
    }

    private func reanchorCursor() {
        eventCursor = lowerBound(frame: currentFrame)
    }

    private func restoreTouchHold() {
        var hold: MaiChartMixEvent?
        for event in touchHoldEvents {
            if event.frame > currentFrame { break }
            if currentFrame < event.touchHoldEndFrame { hold = event }
        }
        guard let event = hold, let sample = bank.sample(.touchHold) else { return }
        voicePool.start(
            sample: sample,
            layerIndex: 1,
            monoGroupIndex: MaiChartSfxKind.touchHold.ordinal,
            frame: currentFrame,
            offsetInBuffer: 0,
            isLooping: true,
            loopEnd: event.touchHoldEndFrame,
            monoFadeFrames: monoFadeFrames
        )
    }

    private func lowerBound(frame: Int64) -> Int {
        var low = 0
        var high = events.count
        while low < high {
            let mid = (low + high) / 2
            if events[mid].frame < frame { low = mid + 1 } else { high = mid }
        }
        return low
    }

    // MARK: - Music and output

    private func addMusic(bufferStart: Int64, frames: Int) {
        guard let source = musicSource else { return }
        let read = source.readFrames(startFrame: bufferStart, into: &musicBuffer, outOffset: 0, frames: frames)
        guard read > 0 else { return }
        let volume = musicVolume
        for index in 0..<(read * 2) {
            mixBuffer[index] += Float(musicBuffer[index]) / 32_768 * volume
        }
    }

    private func writeOutput(_ out: inout [Int16], frames: Int) {
        for index in 0..<(frames * 2) {
            let limited = softLimit(mixBuffer[index])
            out[index] = Int16(clamping: Int(limited * 32_767))
        }
    }

    /// Soft knee limiter: transparent below 0.7, then bends smoothly towards 1.0 so summing many
    /// voices can never clip past full scale.
    private func softLimit(_ value: Float) -> Float {
        let magnitude = abs(value)
        if magnitude <= Self.softKnee { return value }
        let limited = Self.softKnee + (1 - Self.softKnee)
            * tanh((magnitude - Self.softKnee) / (1 - Self.softKnee))
        return value < 0 ? -limited : limited
    }
}
