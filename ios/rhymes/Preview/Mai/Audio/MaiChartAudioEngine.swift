import Foundation
import Observation

/// PCM music + SFX engine for the chart preview.
///
/// One `AVAudioEngine` source node carries the whole mix: the decoded music stream and every SFX
/// voice are rendered by `MaiChartMixer` on the audio thread, so both paths share the same output
/// latency and SFX start on the exact sample frame of their event. The chart clock is derived from
/// the frames the mixer has produced, which makes the visible chart follow the audible mix.
///
/// The UI thread only publishes commands (play/pause/seek/settings) and reads `chartPositionMs`; it
/// never touches voices or buffers.
@MainActor
@Observable
final class MaiChartAudioEngine {
    private(set) var state: ChartAudioState = .idle
    private(set) var isReady = false

    /// Current chart position in milliseconds.
    var chartPositionMs: Double { renderer.chartPositionMs }

    /// Mixer implementation, owned by the audio layer.
    private let renderer = MaiChartAudioRenderer()

    /// Prepares a previously downloaded MP3 and starts the mix once its first frames are decoded.
    /// Returns false when the track cannot be played at all; the chart then runs silently.
    @discardableResult
    func prepare(fileURL: URL, key: String) async -> Bool {
        state = .preparing
        let ready = await renderer.prepare(fileURL: fileURL, key: key)
        isReady = ready
        state = ready ? .ready(durationMs: renderer.durationMs) : .failed("Unable to decode the chart track")
        return ready
    }

    /// Publishes the frame-addressed event timeline to the mixer. Safe before the track is ready;
    /// the configuration is kept for the moment it becomes ready.
    func applyConfiguration(events: [MaiChartAudioEvent], leadInMs: Double, durationMs: Double,
                            musicOffsetMs: Int, sfxOffsetMs: Int) {
        renderer.configure(events: events, leadInMs: leadInMs, durationMs: durationMs,
                           musicOffsetMs: musicOffsetMs, sfxOffsetMs: sfxOffsetMs)
    }

    func play() {
        renderer.play()
    }

    func pause() {
        renderer.pause()
    }

    func stopSfx() {
        renderer.stopSfx()
    }

    /// Seeks to a chart position; the engine applies the lead-in/offset mapping itself.
    func seek(toChartTimeMs chartTimeMs: Double, playAfterSeek: Bool) {
        renderer.seek(toChartTimeMs: chartTimeMs, playAfterSeek: playAfterSeek)
    }

    func setPlaybackSpeed(_ speed: Float) {
        renderer.setPlaybackSpeed(speed)
    }

    func setMusicVolume(_ volume: Float) {
        renderer.setMusicVolume(volume)
    }

    func setAnswerVolume(_ volume: Float) {
        renderer.setAnswerVolume(volume)
    }

    func setJudgeVolume(_ volume: Float) {
        renderer.setJudgeVolume(volume)
    }

    func setSfxEnabled(_ enabled: Bool) {
        renderer.setSfxEnabled(enabled)
    }

    func setMusicOffsetMs(_ offset: Int) {
        renderer.setMusicOffsetMs(offset)
    }

    func setSfxOffsetMs(_ offset: Int) {
        renderer.setSfxOffsetMs(offset)
    }

    /// Tears the audio graph down; called when the preview page goes away.
    func release() {
        renderer.release()
        state = .idle
        isReady = false
    }
}
