import CoreGraphics
import Foundation
import Shared

// Owned exclusively by ScanRecognizer. The catalog already resolves server-specific levels.
nonisolated final class MaiScanMatcher {
    final class Song {
        let raw: CatalogSong
        let title: String
        let songIdentifier: String
        let aliases: [String]
        lazy var normalizedTitle = MaiScanMatcher.normalizedSongMatchTitle(title)
        lazy var normalizedAliases = Set(aliases.map(MaiScanMatcher.normalizedSongMatchTitle))
        // The legacy importer leaves this optional SwiftData field unset for bundled songs.
        let searchKeywords: String? = nil
        private(set) var sheets: [Sheet] = []

        init(_ raw: CatalogSong, aliases: [String]) {
            self.raw = raw
            title = raw.title
            songIdentifier = raw.id
            self.aliases = aliases
            sheets = raw.charts.map { Sheet($0, song: self) }
        }
    }

    struct Sheet {
        let raw: CatalogChart
        weak var song: Song?
        let type: String
        let difficulty: String
        let total: Int?
        let ratingLevel: Double?
        let level: String

        init(_ raw: CatalogChart, song: Song) {
            self.raw = raw
            self.song = song
            type = raw.type
            difficulty = raw.difficulty
            total = raw.notes?.total?.intValue
            ratingLevel = raw.constant?.doubleValue
            level = raw.levelLabel ?? ""
        }
    }

    let songs: [Song]
    private var recognizedSong: Song?
    private var lockedSheet: Sheet?
    private var pendingSheet: Sheet?
    private var pendingCount = 0
    private var recognizedRate: Double?
    private var recognizedDxScore: Int?
    private var recognizedFC: String?
    private var recognizedFS: String?
    private var debugBoxes: [RecognizedBox] = []
    private var recognizedClass: MaimaiImageType = .unknown
    private var lastSeenDate = Date()
    private var recognitionBuffer: [String: Int] = [:]

    private var rateBuffer: [Double] = []
    private var dxScoreBuffer: [Int] = []
    private let stabilizationThreshold = 3

    init(profile: Profile, catalog: InstalledCatalog, community: IosAliasIndex?) {
        songs = (catalog.songs[profile.server] ?? []).map { song in
            let names = IosMaiScanCatalog.shared.aliases(catalog: catalog, song: song, community: community)
            return Song(song, aliases: names)
        }
    }

    func choose(_ recognition: MLChooseResult, photo: Bool) {
        if photo {
            var matchedSongs: [Song] = []
            var seenIds = Set<String>()
            var allCandidates = recognition.titleCandidates
            if let exactTitle = recognition.title { allCandidates.insert(exactTitle, at: 0) }

            for candidate in allCandidates {
                let matches = songs.filter { song in
                    let standardSheets = song.sheets.filter { $0.type.lowercased() != "utage" }
                    if standardSheets.isEmpty { return false }
                    return song.title.localizedCaseInsensitiveContains(candidate) ||
                        candidate.localizedCaseInsensitiveContains(song.title) ||
                        (song.searchKeywords?.localizedCaseInsensitiveContains(candidate) ?? false) ||
                        song.aliases.contains(where: { $0.localizedCaseInsensitiveContains(candidate) })
                }
                for song in matches where !seenIds.contains(song.songIdentifier) {
                    matchedSongs.append(song)
                    seenIds.insert(song.songIdentifier)
                }
            }

            if let targetCandidate = allCandidates.first {
                matchedSongs.sort { firstSong, secondSong in
                    let aExact = firstSong.title.localizedCaseInsensitiveCompare(targetCandidate) == .orderedSame
                    let bExact = secondSong.title.localizedCaseInsensitiveCompare(targetCandidate) == .orderedSame
                    if aExact != bExact { return aExact }
                    let aAlias = firstSong.aliases.contains {
                        $0.localizedCaseInsensitiveCompare(targetCandidate) == .orderedSame
                    }
                    let bAlias = secondSong.aliases.contains {
                        $0.localizedCaseInsensitiveCompare(targetCandidate) == .orderedSame
                    }
                    if aAlias != bAlias { return aAlias }
                    let aDist = levenshteinDistance(firstSong.title, targetCandidate)
                    let bDist = levenshteinDistance(secondSong.title, targetCandidate)
                    if aDist != bDist { return aDist < bDist }
                    return firstSong.title.count < secondSong.title.count
                }
            }
            if let firstMatch = matchedSongs.first {
                self.recognizedSong = firstMatch
                self.recognizedClass = .choose
                self.debugBoxes = recognition.boxes
                self.lastSeenDate = Date()
            }
        } else {
            var frameMatches: [String] = []
            var allCandidates = recognition.titleCandidates
            if let exactTitle = recognition.title { allCandidates.insert(exactTitle, at: 0) }
            for candidate in allCandidates {
                let cleaned = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
                guard cleaned.count >= 2 else { continue }
                var foundFast = false
                for song in songs {
                    if song.title.localizedCaseInsensitiveContains(cleaned)
                        || cleaned.localizedCaseInsensitiveContains(song.title) {
                        frameMatches.append(song.songIdentifier)
                        foundFast = true
                        if frameMatches.count > 3 { break }
                    }
                }
                if !foundFast && cleaned.count > 4 {
                    for song in songs where fuzzyMatch(cleaned, song.title) {
                        frameMatches.append(song.songIdentifier)
                        if frameMatches.count > 3 { break }
                    }
                }
                if !frameMatches.isEmpty { break }
            }
            var chooseResult = MLScoreResult()
            chooseResult.boxes = recognition.boxes
            stabilize(
                songIds: frameMatches,
                recognition: chooseResult,
                imageClass: .choose
            )
        }
    }

    func score(_ recognition: MLScoreResult, photo: Bool) {
        let candidates = photo ? matchSongsWithFilters(recognition) :
            matchSongsForCameraFrame(recognition).compactMap { id in songs.first { $0.songIdentifier == id } }
        var sheets: [String: Sheet] = [:]
        var ids: [String] = []
        for song in candidates {
            let sheet = resolvedScoreSheet(for: song, scan: recognition, previous: lockedSheet)
            guard sheet != nil || (recognition.difficulty?.isEmpty != false && (recognition.maxDxScore ?? 0) <= 0)
                else { continue }
            if photo {
                recognizedSong = song
                lockedSheet = sheet
                recognizedClass = .score
                recognizedRate = recognition.rate
                recognizedDxScore = recognition.dxScore
                recognizedFC = recognition.comboStatus
                recognizedFS = recognition.syncStatus
                debugBoxes = recognition.boxes
                return
            }
            sheets[song.songIdentifier] = sheet
            ids.append(song.songIdentifier)
        }
        if !photo {
            stabilize(songIds: ids, recognition: recognition, imageClass: .score, sheets: sheets)
        }
    }

    func miss() {
        stabilize(songIds: [], recognition: MLScoreResult(), imageClass: .unknown)
    }

    func result(boxes: inout [RecognizedBox]) -> IosScanReading? {
        boxes = debugBoxes.map { box in
            RecognizedBox(label: box.label, confidence: box.confidence, rect: CGRect(x: box.rect.minX, y: 1 - box.rect.maxY,
                width: box.rect.width, height: box.rect.height))
        }
        guard let song = recognizedSong else { return nil }
        let score = recognizedClass == .score
        return IosScanReading(song: song.raw, chart: score ? lockedSheet?.raw : nil,
            value: score ? recognizedRate.map { KotlinDouble(double: $0) } : nil,
            dx: score ? recognizedDxScore.flatMap(Int32.init(exactly:)).map { KotlinInt(int: $0) } : nil,
            combo: score ? recognizedFC : nil, sync: score ? recognizedFS : nil, clear: nil, isScore: score)
    }

    private func clearScore() {
        recognizedRate = nil
        recognizedDxScore = nil
        recognizedFC = nil
        recognizedFS = nil
        rateBuffer.removeAll()
        dxScoreBuffer.removeAll()
        pendingSheet = nil
        pendingCount = 0
    }

    private func stabilize(
        songIds: [String],
        recognition: MLScoreResult,
        imageClass: MaimaiImageType,
        sheets: [String: Sheet] = [:]
    ) {
        debugBoxes = recognition.boxes
        for songId in recognitionBuffer.keys {
            recognitionBuffer[songId, default: 0] -= 1
            if recognitionBuffer[songId, default: 0] <= 0 {
                recognitionBuffer.removeValue(forKey: songId)
            }
        }
        for songId in songIds {
            recognitionBuffer[songId, default: 0] += 6
            if recognitionBuffer[songId, default: 0] > 18 {
                recognitionBuffer[songId] = 18
            }
        }
        guard let top = recognitionBuffer.max(by: { $0.value < $1.value }), top.value > 15,
              songIds.contains(top.key), let song = songs.first(where: { $0.songIdentifier == top.key }) else {
            pendingSheet = nil
            pendingCount = 0
            if recognizedSong != nil && Date().timeIntervalSince(lastSeenDate) > 4 { resetScanner() }
            return
        }
        lastSeenDate = Date()
        let sheet = sheets[top.key]
        let sameTarget = recognizedSong === song && recognizedClass == imageClass
        if sameTarget, lockedSheet != nil, sheet == nil {
            pendingSheet = nil
            pendingCount = 0
            return
        }
        if sameTarget, let lockedSheet, let sheet, lockedSheet.raw !== sheet.raw {
            // A single bad badge read must not replace the locked chart or its score.
            pendingCount = pendingSheet?.raw === sheet.raw ? pendingCount + 1 : 1
            pendingSheet = sheet
            guard pendingCount >= stabilizationThreshold else { return }
        }
        pendingSheet = nil
        pendingCount = 0
        if !sameTarget || (sheet != nil && sheet?.raw !== lockedSheet?.raw) {
            clearScore()
            lockedSheet = sheet
        }
        recognizedSong = song
        recognizedClass = imageClass
        if imageClass == .score {
            if let rate = recognition.rate {
                rateBuffer.append(rate)
                if rateBuffer.count > 5 { rateBuffer.removeFirst() }
                let counts = rateBuffer.reduce(into: [:]) { $0[$1, default: 0] += 1 }
                if let (best, count) = counts.max(by: { $0.value < $1.value }),
                   count >= stabilizationThreshold {
                    recognizedRate = best
                } else if rateBuffer.count < stabilizationThreshold {
                    recognizedRate = rateBuffer.last
                }
            }
            if let dxScore = recognition.dxScore {
                dxScoreBuffer.append(dxScore)
                if dxScoreBuffer.count > 5 { dxScoreBuffer.removeFirst() }
                let counts = dxScoreBuffer.reduce(into: [:]) { $0[$1, default: 0] += 1 }
                if let (best, count) = counts.max(by: { $0.value < $1.value }),
                   count >= stabilizationThreshold {
                    recognizedDxScore = best
                } else if dxScoreBuffer.count < stabilizationThreshold {
                    recognizedDxScore = dxScoreBuffer.last
                }
            }
            if let comboStatus = recognition.comboStatus { recognizedFC = comboStatus }
            if let syncStatus = recognition.syncStatus { recognizedFS = syncStatus }
        }
    }

    private func resetScanner() {
        clearScore()
        recognizedSong = nil
        lockedSheet = nil
        recognizedClass = .unknown
        recognitionBuffer.removeAll()
        debugBoxes.removeAll()
    }
}
