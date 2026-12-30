package org.rhythmeta.rhymes.chuni

import kotlinx.serialization.Serializable

@Serializable
data class ScanSongMatch(val songId: String, val title: String, val similarity: Double)

/** Song lookup never guesses a difficulty or fabricates a score from a title-only detection. */
object SongScanner {
    fun match(catalog: ScanCatalog, title: String): ScanSongMatch? {
        val key = ScoreScanner.titleKey(title)
        if (key.isEmpty()) return null
        val row = IntArray(key.length + 1)
        var best: ScanSongMatch? = null
        var second = -1.0
        val exact = mutableListOf<ScanCatalog.Entry>()
        for (entry in catalog.entries) {
            val score = entry.similarity(key, row)
            if (score == 1.0) exact += entry
            val previous = best?.similarity ?: -1.0
            if (score > previous) {
                second = previous
                best = ScanSongMatch(entry.song.id, entry.song.title, score)
            } else if (score > second) second = score
        }
        val winner = best ?: return null
        if (winner.similarity < .78) return null
        if (winner.similarity - second >= .1) return winner
        if (exact.isEmpty()) return null
        val local = catalog.songs.filter { it.playable }.mapTo(mutableSetOf()) { it.id }
        val song = exact.singleOrNull { it.song.id in local }?.song ?: return null
        return ScanSongMatch(song.id, song.title, 1.0)
    }
}

/** Require two agreeing frames, including the first card; clear stale cards after three misses. */
class LiveSongStabilizer {
    private var pending: String? = null
    private var locked: String? = null
    private var misses = 0
    val shouldClear: Boolean get() = misses >= 3
    fun accept(match: ScanSongMatch?): Boolean {
        val id = match?.songId
        val accepted = id != null && (id == pending || id == locked)
        pending = id
        if (accepted) { locked = id; misses = 0 } else { misses++; if (shouldClear) locked = null }
        return accepted
    }
    fun reset() { pending = null; locked = null; misses = 0 }
}
