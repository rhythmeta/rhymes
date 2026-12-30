import AVFoundation
import Foundation
import os
import Shared

// MARK: - Commands and control state

/// Everything that has to reach the mixer: only the audio render callback may mutate the mixer, so
/// the UI thread publishes commands instead of touching it.
nonisolated enum ChuniChartAudioCommand: Sendable {
    case play
    case pause
    case seek(frame: Int64, playAfterSeek: Bool, token: UInt64)
    case setEvents([ChuniChartMixEvent])
    case stopVoices
}

// MARK: - Renderer

/// PCM music + SFX renderer for the chart preview — the chunithmd adaptation of maimaid's
/// `ChuniChartAudioRenderer`.
///
/// The whole mix is produced by `ChuniChartMixer` inside one `AVAudioSourceNode` render callback: the
/// decoded music PCM and every SFX voice share the same output latency, and an SFX event starts on
/// the exact sample frame of its event. The mixer resamples music onto the 48 kHz output clock
/// while SFX play at native speed. The chart clock is extrapolated from the render timestamps the
/// graph reports, so the visible chart follows the audible mix.
///
/// Threading: the UI thread only publishes commands (`play`/`pause`/`seek`/settings) through
/// `ChartAudioControl` and reads `chartPositionMs`; it never touches the mixer. The render callback
/// drains that mailbox and is the single writer of all mixer and clock state.
nonisolated final class ChuniChartAudioRenderer: @unchecked Sendable {
    private static let outputChunkFrames = 1_024
    private static let timestampPollBuffers = 4

    /// Main-thread state. Guarded because `prepare` is asynchronous and may resume off the main
    /// actor while the UI keeps calling `play`/`pause`/`seek`.
    private struct RendererState: @unchecked Sendable {
        var graph: ChartAudioGraph?
        var isReady = false
        var preparedKey: String?
        var generation: UInt64 = 0
        var trackDurationMs: Double = 0

        /// Last published configuration, kept even when no mixer exists yet (chart loaded before
        /// the track finished preparing, or a difficulty switch while the audio is still decoding).
        var chart: PreviewChart?
        var chartDurationMs: Double = 0

        /// Play/pause/seek requests made before the track was ready, honoured on the first ready
        /// graph.
        var desiredPlaying = false
        var pauseToken: UInt64 = 0
        var pendingSeek: (chartTimeMs: Double, playAfterSeek: Bool)?
    }

    private let control = ChartAudioControl<ChuniChartAudioCommand>()
    private let stateLock = OSAllocatedUnfairLock(initialState: RendererState())
    private let audioSession = ChartAudioSession()
    private let errorLock = OSAllocatedUnfairLock<String?>(initialState: nil)

    /// Download progress sink updated by the shared downloader's callbacks; read by the engine.
    private let tracker = ChuniChartDownloadTracker()

    // MARK: - Lifecycle

    /// Prepares the audio for `audioPath`: uses the persistent OGG cache when valid, downloads the
    /// complete file through the shared repository otherwise, decodes it into memory and starts the
    /// graph once a short lead is decoded. The SFX bank is loaded alongside the track.
    ///
    /// The chart itself is published separately with `configure(chart:durationMs:)` (the engine
    /// calls it synchronously on the main actor before starting this asynchronous preparation), so
    /// only sendable values cross into the concurrent preparation. Returns false when the track
    /// cannot be played; the chart then runs silently.
    func prepare(source: PreviewSource, audioPath: String) async -> Bool {
        // Same track already decoded (e.g. another difficulty of the same song): keep the PCM,
        // rebuild the SFX timeline for the new chart (already queued by `configure`), stop playback
        // voices and reset the position to 0, paused.
        let sameTrack = stateLock.withLockUnchecked { state -> ChartAudioGraph? in
            guard state.isReady, state.preparedKey == audioPath, let graph = state.graph else { return nil }
            state.desiredPlaying = false
            state.pendingSeek = nil
            return graph
        }
        if let graph = sameTrack {
            control.mutate { state in
                state.mixPlaying = false
                state.clock?.setPlaying(false, nanoTime: ChartAudioHostTime.nowNanos())
                state.seekGeneration &+= 1
                state.requestedSeekPositionMs = 0
                state.requestedSeekToken = state.seekGeneration
                state.commands.append(.seek(frame: 0, playAfterSeek: false, token: state.seekGeneration))
            }
            graph.pause()
            setError(nil)
            return true
        }

        // Validate the manifest's audio path before touching the cache or the network.
        do {
            _ = try ChuniChartTrackCache.audioId(audioPath)
        } catch {
            setError(error.localizedDescription)
            return false
        }

        // A different track replaces the current one: tear the old graph down first so it cannot
        // keep playing (or leak) while the new track is being decoded and downloaded.
        let stale = stateLock.withLockUnchecked { state -> ChartAudioGraph? in
            let previous = state.graph
            state.graph = nil
            state.isReady = false
            state.preparedKey = nil
            state.trackDurationMs = 0
            state.desiredPlaying = false
            state.pendingSeek = nil
            state.generation &+= 1
            return previous
        }
        stale?.teardown()
        control.resetTransport()
        setError(nil)
        let generation = stateLock.withLockUnchecked { $0.generation }

        // Decode the bundled FLAC cues into the persistent PCM cache alongside the song download /
        // decode; the result is joined only once the track has a usable preroll.
        let bankTask = Task.detached(priority: .userInitiated) {
            ChuniChartSfxSampleBank.loadSync()
        }

        // Resolve a decodable file. A corrupt / truncated cached file is evicted and the track is
        // downloaded again, so a bad cache can never permanently block the preview.
        var track: ChartPcmTrack?
        var lastFailure = "Unable to load chart audio"
        var attempt = 0
        while attempt < 2 {
            attempt += 1
            if Task.isCancelled || !isCurrent(generation) {
                bankTask.cancel()
                return false
            }
            let fileURL: URL
            do {
                if let cached = ChuniChartTrackCache.touch(audioPath: audioPath) {
                    fileURL = cached
                } else {
                    fileURL = try await ChuniChartTrackCache.download(source: source, audioPath: audioPath, tracker: tracker)
                }
            } catch {
                if Task.isCancelled || !isCurrent(generation) {
                    bankTask.cancel()
                    return false
                }
                lastFailure = "Unable to download chart audio: \(error.localizedDescription)"
                break
            }
            if Task.isCancelled || !isCurrent(generation) {
                bankTask.cancel()
                return false
            }

            let candidate = ChartPcmTrack(url: fileURL, codec: .vorbis)
            candidate.start()
            let ready = await candidate.awaitReady()
            if Task.isCancelled || !isCurrent(generation) {
                candidate.close()
                bankTask.cancel()
                return false
            }
            if ready, candidate.sampleRate > 0, candidate.frameCount > 0 {
                track = candidate
                break
            }
            lastFailure = candidate.failureDescription ?? "Unable to decode the chart track"
            candidate.close()
            // Drop the unusable file and retry once from the network.
            ChuniChartTrackCache.evict(audioPath: audioPath)
        }

        guard let track else {
            bankTask.cancel()
            if isCurrent(generation) {
                setError(lastFailure)
                control.resetTransport()
            }
            return false
        }

        let sampleRate = track.sampleRate
        guard sampleRate >= 8_000, sampleRate <= 192_000 else {
            track.close()
            bankTask.cancel()
            if isCurrent(generation) {
                setError("Unsupported chart audio sample rate: \(sampleRate)")
            }
            return false
        }

        let bank = await bankTask.value
        if Task.isCancelled || !isCurrent(generation) {
            track.close()
            return false
        }
        guard let graph = makeGraph(track: track, bank: bank, sampleRate: ChuniChartSfxSampleBank.assetRate) else {
            track.close()
            if isCurrent(generation) { setError("Unable to start the audio graph for the chart track") }
            return false
        }

        let trackDuration = track.durationMs
        let committed = stateLock.withLockUnchecked { state -> Bool in
            guard state.generation == generation else { return false }
            state.graph = graph
            state.isReady = true
            state.preparedKey = audioPath
            state.trackDurationMs = trackDuration
            return true
        }
        guard committed else {
            // A newer preparation (or a release) won the race: drop this graph instead of leaking it.
            graph.teardown()
            return false
        }

        let initialSpeed = control.snapshot.playbackSpeed
        control.mutate { state in
            var clock = ChartAudioClock(sampleRate: graph.sampleRate, maximumSpeed: 3)
            // The speed may have been set while the track was still decoding; the clock has to start
            // at that rate or the chart would run at 1x against a faster music stream.
            clock.setSpeed(initialSpeed, nanoTime: ChartAudioHostTime.nowNanos())
            state.clock = clock
            if state.mixPlaying {
                state.clock?.setPlaying(true, nanoTime: ChartAudioHostTime.nowNanos())
            }
        }
        publishEvents()
        flushLatchedRequests()
        setError(nil)
        return true
    }

    /// Publishes the chart whose SFX events are baked into the music PCM. Safe before the track is
    /// ready: the configuration is kept for the moment the graph appears, and re-published on every
    /// change (difficulty switch on the same audio, reload).
    func configure(chart: PreviewChart, durationMs: Double) {
        stateLock.withLockUnchecked { state in
            state.chart = chart
            state.chartDurationMs = max(0, durationMs)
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
            state.chart = nil
            state.chartDurationMs = 0
            state.desiredPlaying = false
            state.pendingSeek = nil
            state.generation &+= 1
            return stale
        }
        graph?.teardown()
        control.resetAll()
        tracker.begin()
        setError(nil)
        audioSession.deactivate()
    }

    // MARK: - Transport

    func play() {
        let snapshot = stateLock.withLockUnchecked { state -> (ChartAudioGraph?, Bool) in
            state.desiredPlaying = true
            return (state.graph, state.isReady)
        }
        guard let graph = snapshot.0, snapshot.1 else { return }
        audioSession.activateIfNeeded { setError($0) }
        control.mutate { $0.commands.append(.play) }
        do {
            try graph.start()
            setError(nil)
        } catch {
            setError("Unable to start audio playback: \(error.localizedDescription)")
        }
    }

    func pause() {
        let (graph, token) = stateLock.withLockUnchecked { state in
            state.desiredPlaying = false
            state.pauseToken &+= 1
            return (state.graph, state.pauseToken)
        }
        control.mutate { state in
            state.mixPlaying = false
            state.clock?.setPlaying(false, nanoTime: ChartAudioHostTime.nowNanos())
        }
        guard let graph else { return }
        control.mutate { $0.commands.append(.pause) }
        // Keep the callback alive through the longest existing release (500 ms).
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { [weak self, weak graph] in
            guard let self, let graph, self.stateLock.withLockUnchecked({
                $0.graph === graph && !$0.desiredPlaying && $0.pauseToken == token
            }) else { return }
            graph.pause()
        }
    }

    func stopSfx() {
        control.mutate { $0.commands.append(.stopVoices) }
    }

    /// Seeks to a chart position (milliseconds), clamped to the configured chart duration.
    func seek(toChartTimeMs chartTimeMs: Double, playAfterSeek: Bool) {
        let configuration = stateLock.withLockUnchecked { state in
            (state.graph, state.isReady, state.chartDurationMs)
        }
        guard let graph = configuration.0, configuration.1 else {
            stateLock.withLockUnchecked { state in
                state.pendingSeek = (chartTimeMs, playAfterSeek)
                state.desiredPlaying = playAfterSeek
            }
            return
        }
        let limit = configuration.2 > 0 ? configuration.2 : Double.greatestFiniteMagnitude
        let clampedMs = min(max(0, chartTimeMs), limit)
        let targetFrame = Int64((clampedMs * Double(graph.sampleRate) / 1000).rounded())
        control.mutate { state in
            state.seekGeneration &+= 1
            state.requestedSeekPositionMs = clampedMs
            state.requestedSeekToken = state.seekGeneration
            state.commands.append(
                .seek(frame: targetFrame, playAfterSeek: playAfterSeek, token: state.seekGeneration)
            )
        }
        if playAfterSeek {
            stateLock.withLockUnchecked { $0.desiredPlaying = true }
            audioSession.activateIfNeeded { setError($0) }
            do {
                try graph.start()
                setError(nil)
            } catch {
                setError("Unable to start audio playback: \(error.localizedDescription)")
            }
        }
    }

    // MARK: - Settings

    /// Effective music + SFX playback rate (settings speed × 1.5 boost, clamped to 0.1...3).
    func setPlaybackSpeed(_ speed: Float) {
        let clamped = min(3, max(0.1, speed))
        control.mutate { $0.playbackSpeed = clamped }
    }

    func setMusicVolume(_ volume: Float) {
        let clamped = min(1, max(0, volume))
        control.mutate { $0.musicVolume = clamped }
    }

    func setSfxVolume(_ volume: Float) {
        let clamped = min(1, max(0, volume))
        control.mutate { $0.sfxVolume = clamped }
    }

    func setSfxEnabled(_ enabled: Bool) {
        control.mutate { $0.sfxEnabled = enabled }
    }

    // MARK: - Introspection

    /// Decoded track duration in milliseconds (0 while not ready).
    var trackDurationMs: Double {
        stateLock.withLockUnchecked { $0.trackDurationMs }
    }

    /// Audible chart position in milliseconds, extrapolated from the last render timestamp.
    var chartPositionMs: Double {
        let state = stateLock.withLockUnchecked { $0 }
        guard state.isReady else { return 0 }
        let live = control.snapshot
        if live.requestedSeekToken > live.appliedSeekToken { return live.requestedSeekPositionMs }
        guard let clock = live.clock, clock.sampleRate > 0 else { return 0 }
        let frame = Int64(max(0, clock.positionFrameAt(ChartAudioHostTime.nowNanos()).rounded(.down)))
        let chart = Double(frame) * 1000.0 / Double(clock.sampleRate)
        let limit = state.chartDurationMs > 0 ? state.chartDurationMs : Double.greatestFiniteMagnitude
        return min(max(0, chart), limit)
    }

    /// Download progress snapshot while the network download is in flight, else nil.
    var downloadProgress: ChartDownloadProgress? { tracker.progress }

    /// Last failure message, for the engine's `.failed` state.
    var failureDescription: String? { errorLock.withLockUnchecked { $0 } }

    // MARK: - Configuration plumbing

    private func publishEvents() {
        let configuration = stateLock.withLockUnchecked { state in
            (state.graph, state.chart, state.chartDurationMs)
        }
        guard let graph = configuration.0, let chart = configuration.1, graph.sampleRate > 0 else { return }
        let events = ChuniChartMixEvent.build(chart: chart)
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

    private func isCurrent(_ generation: UInt64) -> Bool {
        stateLock.withLockUnchecked { $0.generation == generation }
    }

    private func setError(_ message: String?) {
        errorLock.withLockUnchecked { $0 = message }
    }

    // MARK: - Graph construction

    private func makeGraph(
        track: ChartPcmTrack,
        bank: ChuniChartSfxSampleBank,
        sampleRate: Int
    ) -> ChartAudioGraph? {
        guard let format = AVAudioFormat(standardFormatWithSampleRate: Double(sampleRate), channels: 2) else {
            return nil
        }
        let chunkFrames = Self.outputChunkFrames
        let mixer = ChuniChartMixer(sampleRate: track.sampleRate, bank: bank, maxFramesPerBuffer: chunkFrames)
        mixer.setMusicSource(track)
        let live = control.snapshot
        mixer.musicVolume = live.musicVolume
        mixer.sfxVolume = live.sfxVolume
        mixer.sfxEnabled = live.sfxEnabled

        mixer.setSpeed(Double(live.playbackSpeed))
        let renderState = ChartRenderThreadState(maxOutputFrames: chunkFrames)
        let pollBuffers = Self.timestampPollBuffers
        let engine = AVAudioEngine()
        // Capture the control block, not `self`: the engine keeps the block alive for the lifetime of
        // the graph, and a `self` capture would create a retain cycle with the renderer.
        let control = self.control

        let renderBlock: AVAudioSourceNodeRenderBlock = { isSilence, timestamp, frameCount, audioBufferList in
            let buffers = UnsafeMutableAudioBufferListPointer(audioBufferList)
            let hostNanos = ChartAudioHostTime.nanos(from: timestamp.pointee)
            let live = control.beginBuffer()
            var playing = live.mixPlaying
            for command in live.commands {
                switch command {
                case .play:
                    playing = true
                    renderState.needsClockSeed = true
                    mixer.restoreAtCurrentFrame()
                    control.mutate { state in
                        state.mixPlaying = true
                        state.clock?.setPlaying(true, nanoTime: hostNanos)
                    }
                case .pause:
                    playing = false
                    mixer.pause()
                    control.mutate { state in
                        state.mixPlaying = false
                        state.clock?.setPlaying(false, nanoTime: hostNanos)
                    }
                case let .seek(frame, playAfterSeek, token):
                    mixer.seekToFrame(frame)
                    // If the seek lands outside what the background decoder has produced, restart
                    // the decoder there instead of leaving the music silent until it catches up.
                    let sourceFrame = frame * Int64(track.sampleRate) / Int64(sampleRate)
                    if !track.isComplete,
                       sourceFrame >= track.decodedFrames || sourceFrame < track.baseFrame {
                        track.requestSeek(frame: sourceFrame)
                    }
                    renderState.needsClockSeed = true
                    playing = playAfterSeek || playing
                    control.mutate { state in
                        state.mixPlaying = playing
                        state.appliedSeekToken = token
                        state.clock?.reset(frame: Double(frame), nanoTime: hostNanos, playing: playing)
                    }
                case let .setEvents(events):
                    mixer.setEvents(events)
                case .stopVoices:
                    mixer.pause()
                }
            }

            let requestedSpeed = Double(live.playbackSpeed)
            mixer.setSpeed(requestedSpeed)
            if let clock = live.clock, abs(clock.playbackSpeed - requestedSpeed) > 0.000_001 {
                control.mutate { state in
                    state.clock?.setSpeed(live.playbackSpeed, nanoTime: hostNanos)
                }
            }

            guard playing || mixer.hasTail, frameCount > 0 else {
                for index in 0..<buffers.count {
                    if let data = buffers[index].mData {
                        memset(data, 0, Int(buffers[index].mDataByteSize))
                    }
                }
                isSilence.pointee = true
                return noErr
            }

            mixer.musicVolume = live.musicVolume
            mixer.sfxVolume = live.sfxVolume
            mixer.sfxEnabled = live.sfxEnabled

            var produced = 0
            var firstMusicFrame: Int64 = 0
            var chunkIndex = 0
            while produced < Int(frameCount) {
                let chunk = min(chunkFrames, Int(frameCount) - produced)
                if playing {
                    let musicFrame = mixer.render(into: &renderState.mixScratch, frames: chunk)
                    if chunkIndex == 0 { firstMusicFrame = musicFrame }
                } else {
                    mixer.renderTail(into: &renderState.mixScratch, frames: chunk)
                }
                if buffers.count >= 2,
                   let left = buffers[0].mData?.assumingMemoryBound(to: Float.self),
                   let right = buffers[1].mData?.assumingMemoryBound(to: Float.self) {
                    let mix = renderState.mixScratch
                    for index in 0..<chunk {
                        left[produced + index] = mix[index * 2]
                        right[produced + index] = mix[index * 2 + 1]
                    }
                } else if buffers.count >= 1,
                          let interleaved = buffers[0].mData?.assumingMemoryBound(to: Float.self) {
                    let mix = renderState.mixScratch
                    for index in 0..<(chunk * 2) {
                        interleaved[produced * 2 + index] = mix[index]
                    }
                }
                produced += chunk
                chunkIndex += 1
            }

            isSilence.pointee = false
            guard playing else { return noErr }
            // Publish a (frame, host time) pair the way `AudioTrack.getTimestamp` does; the chart
            // clock extrapolates between polls.
            renderState.timestampCounter += 1
            if renderState.needsClockSeed || renderState.timestampCounter >= pollBuffers {
                renderState.needsClockSeed = false
                renderState.timestampCounter = 0
                control.mutate { state in
                    state.clock?.onTimestamp(frame: firstMusicFrame, nanoTime: hostNanos)
                }
            }
            return noErr
        }

        return ChartAudioGraph(engine: engine, format: format, sampleRate: sampleRate, renderBlock: renderBlock) {
            mixer.release()
            track.close()
        }
    }
}
