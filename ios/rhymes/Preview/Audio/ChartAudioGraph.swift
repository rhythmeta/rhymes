import AVFoundation
import Foundation

/// Each preview owns its graph and releases its own mixer and track on teardown.
nonisolated final class ChartAudioGraph: @unchecked Sendable {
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
