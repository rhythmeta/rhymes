import Foundation
import Observation
import Shared

/// Timing constants shared by the preview page and the streamed fullscreen view.
nonisolated enum ChuniChartPreviewTiming {
    /// Hold-to-boost speed multiplier on the stage (Android `BOOST_SPEED`).
    static let boostSpeed = 1.5
    /// How long the revealed fullscreen density timeline stays visible after the last interaction.
    static let timelineRevealMs = 2500
    /// Invariant HUD badge shown while the hold-to-boost speed is active; a game term, not copy.
    static let boostLabel = "1.5X"
}

/// Owns availability checking, the per-difficulty chart download, the decoded art and the audio
/// engine for one preview page.
///
/// The page stays on a plain progress ring until the selected chart has been fetched, parsed and
/// its shared art decoded; only then is `.ready` published so every control can render real data
/// together. Music may still be downloading/decoding behind the stage's loading overlay.
@MainActor
@Observable
final class ChuniChartPreviewViewModel {
    enum Failure: Equatable, Sendable {
        case noChart
        case loadFailed
    }

    enum State: Equatable, Sendable {
        case checking
        case ready
        case failure(Failure)
    }

    let source: PreviewSource
    let playerName: String
    let playerRating: Double
    let audioEngine = ChuniChartAudioEngine()
    let settingsStore: ChuniChartPreviewSettingsStore

    private(set) var state: State = .checking
    private(set) var options: [PreviewSheet] = []
    private(set) var selected: PreviewSheet?
    private(set) var chart: PreviewChart?
    private(set) var art: PreviewStageArt?
    var isOngeki: Bool { source.game == .ongeki }
    private var audioPath: String?
    var effectsOnly: Bool { isOngeki && audioPath == nil }
    private var normalRhythm: ChuniRhythmData?
    private var mirroredRhythm: ChuniRhythmData?
    var rhythm: ChuniRhythmData? { settings.mirror ? mirroredRhythm ?? normalRhythm : normalRhythm }
    var analysis: ChartAnalysis? { rhythm?.analysis }
    private(set) var controller: PreviewPlayback?

    /// Incremented whenever a different chart is fully ready, so the page can reset playback.
    private(set) var chartRevision = 0

    /// True from the moment a chart is published until its `prepare` call settles. This bridges the
    /// gap between publishing `.ready` and the engine moving to `.preparing`, so the page never
    /// starts playback against a stale track while the new one is being set up.
    private(set) var isPreparingAudio = false

    var settings: ChuniChartPreviewSettings { settingsStore.settings }

    /// True while the selected track is still downloading/decoding. A missing or failed track is
    /// not pending, so the chart can still play silently on the controller's wall clock.
    var audioPending: Bool {
        if isPreparingAudio { return true }
        guard chart != nil else { return false }
        switch audioEngine.state {
        case .idle, .preparing: return true
        case .ready, .failed: return false
        }
    }

    /// True once the music track failed to load/decode; the page then notes the silent fallback.
    var audioFailed: Bool {
        if case .failed = audioEngine.state { return true }
        return false
    }

    var downloadProgress: ChartDownloadProgress? { audioEngine.downloadProgress }

    private let jacketURL: URL?

    @ObservationIgnored private var jacketData: Data?
    @ObservationIgnored private var jacketLoaded = false
    @ObservationIgnored private var loadTask: Task<Void, Never>?
    @ObservationIgnored private var audioTask: Task<Void, Never>?
    @ObservationIgnored private var loadToken = UUID()

    init(source: PreviewSource) {
        self.source = source
        settingsStore = source.game == .ongeki ? .ongeki : .shared
        jacketURL = source.jacket
        playerName = source.player
        playerRating = source.rating
    }

    // MARK: - Loading

    /// Re-checks availability and loads the preview again. Used on first appearance and by the
    /// failure notice's retry button. ONGEKI starts with the sheet shown on the detail page.
    func load() {
        startLoad(selecting: nil)
    }

    /// Switches to another difficulty of the currently loaded song.
    func select(_ sheet: PreviewSheet) {
        guard state == .ready, selected?.id != sheet.id, options.contains(where: { $0.id == sheet.id }) else {
            return
        }
        startLoad(selecting: sheet)
    }

    private func startLoad(selecting sheet: PreviewSheet?) {
        loadTask?.cancel()
        let token = UUID()
        loadToken = token
        let reuseOptions = sheet != nil && !options.isEmpty
        state = .checking
        // The previous chart's sound must stop as soon as the page leaves `.ready`, matching the
        // Android content disposal; the new chart's audio is prepared once it has been parsed.
        controller?.stop()
        audioTask?.cancel()
        audioEngine.pause()
        audioEngine.stopSfx()
        loadTask = Task { [weak self] in
            await self?.performLoad(selecting: sheet, reuseOptions: reuseOptions, token: token)
        }
    }

