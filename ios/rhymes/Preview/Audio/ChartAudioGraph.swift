import AVFoundation
import Foundation

/// Each preview owns its graph and releases its own mixer and track on teardown.
nonisolated final class ChartAudioGraph: @unchecked Sendable {
    static let chunkFrames = 1_024
    let sampleRate: Int
    private let engine: AVAudioEngine
    private let sourceNode: AVAudioSourceNode
    private let releaseAudio: () -> Void

    init(engine: AVAudioEngine, format: AVAudioFormat, sampleRate: Int,
         renderBlock: @escaping AVAudioSourceNodeRenderBlock, releaseAudio: @escaping () -> Void) {
        self.engine = engine
        self.sampleRate = sampleRate
        self.releaseAudio = releaseAudio
        sourceNode = AVAudioSourceNode(format: format, renderBlock: renderBlock)
        engine.attach(sourceNode)
        engine.connect(sourceNode, to: engine.mainMixerNode, format: format)
        engine.prepare()
    }

    func start() throws {
        guard !engine.isRunning else { return }
        try engine.start()
    }

    func pause() {
        if engine.isRunning { engine.pause() }
    }

    func teardown() {
        if engine.isRunning { engine.pause() }
        engine.stop()
        engine.disconnectNodeOutput(sourceNode)
        engine.detach(sourceNode)
        releaseAudio()
    }
}

nonisolated final class ChartAudioSession: @unchecked Sendable {
    private struct SessionState {
        var isActivated = false
        var category: AVAudioSession.Category = .soloAmbient
        var mode: AVAudioSession.Mode = .default
        var options: AVAudioSession.CategoryOptions = []
    }

    private let sessionLock = NSLock()
    private var session = SessionState()

    func activateIfNeeded(onFailure: (String) -> Void = { _ in }) {
        sessionLock.lock()
        let alreadyActive = session.isActivated
        sessionLock.unlock()
        guard !alreadyActive else { return }
        let shared = AVAudioSession.sharedInstance()
        sessionLock.lock()
        session.category = shared.category
        session.mode = shared.mode
        session.options = shared.categoryOptions
        sessionLock.unlock()
        do {
            try shared.setCategory(.playback, mode: .default, options: [])
            try shared.setActive(true)
            sessionLock.lock()
            session.isActivated = true
            sessionLock.unlock()
        } catch {
            // Keep the app's previous session configuration when activation fails; otherwise every
            // later preview would inherit a half-applied category.
            sessionLock.lock()
            let previous = session
            sessionLock.unlock()
            try? shared.setCategory(previous.category, mode: previous.mode, options: previous.options)
            onFailure("Unable to activate the audio session: \(error.localizedDescription)")
        }
    }

    func deactivate() {
        sessionLock.lock()
        let active = session.isActivated
        let previous = session
        session.isActivated = false
        sessionLock.unlock()
        guard active else { return }
        let shared = AVAudioSession.sharedInstance()
        try? shared.setActive(false, options: .notifyOthersOnDeactivation)
        try? shared.setCategory(previous.category, mode: previous.mode, options: previous.options)
    }
}

/// The callback owns the mixer. Each game supplies its frame mapping, mix levels and pause behavior.
nonisolated protocol ChartOutputMixer: AnyObject, Sendable {
    associatedtype Event: Sendable
    func setMusicSource(_ track: ChartPcmTrack?)
    func setEvents(_ events: [Event])
    func applyVolumes(_ live: ChartAudioControl<Event>.Snapshot)
    func setSpeed(_ value: Double)
    func restoreAtCurrentFrame()
    func pause()
    func seekToFrame(_ frame: Int64)
    func sourceFrame(for frame: Int64, trackRate: Int, outputRate: Int) -> Int64
    var hasTail: Bool { get }
    func render(into out: inout [Float], frames: Int, playing: Bool) -> Int64
    func release()
}

nonisolated extension ChartAudioControl {

    func makeGraph<M: ChartOutputMixer>(track: ChartPcmTrack?, mixer: M, sampleRate: Int) -> ChartAudioGraph?
        where M.Event == Event {
        guard let format = AVAudioFormat(standardFormatWithSampleRate: Double(sampleRate), channels: 2) else {
            return nil
        }
        let chunkFrames = ChartAudioGraph.chunkFrames
        mixer.setMusicSource(track)
        let live = snapshot
        mixer.applyVolumes(live)
        mixer.setSpeed(Double(live.playbackSpeed))
        let renderState = ChartRenderThreadState(maxOutputFrames: chunkFrames)
        let engine = AVAudioEngine()
        // Capture only the control block, never the renderer that owns the graph.
        let renderBlock: AVAudioSourceNodeRenderBlock = { isSilence, timestamp, frameCount, audioBufferList in
            let buffers = UnsafeMutableAudioBufferListPointer(audioBufferList)
            let hostNanos = ChartAudioHostTime.nanos(from: timestamp.pointee)
            let live = self.beginBuffer()
            var playing = live.mixPlaying
            for command in live.commands {
                switch command {
                case .play:
                    playing = true
                    renderState.needsClockSeed = true
                    mixer.restoreAtCurrentFrame()
                    self.mutate { state in
                        state.mixPlaying = true
                        state.clock?.setPlaying(true, nanoTime: hostNanos)
                    }
                case .pause:
                    playing = false
                    mixer.pause()
                    self.mutate { state in
                        state.mixPlaying = false
                        state.clock?.setPlaying(false, nanoTime: hostNanos)
                    }
                case let .seek(frame, playAfterSeek, token):
                    mixer.seekToFrame(frame)
                    // If the seek lands outside what the background decoder has produced, restart
                    // the decoder there instead of leaving the music silent until it catches up.
                    if let track, !track.isComplete {
                        let sourceFrame = mixer.sourceFrame(for: frame, trackRate: track.sampleRate, outputRate: sampleRate)
                        if sourceFrame >= track.decodedFrames || sourceFrame < track.baseFrame {
                            track.requestSeek(frame: sourceFrame)
                        }
                    }
                    renderState.needsClockSeed = true
                    playing = playAfterSeek || playing
                    self.mutate { state in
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
                self.mutate { state in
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

            mixer.applyVolumes(live)

            var produced = 0
            var firstMusicFrame: Int64 = 0
            while produced < Int(frameCount) {
                let chunk = min(chunkFrames, Int(frameCount) - produced)
                let musicFrame = mixer.render(into: &renderState.mixScratch, frames: chunk, playing: playing)
                if produced == 0 { firstMusicFrame = musicFrame }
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
            }

            isSilence.pointee = false
            guard playing else { return noErr }
            // Publish a (frame, host time) pair the way `AudioTrack.getTimestamp` does; the chart
            // clock extrapolates between polls.
            renderState.timestampCounter += 1
            if renderState.needsClockSeed || renderState.timestampCounter >= 4 {
                renderState.needsClockSeed = false
                renderState.timestampCounter = 0
                self.mutate { state in
                    state.clock?.onTimestamp(frame: firstMusicFrame, nanoTime: hostNanos)
                }
            }
            return noErr
        }

        return ChartAudioGraph(engine: engine, format: format, sampleRate: sampleRate, renderBlock: renderBlock) {
            mixer.release()
            track?.close()
        }
    }
}
