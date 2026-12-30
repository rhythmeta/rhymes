import Foundation

nonisolated extension MaiScanMatcher {
    /// Common OCR misrecognition patterns for Japanese game titles
    private static let ocrSubstitutions: [Character: [Character]] = [
        "O": ["0", "D", "Q"],
        "0": ["O", "D"],
        "D": ["O", "0"],
        "I": ["1", "l", "L"],
        "1": ["I", "l"],
        "l": ["I", "1"],
        "L": ["I", "1"],
        "S": ["5", "Z"],
        "5": ["S"],
        "Z": ["S", "2"],
        "2": ["Z"],
        "B": ["8"],
        "8": ["B"],
        "G": ["6", "C"],
        "6": ["G"],
        "C": ["G"],
        "Q": ["O", "0"],
        "職": ["蔵", "藏", "概"],
        "蔵": ["職", "藏"],
        "藏": ["職", "蔵"],
        "黒": ["黑"],
        "黑": ["黒"],
        "響": ["郷"],
        "郷": ["響"],
        "桜": ["櫻"],
        "櫻": ["桜"],
        "竜": ["龍"],
        "龍": ["竜"],
        "斬": ["斷"],
        "國": ["国"],
        "国": ["國"],
        "円": ["圓"],
        "圓": ["円"],
        "劇": ["劇"],
        "鍵": ["鍵"],
        "変": ["變"],
        "變": ["変"],
        "戦": ["戰"],
        "戰": ["戦"],
        "関": ["關"],
        "關": ["関"],
        "広": ["廣"],
        "廣": ["広"],
        "駅": ["驛"],
        "驛": ["駅"],
        "帯": ["帶"],
        "帶": ["帯"],
        "極": ["极"],
        "极": ["極"],
        "転": ["轉"],
        "轉": ["転"],
        "検": ["檢"],
        "檢": ["検"],
        "権": ["權"],
        "權": ["権"],
        "譲": ["讓"],
        "讓": ["譲"],
        "説": ["說"],
        "說": ["説"],
        "読": ["讀"],
        "讀": ["読"],
        "弾": ["彈"],
        "彈": ["弾"],
        "個": ["箇"],
        "箇": ["個"],
        "号": ["號"],
        "號": ["号"],
        "声": ["聲"],
        "聲": ["声"],
        "栄": ["榮"],
        "榮": ["栄"],
        "営": ["營"],
        "營": ["営"],
        "様": ["樣"],
        "樣": ["様"],
        "測": ["測"],
        "画": ["畫"],
        "畫": ["画"]
    ]

    private func generateOCRVariants(_ text: String, maxVariants: Int = 8) -> [String] {
        var variants = [text]
        var queue = [text]
        var seen = Set<String>([text])

        while !queue.isEmpty && variants.count < maxVariants {
            let current = queue.removeFirst()

            for (original, replacements) in Self.ocrSubstitutions {
                if current.contains(original) {
                    for replacement in replacements {
                        let variant = current.replacingOccurrences(of: String(original), with: String(replacement))
                        if !seen.contains(variant) {
                            seen.insert(variant)
                            variants.append(variant)
                            queue.append(variant)
                        }
                    }
                }

                for replacement in replacements where current.contains(replacement) {
                    let variant = current.replacingOccurrences(of: String(replacement), with: String(original))
                    if !seen.contains(variant) {
                        seen.insert(variant)
                        variants.append(variant)
                        queue.append(variant)
                    }
                }
            }
        }

        return variants
    }

    private static func stripUtagePrefix(_ title: String) -> String {
        var result = title

        if let range = result.range(of: "^【[^】]+】\\s*", options: .regularExpression) {
            result.removeSubrange(range)
        }

        if let range = result.range(of: "^\\[[^\\]]+\\]\\s*", options: .regularExpression) {
            result.removeSubrange(range)
        }

        if let range = result.range(of: "^［[^］]+］\\s*", options: .regularExpression) {
            result.removeSubrange(range)
        }

        return result
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .folding(options: [.widthInsensitive], locale: Locale(identifier: "en_US_POSIX"))
    }

    private func extractUtagePrefixKanji(from text: String?) -> String? {
        guard let text else { return nil }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)

        if let range = trimmed.range(of: #"^【([^】]+)】"#, options: .regularExpression) {
            return String(trimmed[range]).dropFirst().dropLast().trimmingCharacters(in: .whitespacesAndNewlines)
        }

        if let range = trimmed.range(of: #"^\[([^\]]+)\]"#, options: .regularExpression) {
            return String(trimmed[range]).dropFirst().dropLast().trimmingCharacters(in: .whitespacesAndNewlines)
        }

        if let range = trimmed.range(of: #"^［([^］]+)］"#, options: .regularExpression) {
            return String(trimmed[range]).dropFirst().dropLast().trimmingCharacters(in: .whitespacesAndNewlines)
        }

        return nil
    }

    private func songHasExplicitUtagePrefix(_ song: Song, kanji: String?) -> Bool {
        for text in [song.title, song.songIdentifier] {
            if let detected = extractUtagePrefixKanji(from: text) {
                if let kanji, !kanji.isEmpty {
                    if detected == kanji { return true }
                } else {
                    return true
                }
            }
        }

        return false
    }

    static func normalizedSongMatchTitle(_ title: String) -> String {
        stripUtagePrefix(title)
            .folding(
                options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive],
                locale: Locale(identifier: "en_US_POSIX")
            )
            .replacingOccurrences(of: "\u{3000}", with: " ")
            .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
    }

    private func matchUtageSheet(for song: Song, kanji: String?, maxDxScore: Int?, dxScore: Int?) -> Sheet? {
        let utageSheets = song.sheets.filter {
            $0.type.lowercased() == "utage" &&
                ScannerNoteCountValidator.isCompatible(maxDxScore: maxDxScore, sheetTotal: $0.total)
        }

        guard !utageSheets.isEmpty else { return nil }

        if let kanji = kanji, !kanji.isEmpty {
            let kanjiMatches = utageSheets.filter { sheet in
                let diff = sheet.difficulty
                return diff.contains(kanji)
            }

            if kanjiMatches.count == 1 {
                return kanjiMatches.first
            }

            if kanjiMatches.count > 1 {
                if let maxDx = maxDxScore, maxDx > 0 {
                    let totalNotes = maxDx / 3
                    let exact = kanjiMatches.first { $0.total == totalNotes }
                    if let exact = exact { return exact }
                }
                if let dx = dxScore, dx > 0 {
                    let best = kanjiMatches.min { firstSheet, secondSheet in
                        guard let firstTotal = firstSheet.total, let secondTotal = secondSheet.total else {
                            return firstSheet.total != nil
                        }
                        return abs(firstTotal * 3 - dx) < abs(secondTotal * 3 - dx)
                    }
                    if let best = best { return best }
                }
                return kanjiMatches.first
            }
        }

        if let maxDx = maxDxScore, maxDx > 0 {
            let totalNotes = maxDx / 3
            let exact = utageSheets.first { $0.total == totalNotes }
            if let exact = exact { return exact }
        }

        if let dx = dxScore, dx > 0 {
            let matching = utageSheets.filter { sheet in
                guard let total = sheet.total else { return true }
                return total * 3 >= dx
            }
            if matching.count == 1 { return matching.first }

            let best = matching.min { firstSheet, secondSheet in
                guard let firstTotal = firstSheet.total, let secondTotal = secondSheet.total else {
                    return firstSheet.total != nil
                }
                return abs(firstTotal * 3 - dx) < abs(secondTotal * 3 - dx)
            }
            if let best = best { return best }
        }

        if utageSheets.count == 1 {
            return utageSheets.first
        }

        return utageSheets.first
    }

    // Use the same chart constraints for song eligibility and the final score-entry target.
    private func matchesStandard(_ sheet: Sheet, _ scan: MLScoreResult, ignoreType: Bool = false) -> Bool {
        guard sheet.type.lowercased() != "utage" else { return false }
        if !ignoreType, let type = scan.type, !type.isEmpty, type.lowercased() != sheet.type.lowercased() {
            return false
        }
        if let difficulty = scan.difficulty, !difficulty.isEmpty,
           sheet.difficulty.lowercased() != difficulty.lowercased() { return false }
        if let level = scan.level, (1...15).contains(level) {
            if let rating = sheet.ratingLevel, rating > 0 {
                if Int(rating) != Int(level) { return false }
            } else if Int(sheet.level) != Int(level) { return false }
        }
        if let total = sheet.total {
            if let maxDX = scan.maxDxScore, maxDX > 0 {
                if total * 3 != maxDX { return false }
            } else if let combo = scan.maxCombo, combo > 0, total != combo { return false }
            if let dx = scan.dxScore, dx > total * 3 { return false }
        }
        return true
    }

    // A title-confirmed song may survive a misread DX/STD badge, never a note-count conflict.
    private func correctionTitles(_ scan: MLScoreResult) -> Set<String> {
        guard let type = scan.type, !type.isEmpty, type.lowercased() != "utage" else { return [] }
        let titles = [scan.title].compactMap { $0 } + scan.titleCandidates
        return Set(titles.map(Self.normalizedSongMatchTitle).filter { !$0.isEmpty })
    }

    private func allowsTypeCorrection(_ song: Song, _ titles: Set<String>) -> Bool {
        !titles.isEmpty && (titles.contains(song.normalizedTitle) || !titles.isDisjoint(with: song.normalizedAliases))
    }

    func resolvedScoreSheet(for song: Song, scan: MLScoreResult, previous: Sheet? = nil) -> Sheet? {
        let maxDxScore = scan.maxDxScore
        let dxScore = scan.dxScore
        if scan.type?.lowercased() == "utage" {
            return matchUtageSheet(for: song, kanji: scan.kanji, maxDxScore: maxDxScore, dxScore: dxScore)
        }

        var filteredCandidates = song.sheets.filter { matchesStandard($0, scan) }
        if filteredCandidates.isEmpty && allowsTypeCorrection(song, correctionTitles(scan)) {
            filteredCandidates = song.sheets.filter { matchesStandard($0, scan, ignoreType: true) }
        }
        if let previous, filteredCandidates.contains(where: { $0.raw === previous.raw }) { return previous }
        guard !filteredCandidates.isEmpty else { return nil }
        if filteredCandidates.count == 1 { return filteredCandidates.first }

        if let maxDxScore, maxDxScore > 0 {
            let targetTotal = maxDxScore / 3
            if let exact = filteredCandidates.first(where: { $0.total == targetTotal }) {
                return exact
            }
        }

        if let dxScore, dxScore > 0 {
            let dxCandidates = filteredCandidates.filter { sheet in
                guard let total = sheet.total else { return true }
                return total * 3 >= dxScore
            }

            if dxCandidates.count == 1 { return dxCandidates.first }
            if let best = dxCandidates.min(by: { lhs, rhs in
                guard let lhsTotal = lhs.total, let rhsTotal = rhs.total else {
                    return lhs.total != nil
                }
                return abs(lhsTotal * 3 - dxScore) < abs(rhsTotal * 3 - dxScore)
            }) {
                return best
            }
        }

        return filteredCandidates.first
    }
    // MARK: - Song Matching

    // OCR candidates require coordinated title, chart, level, note-count, and server validation.

    func matchSongsWithFilters(_ recognition: MLScoreResult) -> [Song] {
        let titleCandidates = recognition.titleCandidates
        let title = recognition.title
        let difficulty = recognition.difficulty
        let level = recognition.level
        let maxCombo = recognition.maxCombo
        let dxScore = recognition.dxScore
        let maxDxScore = recognition.maxDxScore
        let type = recognition.type
        let kanji = recognition.kanji
        let rawCandidates = ([title] + titleCandidates.map { Optional($0) }).compactMap { $0 }
        var allCandidates = titleCandidates
        if let exactTitle = title {
            allCandidates.insert(exactTitle, at: 0)
        }

        let isUtage = type?.lowercased() == "utage"
        if isUtage {
            allCandidates = allCandidates.map(Self.stripUtagePrefix)
        }

        let explicitTitleKanji = rawCandidates.compactMap { extractUtagePrefixKanji(from: $0) }.first
        let derivedTotalNotes: Int? = {
            if let maxDxScore, maxDxScore > 0 {
                return maxDxScore / 3
            }
            return maxCombo
        }()

        let validatedLevel: Double? = {
            guard let level, level >= 1, level <= 15 else { return nil }
            return level
        }()
        let validatedDxScore: Int? = {
            guard let dxScore, dxScore > 0 else { return nil }
            return dxScore
        }()
        let validatedMaxDxScore: Int? = {
            guard let maxDxScore, maxDxScore > 0 else { return nil }
            return maxDxScore
        }()
        let validatedKanji: String? = {
            guard let kanji, !kanji.isEmpty else { return nil }
            return kanji
        }()

        let hasDifficulty = difficulty != nil && !isUtage
        let hasLevel = validatedLevel != nil
        let hasTotalNotes = (derivedTotalNotes ?? 0) > 0
        let hasDxScore = validatedDxScore != nil
        let hasMaxDxScore = validatedMaxDxScore != nil
        let hasKanji = validatedKanji != nil
        let hasExplicitUtagePrefix = explicitTitleKanji != nil

        func hasStandardSheets(_ song: Song) -> Bool {
            song.sheets.contains { $0.type.lowercased() != "utage" }
        }

        func matchesUtage(_ song: Song) -> Bool {
            if isUtage {
                let utageSheets = song.sheets.filter {
                    $0.type.lowercased() == "utage" &&
                        ScannerNoteCountValidator.isCompatible(maxDxScore: maxDxScore, sheetTotal: $0.total)
                }
                if utageSheets.isEmpty { return false }
                if hasExplicitUtagePrefix && !songHasExplicitUtagePrefix(song, kanji: explicitTitleKanji) {
                    return false
                }
                if let validatedKanji,
                   !utageSheets.contains(where: { $0.difficulty.contains(validatedKanji) }) {
                    return false
                }
                if hasTotalNotes {
                    let totalMatch = utageSheets.contains { sheet in
                        guard let total = sheet.total, let derivedTotalNotes else { return true }
                        return total == derivedTotalNotes
                    }
                    if !totalMatch {
                        if let validatedDxScore {
                            if !utageSheets.contains(where: { sheet in
                                guard let total = sheet.total else { return true }
                                return total * 3 >= validatedDxScore
                            }) {
                                return false
                            }
                        } else {
                            return false
                        }
                    }
                } else if let validatedDxScore {
                    if !utageSheets.contains(where: { sheet in
                        guard let total = sheet.total else { return true }
                        return total * 3 >= validatedDxScore
                    }) {
                        return false
                    }
                }
                return true
            }
            return false
        }

        var filteredSongs = songs.filter { song in
            guard hasStandardSheets(song) else { return false }
            if isUtage { return matchesUtage(song) }
            return song.sheets.contains { matchesStandard($0, recognition) }
        }
        let titles = correctionTitles(recognition)
        if !titles.isEmpty, !filteredSongs.contains(where: { allowsTypeCorrection($0, titles) }) {
            let corrected = songs.filter { song in
                song.sheets.contains { matchesStandard($0, recognition, ignoreType: true) } &&
                    allowsTypeCorrection(song, titles)
            }
            if !corrected.isEmpty { filteredSongs = corrected }
        }

        let hasAnyValidation = hasDifficulty || hasLevel || hasTotalNotes || hasDxScore || hasMaxDxScore || hasKanji
        if filteredSongs.isEmpty && !hasAnyValidation {
            filteredSongs = songs.filter(hasStandardSheets)
        }
        if filteredSongs.count == 1 && hasMaxDxScore { return filteredSongs }

        var matchedSongs: [(song: Song, score: Int)] = []
        var seenIds = Set<String>()

        for candidate in allCandidates {
            let cleaned = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !cleaned.isEmpty else { continue }

            let variants = generateOCRVariants(cleaned, maxVariants: 6)
            for song in filteredSongs {
                guard !seenIds.contains(song.songIdentifier) else { continue }

                var matchScore = 0
                var constraintBonus = 0
                let normalizedSongTitle = song.normalizedTitle
                if let validatedMaxDxScore,
                   song.sheets.contains(where: {
                       guard let total = $0.total else { return false }
                       return total * 3 == validatedMaxDxScore
                   }) {
                    constraintBonus += 20
                }

                for searchCandidate in variants {
                    let normalizedSearchTitle = Self.normalizedSongMatchTitle(searchCandidate)
                    if normalizedSongTitle == normalizedSearchTitle { matchScore = 110; break }
                    if song.title.localizedCaseInsensitiveCompare(searchCandidate) == .orderedSame {
                        matchScore = 100; break
                    }
                    if song.aliases.contains(where: {
                        $0.localizedCaseInsensitiveCompare(searchCandidate) == .orderedSame
                    }) {
                        matchScore = max(matchScore, 95); break
                    }
                    if normalizedSongTitle.hasPrefix(normalizedSearchTitle)
                        && normalizedSongTitle != normalizedSearchTitle {
                        matchScore = max(matchScore, isUtage ? 45 : 80)
                        continue
                    }
                    if normalizedSearchTitle.hasPrefix(normalizedSongTitle)
                        && normalizedSongTitle != normalizedSearchTitle {
                        matchScore = max(matchScore, isUtage ? 40 : 75)
                        continue
                    }
                    if song.title.localizedStandardContains(searchCandidate) {
                        matchScore = max(matchScore, isUtage ? 35 : 80); continue
                    }
                    if searchCandidate.localizedStandardContains(song.title) {
                        matchScore = max(matchScore, isUtage ? 30 : 75); continue
                    }
                    if song.aliases.contains(where: { $0.localizedStandardContains(searchCandidate) }) {
                        matchScore = max(matchScore, 70); continue
                    }
                    if let keywords = song.searchKeywords, keywords.localizedStandardContains(searchCandidate) {
                        matchScore = max(matchScore, 60); continue
                    }

                    let dist = levenshteinDistance(cleaned, song.title)
                    let maxLen = max(cleaned.count, song.title.count)
                    if dist <= max(2, maxLen / 3) { matchScore = max(matchScore, 50 - dist); continue }

                    for alias in song.aliases {
                        let aliasDist = levenshteinDistance(cleaned, alias)
                        if aliasDist <= max(2, max(cleaned.count, alias.count) / 3) {
                            matchScore = max(matchScore, 45 - aliasDist)
                            break
                        }
                    }
                }

                if matchScore == 0 && song.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    if hasMaxDxScore || (hasTotalNotes && hasDifficulty) { matchScore = 30 }
                }

                let totalScore = matchScore + constraintBonus
                if totalScore > 0 {
                    matchedSongs.append((song: song, score: totalScore))
                    seenIds.insert(song.songIdentifier)
                }
            }
        }

        if matchedSongs.isEmpty
            && allCandidates.allSatisfy({ $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty })
            && hasAnyValidation {
            for song in filteredSongs where !seenIds.contains(song.songIdentifier) {
                let score: Int
                if let validatedMaxDxScore {
                    let exactMaxDxMatch = song.sheets.contains(where: {
                        guard let total = $0.total else { return false }
                        return total * 3 == validatedMaxDxScore
                    })
                    score = exactMaxDxMatch ? 50 : 10
                } else {
                    score = 10
                }
                matchedSongs.append((song: song, score: score))
            }
        }

        matchedSongs.sort { lhs, rhs in
            if lhs.score != rhs.score {
                return lhs.score > rhs.score
            }
            return lhs.song.title.count < rhs.song.title.count
        }
        return matchedSongs.map { $0.song }
    }

    // MARK: - Fast Camera Frame Matching

    // The fast path repeats the same validation without materializing score-entry state.

    func matchSongsForCameraFrame(_ recognition: MLScoreResult) -> [String] {
        let titleCandidates = recognition.titleCandidates
        let title = recognition.title
        let difficulty = recognition.difficulty
        let level = recognition.level
        let maxCombo = recognition.maxCombo
        let dxScore = recognition.dxScore
        let maxDxScore = recognition.maxDxScore
        let type = recognition.type
        let kanji = recognition.kanji
        let rawCandidates = ([title] + titleCandidates.map { Optional($0) }).compactMap { $0 }
        var allCandidates = titleCandidates
        if let exactTitle = title { allCandidates.insert(exactTitle, at: 0) }
        let isUtage = type?.lowercased() == "utage"
        if isUtage { allCandidates = allCandidates.map(Self.stripUtagePrefix) }
        let explicitTitleKanji = rawCandidates.compactMap { extractUtagePrefixKanji(from: $0) }.first
        let hasExplicitUtagePrefix = explicitTitleKanji != nil
        let derivedTotalNotes: Int? = { if let maxDx = maxDxScore, maxDx > 0 { return maxDx / 3 }; return maxCombo }()
        let hasMaxDxScore = (maxDxScore ?? 0) > 0
        let hasAnyValidation = (difficulty != nil && !isUtage) ||
            level.map { $0 >= 1 && $0 <= 15 } == true ||
            (derivedTotalNotes ?? 0) > 0 ||
            (dxScore ?? 0) > 0 ||
            hasMaxDxScore ||
            kanji?.isEmpty == false

        // Every available OCR signal is optional and narrows compatible chart candidates.

        let titles = correctionTitles(recognition)
        func sheetOK(_ sheet: Sheet) -> Bool {
            if !ScannerNoteCountValidator.isCompatible(maxDxScore: maxDxScore, sheetTotal: sheet.total) {
                return false
            }
            if isUtage {
                if sheet.type.lowercased() != "utage" { return false }
                if let kanji, !kanji.isEmpty, !sheet.difficulty.contains(kanji) { return false }
                if hasExplicitUtagePrefix, let song = sheet.song,
                    !songHasExplicitUtagePrefix(song, kanji: explicitTitleKanji) {
                    return false
                }
                if let totalNotes = derivedTotalNotes,
                   totalNotes > 0,
                   let sheetTotal = sheet.total,
                   sheetTotal != totalNotes {
                    return false
                }
                if let dx = dxScore, dx > 0 { if let total = sheet.total, total * 3 < dx { return false } }
                return true
            }
            if matchesStandard(sheet, recognition) { return true }
            guard let song = sheet.song, matchesStandard(sheet, recognition, ignoreType: true) else { return false }
            return allowsTypeCorrection(song, titles)
        }

        var frameMatches: [String] = []
        for candidate in allCandidates {
            let cleaned = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
            guard cleaned.count >= 2 else { continue }
            var foundFast = false
            let normalizedCleaned = Self.normalizedSongMatchTitle(cleaned)
            var exactTitleMatches: [String] = []
            for song in songs {
                if !song.sheets.contains(where: { sheetOK($0) }) { continue }
                let normalizedSongTitle = song.normalizedTitle
                if normalizedSongTitle == normalizedCleaned {
                    exactTitleMatches.append(song.songIdentifier)
                    foundFast = true
                    if exactTitleMatches.count > 3 { break }
                }
            }
            if !exactTitleMatches.isEmpty {
                frameMatches.append(contentsOf: exactTitleMatches)
            } else {
                for song in songs {
                    if !song.sheets.contains(where: { sheetOK($0) }) { continue }
                    let normalizedSongTitle = song.normalizedTitle
                    if (!isUtage
                        && (song.title.localizedCaseInsensitiveContains(cleaned)
                            || cleaned.localizedCaseInsensitiveContains(song.title)))
                        ||
                        (isUtage && normalizedSongTitle.hasPrefix(normalizedCleaned)) {
                        frameMatches.append(song.songIdentifier); foundFast = true
                        if frameMatches.count > 3 { break }
                    }
                }
            }
            if !foundFast && cleaned.count > 4 {
                for song in songs {
                    if !song.sheets.contains(where: { sheetOK($0) }) { continue }
                    if fuzzyMatch(cleaned, song.title) {
                        frameMatches.append(song.songIdentifier); if frameMatches.count > 3 { break }
                    }
                }
            }
            if !frameMatches.isEmpty { break }
        }
        if frameMatches.isEmpty && hasMaxDxScore {
            for song in songs where song.sheets.contains(where: { sheetOK($0) }) {
                frameMatches.append(song.songIdentifier)
                if frameMatches.count > 3 { break }
            }
        }
        if frameMatches.isEmpty && !hasAnyValidation {
            for candidate in allCandidates {
                let cleaned = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
                guard cleaned.count >= 2 else { continue }
                for song in songs {
                    let std = song.sheets.filter { $0.type.lowercased() != "utage" }
                    if std.isEmpty {
                        continue
                    }
                    if song.title.localizedCaseInsensitiveContains(cleaned)
                        || cleaned.localizedCaseInsensitiveContains(song.title) {
                        frameMatches.append(song.songIdentifier)
                        if frameMatches.count > 3 { break }
                    }
                }
                if !frameMatches.isEmpty { break }
            }
        }
        return frameMatches
    }

    // MARK: - Utilities

    func levenshteinDistance(_ firstText: String, _ secondText: String) -> Int {
        let firstCharacters = Array(firstText.lowercased())
        let secondCharacters = Array(secondText.lowercased())
        if firstCharacters.isEmpty { return secondCharacters.count }
        if secondCharacters.isEmpty { return firstCharacters.count }

        var distances = [[Int]](
            repeating: [Int](repeating: 0, count: secondCharacters.count + 1),
            count: firstCharacters.count + 1
        )
        for rowIndex in 0...firstCharacters.count {
            distances[rowIndex][0] = rowIndex
        }
        for columnIndex in 0...secondCharacters.count {
            distances[0][columnIndex] = columnIndex
        }
        for rowIndex in 1...firstCharacters.count {
            for columnIndex in 1...secondCharacters.count {
                distances[rowIndex][columnIndex] = firstCharacters[rowIndex - 1] == secondCharacters[columnIndex - 1]
                    ? distances[rowIndex - 1][columnIndex - 1]
                    : min(
                        distances[rowIndex - 1][columnIndex] + 1,
                        distances[rowIndex][columnIndex - 1] + 1,
                        distances[rowIndex - 1][columnIndex - 1] + 1
                    )
            }
        }
        return distances[firstCharacters.count][secondCharacters.count]
    }
    func fuzzyMatch(_ firstText: String, _ secondText: String) -> Bool {
        let normalizedFirstText = firstText.lowercased().filter { !$0.isWhitespace }
        let normalizedSecondText = secondText.lowercased().filter { !$0.isWhitespace }
        if abs(normalizedFirstText.count - normalizedSecondText.count) > 2 { return false }
        return levenshteinDistance(normalizedFirstText, normalizedSecondText) <= max(1, normalizedFirstText.count / 4)
    }
}
