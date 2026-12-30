import Foundation
import os

nonisolated enum ChartAudioCommand<Event: Sendable>: Sendable {
    case play
    case pause
    case seek(frame: Int64, playAfterSeek: Bool, token: UInt64)
    case setEvents([Event])
    case stopVoices
}

/// Lock-guarded control block shared by the UI thread (writer) and the audio render callback
/// (reader). Values the mixer needs on every buffer live here so the callback takes the lock exactly
/// once per buffer, and the critical sections are field copies only — never blocking work.
nonisolated final class ChartAudioControl<Event: Sendable>: @unchecked Sendable {
    struct Snapshot: Sendable {
        var musicVolume: Float = 1
        var sfxVolume: Float = 1
        var answerVolume: Float = 1
        var judgeVolume: Float = 1
        var sfxEnabled = true
        var playbackSpeed: Float = 1
        var mixPlaying = false

        /// Chart clock, seeded by the render callback. Optional because the sample rate is only
        /// known once the track format has been decoded.
        var clock: ChartAudioClock?

        /// Chart position published the moment a seek is requested, so the UI never shows the old
        /// position while the render thread catches up.
        var requestedSeekPositionMs: Double = 0
        var requestedSeekToken: UInt64 = 0
        var appliedSeekToken: UInt64 = 0
        var seekGeneration: UInt64 = 0

        var commands: [ChartAudioCommand<Event>] = []

        mutating func freeze() {
            mixPlaying = false
            clock?.setPlaying(false, nanoTime: ChartAudioHostTime.nowNanos())
        }

        mutating func seek(frame: Int64, positionMs: Double, playAfterSeek: Bool) {
            seekGeneration &+= 1
            requestedSeekPositionMs = positionMs
            requestedSeekToken = seekGeneration
            commands.append(.seek(frame: frame, playAfterSeek: playAfterSeek, token: seekGeneration))
        }
    }

    private let lock = OSAllocatedUnfairLock(initialState: Snapshot())

    var snapshot: Snapshot { lock.withLockUnchecked { $0 } }

    func mutate<T>(_ body: (inout Snapshot) -> T) -> T { lock.withLockUnchecked(body) }

    func chartPosition(durationMs: Double, timeAt: (Int64, Int) -> Double) -> Double {
        let live = snapshot
        if live.requestedSeekToken > live.appliedSeekToken { return live.requestedSeekPositionMs }
        guard let clock = live.clock, clock.sampleRate > 0 else { return 0 }
        let frame = Int64(max(0, clock.positionFrameAt(ChartAudioHostTime.nowNanos()).rounded(.down)))
        let limit = durationMs > 0 ? durationMs : Double.greatestFiniteMagnitude
        return min(max(0, timeAt(frame, clock.sampleRate)), limit)
    }

    /// Copies the control values and clears the command mailbox in one critical section. The drained
    /// array keeps its storage, so the callback never has to allocate for the hand-off itself.
    func beginBuffer() -> Snapshot {
        lock.withLockUnchecked { state in
            let drained = state
            if !state.commands.isEmpty { state.commands = [] }
            return drained
        }
    }

    /// Releases the clock and the mailbox but keeps the user's mix settings (volume, speed, mute).
    /// Used when a track is replaced by another one.
    func resetTransport() {
        lock.withLockUnchecked { state in
            state.commands = []
            state.clock = nil
            state.mixPlaying = false
            state.requestedSeekPositionMs = 0
            state.requestedSeekToken = 0
            state.appliedSeekToken = 0
            state.seekGeneration = 0
        }
    }

    /// Full reset used when the preview page goes away: also returns the mix settings to defaults so
    /// a later preview cannot inherit values from the previous page.
    func resetAll() {
        lock.withLockUnchecked { state in
            state = Snapshot()
        }
    }
}

// MARK: - Render-thread scratch

/// Mutable state owned exclusively by the audio render callback.
nonisolated final class ChartRenderThreadState: @unchecked Sendable {
    var timestampCounter = 0
    /// Set for the first rendered buffer after play/seek so the clock is seeded immediately instead
    /// of one poll interval into playback (which would leave the chart at 0 while the music runs).
    var needsClockSeed = true
    var mixScratch: [Float]

    init(maxOutputFrames: Int) {
        mixScratch = [Float](repeating: 0, count: max(1, maxOutputFrames) * 2)
    }
}
