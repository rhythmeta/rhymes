package org.rhythmeta.rhymes.ui.scanner

import android.graphics.Bitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.chuni.*
import org.rhythmeta.rhymes.core.ml.ScanFiles
import org.rhythmeta.rhymes.core.ml.chuni.*
import org.rhythmeta.rhymes.core.ml.mai.*
import org.rhythmeta.rhymes.mai.*
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.song.ScoreEntryTarget
import org.rhythmeta.rhymes.ui.song.difficultyNames

internal data class ScanReading(
    val song: CatalogSong, val chart: CatalogChart? = null,
    val achievement: Double? = null, val dx: Int? = null, val maxDx: Int? = null,
    val combo: String? = null, val sync: String? = null,
    val score: Int? = null, val clear: String? = null,
    val weAttribute: String? = null,
    val isScore: Boolean = chart != null,
) {
    val result get() = score?.let { ResultValue.Chuni(it) }
        ?: achievement?.takeIf { it in 0.0..101.0 }?.let { ResultValue.Mai(it) }

    fun target(profile: Profile, catalog: InstalledCatalog, history: List<Play>): ScoreEntryTarget {
        val sheet = requireNotNull(chart)
        val row = song.asRow(profile, catalog)
        val key = sheet.key(song.id, profile.game)
        val type = sheet.scoreType(profile.game)
        val level = sheet.level()
        val best = history.filter {
            it.profileId == profile.id && if (level == "宴" || level == "WE") key.equals(it.chartKey, true)
            else (it.songId == song.id || it.songId == null && it.title == song.title) &&
                it.chartType == type && it.difficulty == level
        }.chartSummary()
        return ScoreEntryTarget("scan:$key", song.title, row.displayTitle, song.artist, level,
            difficultyNames[level] ?: sheet.difficulty.uppercase(), type,
            sheet.constant?.takeIf { level in difficultyNames && it in 1.0..20.0 } ?: 0.0,
            row.isNew, song.id, key, best,
            maxDx?.takeIf { level == "宴" && it > 0 } ?: ((sheet.notes?.total ?: 0) * 3), sheet.levelLabel, this)
    }
}

// One owner serializes camera frames, still photos and native session disposal.
internal class ScanSession(private val files: ScanFiles, profile: Profile, catalog: InstalledCatalog,
    community: Map<String, List<String>>) {
    private val lock = Mutex()
    private val songs = catalog.songs[profile.server].orEmpty()
    private val mai = profile.game == Game.MAIMAI
    private val aliases = catalog.aliases + community.mapValues { (id, names) ->
        (catalog.aliases[id].orEmpty() + names).distinctBy(String::lowercase)
    }
    private val maiCatalog = if (mai) ScannerCatalog(songs, songs.flatMap { song ->
        song.charts.map { SheetEntity(song.id, it) }
    }, aliases, profile.server.name.lowercase()) else null
    private val chuniCatalog = ScanCatalog(songs, aliases)
    private val votes = ScannerStabilizer()
    private val titles = LiveSongStabilizer()
    private val scores = LiveScanStabilizer()
    private val chuni = AndroidScoreRecognizer(files)
    private var engine: ScannerRecognitionEngine? = null
    private var previous: ScanReading? = null
    private var mode: Boolean? = null

    init { OrtLoader.prepare(files) }

    private var closed = false

    suspend fun close() = lock.withLock {
        closed = true
        engine?.close()
    }

    suspend fun read(bitmap: Bitmap, photo: Boolean, landscape: Boolean,
        regions: ((List<ScanObservation>) -> Unit)? = null): ScanReading? = lock.withLock {
        if (closed) return@withLock null
        if (mai) {
            val detector = engine ?: ScannerRecognitionEngine(OnnxSessionFactory(files)).also { engine = it }
            val raw = detector.recognize(bitmap)
            regions?.invoke(raw.regions.map {
                val b = it.bounds
                ScanObservation(it.label, "", it.confidence, ScanBox(b.left, b.top, b.right - b.left, b.bottom - b.top))
            })
            val catalog = requireNotNull(maiCatalog)
            val match = if (photo) {
                ScannerSongMatcher.match(raw, catalog).firstOrNull {
                    raw.screenType != MaimaiScreenType.Score || raw.difficulty.isNullOrBlank() || it.sheet != null
                }.also { if (it == null) votes.reset() else votes.seed(it) }
            } else votes.update(ScannerSongMatcher.matchFast(raw, catalog), raw).match
            return@withLock match?.let {
                val r = it.recognition
                ScanReading(it.song, it.sheet?.chart?.takeIf { r.screenType == MaimaiScreenType.Score },
                    r.achievement, r.dxScore, r.maxDxScore, r.comboStatus, r.syncStatus,
                    isScore = r.screenType == MaimaiScreenType.Score)
            }
        }

        if (photo || mode != landscape) {
            titles.reset()
            scores.reset()
            previous = null
            mode = landscape
        }
        if (photo || landscape) {
            val fields = ScoreScanner.fields(chuni.recognize(bitmap).also { regions?.invoke(it) })
            val review = ScoreScanner.review(chuniCatalog, fields)
            val match = ScoreScanner.automaticMatch(review)
            val accepted = photo || scores.accept(review)
            if (accepted && match != null && review.parsedScore != null) {
                val song = songs.first { it.id == match.songId }
                val chart = song.charts.first { it.type == match.type && it.difficulty == match.difficulty }
                // Gray combo labels are also detected, so leave combo for manual confirmation.
                previous = ScanReading(song, chart, score = review.parsedScore, clear = review.clear,
                    weAttribute = if (chart.level() == "WE") ScoreScanner.attribute(fields.level) else null)
            }
            if (!photo) {
                if (scores.shouldClear) previous = null
                return@withLock previous
            }
            if (previous != null) return@withLock previous
        }
        val fields = ScoreScanner.fields(chuni.recognize(bitmap, true).also { regions?.invoke(it) })
        val song = SongScanner.match(chuniCatalog, fields.title)
        if (photo || titles.accept(song)) {
            previous = song?.let { match -> ScanReading(songs.first { it.id == match.songId }) }
        } else if (titles.shouldClear) previous = null
        previous
    }
}