    private func performLoad(selecting sheet: PreviewSheet?, reuseOptions: Bool, token: UUID) async {
        do {
            let available: [PreviewSheet]
            if reuseOptions {
                available = options
            } else {
                available = try await source.options().map { PreviewSheet(choice: $0) }
            }
            try Task.checkCancellation()
            guard token == loadToken else { return }

            let target: PreviewSheet?
            if let sheet {
                target = available.first { $0.id == sheet.id }
            } else {
                target = isOngeki ? available.first { $0.id == source.initial } ?? available.last : available.last
            }
            guard let target else {
                state = .failure(sheet == nil ? .noChart : .loadFailed)
                return
            }

            guard let preview = try await source.repository.load(choice: target.choice) as? PreviewData.Vorbis else { throw URLError(.cannotParseResponse) }
            try Task.checkCancellation()
            guard token == loadToken else { return }

            let loadedChart = preview.chart
            let loadedAnalysis = loadedChart.analysis(duration: Float(loadedChart.durationMs))
            let loadedArt = try await loadArt(preview)
            try Task.checkCancellation()
            guard token == loadToken else { return }

            publish(path: preview.track, options: available, selected: target, chart: loadedChart, analysis: loadedAnalysis, art: loadedArt)
        } catch is CancellationError {
            return
        } catch {
            guard token == loadToken, !Task.isCancelled else { return }
            state = .failure(.loadFailed)
        }
    }

    private func publish(
        path: String?,
        options: [PreviewSheet],
        selected: PreviewSheet,
        chart: PreviewChart,
        analysis: ChartAnalysis,
        art: PreviewStageArt
    ) {
        self.options = options
        self.selected = selected
        self.chart = chart
        normalRhythm = ChuniRhythmData(analysis, inputs: art.scene?.normal)
        mirroredRhythm = art.scene.map { ChuniRhythmData(analysis, inputs: $0.mirrored) }
        audioPath = path
        self.art = art

        controller?.stop()
        let playback = PreviewPlayback(durationMs: Double(chart.durationMs), engine: audioEngine)
        playback.applyPlaybackSpeed(settingsSpeed: Double(settings.rate), boost: 1)
        controller = playback

        prepareAudio(audioPath: path, chart: chart)

        chartRevision += 1
        state = .ready
    }

    // MARK: - Art

    private func loadArt(_ preview: PreviewData.Vorbis) async throws -> PreviewStageArt {
        if let art, !isOngeki { return art }
        if !jacketLoaded {
            jacketLoaded = true
            jacketData = await Self.fetchJacketData(from: jacketURL)
        }
        let data = jacketData
        if let og = preview as? PreviewData.Ongeki {
            let request = OngekiScene.Request(preview: og, art: art?.scene?.art, jacket: data)
            return .ongeki(try await Task.detached(priority: .userInitiated) {
                try OngekiScene(request)
            }.value)
        }
        return try await Task.detached(priority: .userInitiated) {
            PreviewStageArt.chuni(try ChuniChartArt.load(jacketData: data))
        }.value
    }

    private nonisolated static func fetchJacketData(from url: URL?) async -> Data? {
        guard let url else { return nil }
        if url.isFileURL { return try? Data(contentsOf: url) }
        var request = URLRequest(url: url)
        request.timeoutInterval = 10
        return try? await URLSession.shared.data(for: request).0
    }

    // MARK: - Audio

    func retryAudio() {
        guard state == .ready, audioFailed, !isPreparingAudio, let chart else { return }
        controller?.pause()
        prepareAudio(audioPath: audioPath, chart: chart)
    }

    /// Starts preparing the track for the newly published chart. `ChuniChartAudioEngine.prepare` is
    /// self-contained (it configures the chart's SFX timing and, for the same audio path, keeps the
    /// already decoded track); it returns false after moving the engine to `.failed`.
    private func prepareAudio(audioPath: String?, chart: PreviewChart) {
        audioTask?.cancel()
        audioEngine.pause()
        audioEngine.stopSfx()
        isPreparingAudio = true
        let token = loadToken
        let durationMs = Double(chart.durationMs)
        audioTask = Task { [weak self] in
            guard let self else { return }
            let ready = await audioEngine.prepare(source: source, audioPath: audioPath,
                sounds: art?.scene?.stage.sounds ?? chart.sounds, durationMs: durationMs)
            guard !Task.isCancelled, token == loadToken else { return }
            if ready, let controller, controller.positionMs > 0 {
                controller.seek(to: controller.positionMs)
            }
            self.audioTask = nil
            self.isPreparingAudio = false
        }
    }

    // MARK: - Settings

    /// Persists a new settings snapshot. The page observes `settings` and applies the volumes and
    /// playback speed to the engine/controller.
    func updateSettings(_ next: ChuniChartPreviewSettings) {
        settingsStore.update { $0 = next }
    }

    // MARK: - Lifecycle

    /// Stops playback, cancels in-flight work and releases the audio engine. Called when the page
    /// is dismissed for good (never for the in-place fullscreen presentation).
    func release() {
        loadTask?.cancel()
        loadTask = nil
        audioTask?.cancel()
        audioTask = nil
        loadToken = UUID()
        isPreparingAudio = false
        controller?.stop()
        audioEngine.pause()
        audioEngine.stopSfx()
        audioEngine.release()
    }
}
