import Shared
// The preview page owns the stage, transport and panel composition; splitting it further would
// scatter the shared @State that drives them.
import SwiftUI
import Observation

/// Loads every previewable chart of a song. The published maidata does not always contain all
/// difficulties, so only slots actually present in the asset become selectable.
@MainActor
@Observable
final class MaiChartPreviewViewModel {
    enum State: Equatable {
        case loading
        case ready
        case failed(String)
    }

    let source: PreviewSource

    private(set) var state: State = .loading
    /// Incremented whenever the parsed chart changes, so the page can rebuild its scene graph.
    private(set) var chartRevision = 0
    private(set) var options: [PreviewSheet] = []
    private(set) var selectedKey: String = ""
    private(set) var chart: MaiChart?
    private var maidata = ""
    private var selectionTask: Task<Void, Never>?
    private(set) var hasAudioAsset = false
    private(set) var downloadProgress: MaiTrackDownloadProgress?
    private(set) var coverImage: MaiChartImage?
    private(set) var sensorImage: MaiChartImage? = MaiChartImageLoader.sensorImage()

    let audioEngine = MaiChartAudioEngine()
    let settingsStore: MaiChartPreviewSettingsStore
    var settings: MaiChartPreviewSettings { settingsStore.settings }

    /// Audio asset shared by every chart type of this song (DX and STD use the same track).
    private var songAudioAsset: MaiAudioAsset?
    private var preparedAudioKey: String?
    private var audioPrepareTask: Task<Void, Never>?

    init(source: PreviewSource) {
        self.source = source
        settingsStore = .shared
    }

    var selectedOption: PreviewSheet? {
        options.first { $0.id == selectedKey } ?? options.first
    }

    /// True when this song has a shared audio track.
    var audioPending: Bool {
        guard hasAudioAsset else { return false }
        switch audioEngine.state {
        case .idle, .preparing: return true
        case .ready, .failed: return false
        }
    }

    // MARK: - Loading

    func load() async {
        state = .loading
        do {
            options = try await source.options().map { PreviewSheet(choice: $0) }
            guard let target = options.last else {
                state = .failed(String(localized: "chart.preview.error.noChart"))
                return
            }
            try Task.checkCancellation()
            await show(target)
        } catch {
            if !Task.isCancelled { state = .failed(error.localizedDescription) }
        }
    }

    func select(_ sheet: PreviewSheet) {
        guard selectedKey != sheet.id else { return }
        selectionTask?.cancel()
        selectionTask = Task { await show(sheet) }
    }

    private func show(_ sheet: PreviewSheet) async {
        audioEngine.pause()
        state = .loading
        do {
            guard let data = try await source.repository.load(choice: sheet.choice) as? PreviewData.Mai else {
                throw URLError(.cannotParseResponse)
            }
            try Task.checkCancellation()
            chart = try MaiChart(shared: data.chart)
            maidata = data.maidata
            selectedKey = sheet.id
            songAudioAsset = data.asset.map {
                MaiAudioAsset(path: $0.path, size: $0.size, sha256: $0.sha256)
            }
            hasAudioAsset = songAudioAsset != nil
            refreshCover()
            prepareAudio()
            chartRevision += 1
            state = .ready
        } catch {
            if !Task.isCancelled { state = .failed(error.localizedDescription) }
        }
    }

    // MARK: - Audio

    private func prepareAudio() {
        guard let audio = songAudioAsset else {
            audioPrepareTask?.cancel()
            audioPrepareTask = nil
            preparedAudioKey = nil
            audioEngine.release()
            return
        }
        let key = "\(audio.sha256.lowercased()):\(audio.size)"
        if preparedAudioKey == key && audioEngine.isReady { return }
        preparedAudioKey = key
        // A superseded download/decode must not keep preparing a track that is no longer selected.
        audioPrepareTask?.cancel()
        audioEngine.pause()
        audioEngine.stopSfx()
        audioPrepareTask = Task { [weak self] in
            guard let self else { return }
            do {
                let file = try await MaiChartTrackCache.shared.trackFile(for: audio) { [weak self] progress in
                    Task { @MainActor [weak self] in
                        self?.downloadProgress = progress
                    }
                }
                self.downloadProgress = nil
                guard !Task.isCancelled else { return }
                let prepared = await self.audioEngine.prepare(fileURL: file, key: key)
                if !prepared {
                    self.preparedAudioKey = nil
                }
                self.refreshCover()
            } catch is CancellationError {
                self.downloadProgress = nil
            } catch {
                self.downloadProgress = nil
                self.preparedAudioKey = nil
                self.hasAudioAsset = false
                self.audioEngine.release()
            }
        }
    }

