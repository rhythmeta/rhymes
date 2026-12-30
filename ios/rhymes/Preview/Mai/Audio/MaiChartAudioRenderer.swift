import Foundation
import os

/// PCM music and sound effects for the chart preview.
///
/// The whole mix is produced by `MaiChartMixer` inside one `AVAudioSourceNode` render callback: the
/// decoded music PCM and every SFX voice share the same output latency, and an SFX event starts on
/// the exact sample frame of its event. The chart clock is extrapolated from the render timestamps
/// the graph reports, which makes the visible chart follow the audible mix instead of a coarsely
/// reported player position.
///
/// Threading: the UI thread only publishes commands (`play`/`pause`/`seek`/settings) through
/// `ChartAudioControl` and reads `chartPositionMs`; it never touches the mixer. The render callback
/// drains that mailbox and is the single writer of all mixer, resampler and clock state.
nonisolated final class MaiChartAudioRenderer: @unchecked Sendable {
    private static let fallbackSampleRate = 48_000

    /// Main-thread state. Guarded because `prepare` is asynchronous and may resume off the main
    /// actor while the UI keeps calling `play`/`pause`/`seek`.
    ///
    /// `@unchecked Sendable` is deliberate: `MaiChartAudioEvent` is the reference engine's mutable event
    /// class, and every access to this state happens inside `stateLock`.
    private struct RendererState: @unchecked Sendable {
        var graph: ChartAudioGraph?
        var isReady = false
        var preparedKey: String?
        var generation: UInt64 = 0
        var trackDurationMs: Double = 0

        /// Last published configuration, kept even when no mixer exists yet (chart loaded before the
        /// track finished preparing, or a settings change while preparing).
        var rawEvents: [MaiChartAudioEvent] = []
        var leadInMs: Double = 0
        var chartDurationMs: Double = 0
        var musicOffsetMs = 0
        var sfxOffsetMs = 0

        /// Play/pause/seek requests made before the track was ready, honoured on the first ready mixer.
        var desiredPlaying = false
        var pendingSeek: (chartTimeMs: Double, playAfterSeek: Bool)?
    }

    private let control = ChartAudioControl<MaiChartMixEvent>()
    private let stateLock = OSAllocatedUnfairLock(initialState: RendererState())
    private let audioSession = ChartAudioSession()

    // MARK: - Lifecycle

    /// Prepares a previously downloaded MP3 and starts the mix once its first frames are decoded.
    /// Returns false when the track cannot be played at all; the chart then runs silently.
    func prepare(fileURL: URL, key: String) async -> Bool {
        let current = stateLock.withLockUnchecked { $0 }
        if current.isReady, current.preparedKey == key, current.graph != nil { return true }

        let stale = stateLock.withLockUnchecked { state -> ChartAudioGraph? in
            let previous = state.graph
            state.graph = nil
            state.isReady = false
            state.preparedKey = nil
            state.trackDurationMs = 0
            state.generation &+= 1
            return previous
        }
        // A different track replaces the current one: tear the old graph down first so it cannot keep
        // playing (or leak) while the new track is being decoded.
        stale?.teardown()
        control.resetTransport()
        let generation = stateLock.withLockUnchecked { $0.generation }

        let stream = ChartPcmTrack(url: fileURL, codec: .mp3)
        stream.start()
        let ready = await stream.awaitReady()
        guard ready, stream.sampleRate > 0 else {
            stream.close()
            return false
        }
        guard stateLock.withLockUnchecked({ $0.generation }) == generation else {
            stream.close()
            return false
        }
        let sampleRate = Self.validSampleRate(stream.sampleRate)
        let bank = await Task.detached(priority: .userInitiated) {
            MaiChartSfxSampleBank.load(sampleRate: sampleRate, bundle: .main)
        }.value
        guard stateLock.withLockUnchecked({ $0.generation }) == generation else {
            stream.close()
            return false
        }
        guard let graph = makeGraph(stream: stream, bank: bank, sampleRate: sampleRate) else {
            stream.close()
            return false
        }
        let duration = stream.durationMs > 0 ? stream.durationMs : 0
        let committed = stateLock.withLockUnchecked { state -> Bool in
            guard state.generation == generation else { return false }
            state.graph = graph
            state.isReady = true
            state.preparedKey = key
            state.trackDurationMs = duration
            return true
        }
        guard committed else {
            // A newer preparation (or a release) won the race: drop this graph instead of leaking it.
            graph.teardown()
            return false
        }
        let initialSpeed = control.snapshot.playbackSpeed
        control.mutate { state in
            var clock = ChartAudioClock(sampleRate: sampleRate, maximumSpeed: 2)
            // The speed may have been set while the track was still decoding; the clock has to start
            // at that rate or the chart would run at 1x against a faster music stream.
            clock.setSpeed(initialSpeed, nanoTime: ChartAudioHostTime.nowNanos())
            state.clock = clock
            // `play()` may already have started the graph (it is latched before the track is ready);
            // seed the clock as playing so the first timestamp anchors a running clock.
            if state.mixPlaying {
                state.clock?.setPlaying(true, nanoTime: ChartAudioHostTime.nowNanos())
            }
        }
        publishEvents()
        flushLatchedRequests()
        return true
    }

    /// Publishes the frame-addressed event timeline to the mixer. Safe before the track is ready; the
    /// configuration is kept for the moment the mixer appears, and re-published on every change.
    func configure(events: [MaiChartAudioEvent], leadInMs: Double, durationMs: Double,
                   musicOffsetMs: Int, sfxOffsetMs: Int) {
        stateLock.withLockUnchecked { state in
            state.rawEvents = events
            state.leadInMs = leadInMs
            state.chartDurationMs = durationMs
            state.musicOffsetMs = musicOffsetMs
            state.sfxOffsetMs = sfxOffsetMs
        }
        publishEvents()
    }

    /// Tears the audio graph down; called when the preview page goes away.
    func release() {
        let graph = stateLock.withLockUnchecked { state -> ChartAudioGraph? in
            let stale = state.graph
            state.graph = nil
            state.isReady = false
            state.preparedKey = nil
            state.trackDurationMs = 0
            state.desiredPlaying = false
            state.pendingSeek = nil
            state.generation &+= 1
            return stale
        }
        graph?.teardown()
        control.resetTransport()
        audioSession.deactivate()
    }

    // MARK: - Transport

    func play() {
        let snapshot = stateLock.withLockUnchecked { state in
            state.desiredPlaying = true
            return (state.graph, state.isReady)
        }
        guard let graph = snapshot.0, snapshot.1 else { return }
        audioSession.activateIfNeeded()
        control.mutate { $0.commands.append(.play) }
        try? graph.start()
    }

    func pause() {
        let graph = stateLock.withLockUnchecked { state -> ChartAudioGraph? in
            state.desiredPlaying = false
            return state.graph
        }
        control.mutate { $0.freeze() }
        guard let graph else { return }
        // Stopping the engine stops the render callback, so the clock is frozen here and the queued
        // commands are applied by the first callback after the next start. Nothing is audible while
        // paused, so deferring them is equivalent to the reference engine's idle mix thread.
        graph.pause()
        control.mutate { $0.commands.append(.pause) }
    }

    func stopSfx() {
        control.mutate { $0.commands.append(.stopVoices) }
    }

    /// Seeks to a chart position; the frame mapping goes through `MaiAudioTimeline` so the music offset is
    /// applied exactly once.
    func seek(toChartTimeMs chartTimeMs: Double, playAfterSeek: Bool) {
        let configuration = stateLock.withLockUnchecked { state in
            (state.graph, state.isReady, state.leadInMs, state.musicOffsetMs, state.chartDurationMs)
        }
        guard let graph = configuration.0, configuration.1 else {
            stateLock.withLockUnchecked { state in
                state.pendingSeek = (chartTimeMs, playAfterSeek)
                state.desiredPlaying = playAfterSeek
            }
            return
        }
        let targetFrame = max(0, MaiAudioTimeline.frame(
            forMusicPositionMs: MaiAudioTimeline.musicPositionMs(
                chartTimeMs: chartTimeMs,
                leadInMs: configuration.2,
                musicOffsetMs: configuration.3
            ),
            sampleRate: graph.sampleRate
        ))
        let limit = configuration.4 > 0 ? configuration.4 : Double.greatestFiniteMagnitude
        control.mutate { $0.seek(frame: targetFrame, positionMs: min(max(0, chartTimeMs), limit), playAfterSeek: playAfterSeek) }
        if playAfterSeek {
            stateLock.withLockUnchecked { $0.desiredPlaying = true }
            audioSession.activateIfNeeded()
            try? graph.start()
        }
    }

    // MARK: - Settings

    func setPlaybackSpeed(_ speed: Float) {
        let clamped = min(2, max(0.1, speed))
        control.mutate { $0.playbackSpeed = clamped }
    }

    func setMusicVolume(_ volume: Float) {
        let clamped = min(1, max(0, volume))
        control.mutate { $0.musicVolume = clamped }
    }

    func setAnswerVolume(_ volume: Float) {
        let clamped = min(1, max(0, volume))
        control.mutate { $0.answerVolume = clamped }
    }

    func setJudgeVolume(_ volume: Float) {
        let clamped = min(1, max(0, volume))
        control.mutate { $0.judgeVolume = clamped }
    }

    func setSfxEnabled(_ enabled: Bool) {
        control.mutate { $0.sfxEnabled = enabled }
    }

    /// Rebuilds the event frames while keeping the current chart position.
    func setSfxOffsetMs(_ offsetMs: Int) {
        let changed = stateLock.withLockUnchecked { state -> Bool in
            guard state.sfxOffsetMs != offsetMs else { return false }
            state.sfxOffsetMs = offsetMs
            return true
        }
        if changed { publishEvents() }
    }

    /// Changes the music offset and re-seeks so the chart position does not jump. The mapping and its
    /// inverse live in `MaiAudioTimeline`, so a non-zero offset never doubles.
    func setMusicOffsetMs(_ offsetMs: Int) {
        let currentOffset = stateLock.withLockUnchecked { $0.musicOffsetMs }
        guard currentOffset != offsetMs else { return }
        // Capture the audible position with the *old* mapping before the offset changes; reading it
        // afterwards would mix the two timelines.
        let position = chartPositionMs
        let wasPlaying = control.snapshot.mixPlaying
        stateLock.withLockUnchecked { $0.musicOffsetMs = offsetMs }
        seek(toChartTimeMs: position, playAfterSeek: wasPlaying)
        publishEvents()
    }

    // MARK: - Introspection

    var durationMs: Double {
        stateLock.withLockUnchecked { $0.trackDurationMs }
    }

    /// Audible chart position in milliseconds, extrapolated from the last render timestamp.
    var chartPositionMs: Double {
        let state = stateLock.withLockUnchecked { $0 }
        guard state.isReady else { return 0 }
        return control.chartPosition(durationMs: state.chartDurationMs) { frame, sampleRate in
            MaiAudioTimeline.chartTimeForFrame(frame, leadInMs: state.leadInMs,
                                               musicOffsetMs: state.musicOffsetMs, sampleRate: sampleRate)
        }
    }

    // MARK: - Configuration plumbing

    private func publishEvents() {
        let configuration = stateLock.withLockUnchecked { state in
            (state.graph, state.isReady, state.rawEvents, state.leadInMs,
             state.musicOffsetMs, state.sfxOffsetMs)
        }
        guard let graph = configuration.0, configuration.1 else { return }
        let events = MaiChartMixEvents.build(
            events: configuration.2,
            leadInMs: configuration.3,
            musicOffsetMs: configuration.4,
            sfxOffsetMs: Double(configuration.5),
            sampleRate: graph.sampleRate
        )
        control.mutate { $0.commands.append(.setEvents(events)) }
    }

    /// Applies a seek or a play request that arrived before the track was ready.
    private func flushLatchedRequests() {
        let latched = stateLock.withLockUnchecked { state -> (seek: (Double, Bool)?, playing: Bool) in
            let seek = state.pendingSeek
            state.pendingSeek = nil
            return (seek, state.desiredPlaying)
        }
        if let pending = latched.seek {
            seek(toChartTimeMs: pending.0, playAfterSeek: pending.1)
        }
        if latched.playing {
            play()
        }
    }

    // MARK: - Graph construction

    private func makeGraph(stream: ChartPcmTrack, bank: MaiChartSfxSampleBank, sampleRate: Int) -> ChartAudioGraph? {
        let mixerFrames = ChartAudioGraph.chunkFrames * Int(MaiChartPlaybackResampler.maximumStep) + 8
        let mixer = MaiChartMixer(
            sampleRate: sampleRate,
            bank: bank,
            maxFramesPerBuffer: mixerFrames
        )
        return control.makeGraph(track: stream, mixer: mixer, sampleRate: sampleRate)
    }

    private static func validSampleRate(_ sampleRate: Int) -> Int {
        guard sampleRate >= 8_000, sampleRate <= 192_000 else { return fallbackSampleRate }
        return sampleRate
    }
}