    /// Community MP3s carry a sharper cover than the catalog image; prefer it when present.
    private func refreshCover() {
        let embedded = cachedAudioURL().flatMap { url -> MaiChartImage? in
            guard let data = MaiMp3CoverArt.read(fileURL: url) else { return nil }
            return MaiChartImageLoader.image(from: data)
        }
        if let embedded {
            coverImage = embedded
            return
        }
        if let url = source.jacket, url.isFileURL {
            coverImage = MaiChartImageLoader.image(contentsOf: url)
        }
    }

    private func cachedAudioURL() -> URL? {
        guard let audio = songAudioAsset else { return nil }
        return MaiChartTrackCache.shared.cachedFile(for: audio)
    }

    // MARK: - Settings

    func updateSettings(_ transform: (inout MaiChartPreviewSettings) -> Void) {
        settingsStore.update(transform)
        applyStoredAudioSettings()
    }

    /// Pushes every persisted audio-related setting into the engine.
    ///
    /// The engine starts from its own defaults (100 % volumes, no offsets), so entering the page must
    /// re-apply the stored values — otherwise the first play only honours the settings once the user
    /// touches one of the controls.
    func applyStoredAudioSettings() {
        let settings = settingsStore.settings
        audioEngine.setMusicVolume(settings.musicVolume)
        audioEngine.setAnswerVolume(settings.answerVolume)
        audioEngine.setJudgeVolume(settings.judgeVolume)
        audioEngine.setMusicOffsetMs(settings.musicOffsetMs)
        audioEngine.setSfxOffsetMs(settings.sfxOffsetMs)
        audioEngine.setPlaybackSpeed(Float(settings.playbackSpeed))
        if chart != nil, sceneDurationMs > 0 {
            configureEngineAudio(durationMs: sceneDurationMs)
        }
    }

    /// Publishes the frame-addressed SFX timeline to the mixer. Safe before the track is ready.
    func configureEngineAudio(durationMs: Double? = nil) {
        guard let chart else { return }
        audioEngine.applyConfiguration(
            events: MaiChartAudioEvents.prepare(chart.notes),
            leadInMs: chart.leadInMs,
            durationMs: durationMs ?? sceneDurationMs,
            musicOffsetMs: settings.musicOffsetMs,
            sfxOffsetMs: settings.sfxOffsetMs
        )
    }

    private(set) var sceneDurationMs: Double = 0

    func updateSceneDuration(_ durationMs: Double) {
        guard durationMs != sceneDurationMs else { return }
        sceneDurationMs = durationMs
        configureEngineAudio(durationMs: durationMs)
    }

    func release() {
        selectionTask?.cancel()
        selectionTask = nil
        audioPrepareTask?.cancel()
        audioPrepareTask = nil
        audioEngine.release()
    }

    // MARK: - Export

    /// Builds a zip package with `maidata.txt`, `track.mp3` and `bg.png` for sharing.
    func exportChartZip(_ format: MaiPackage) async throws -> URL {
        guard let option = selectedOption, chart != nil else {
            throw MaiChartAssetDownloadError(message: String(localized: "chart.preview.error.noChart"))
        }
        let maidata = self.maidata
        let difficulty = option.id
        var audioURL: URL?
        if let audio = songAudioAsset {
            audioURL = try await MaiChartTrackCache.shared.trackFile(for: audio) { _ in }
        }
        return try await MaiChartZipExporter.export(
            maidata: maidata, title: source.song.title, difficulty: difficulty,
            audioURL: audioURL, jacket: source.jacket, format: format
        )
    }
}
