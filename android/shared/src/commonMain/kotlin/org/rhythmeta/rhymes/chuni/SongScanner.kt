package org.rhythmeta.rhymes.chuni

import kotlinx.serialization.Serializable

@Serializable
data class ScanSongMatch(val songId: String, val title: String, val similarity: Double)

/** Song lookup never guesses a difficulty or fabricates a score from a title-only detection. */
object SongScanner {
    fun match(catalog: ScanCatalog, title: String): ScanSongMatch? {
        val key = ScoreScanner.titleKey(title)
        if (key.isEmpty()) return null
        val ranked = catalog.songs.map { song ->
            val similarity = (listOf(song.title) + catalog.aliases[song.id].orEmpty()).maxOf {
                ScoreScanner.similarity(key, ScoreScanner.titleKey(it))
            }
            ScanSongMatch(song.id, song.title, similarity)
        }.sortedByDescending { it.similarity }
        val best = ranked.firstOrNull() ?: return null
        if (best.similarity < .78) return null
        if (ranked.getOrNull(1)?.let { best.similarity - it.similarity < .1 } == true) {
            val local = catalog.songs.filter { it.playable }.mapTo(mutableSetOf()) { it.id }
            return ranked.takeWhile { it.similarity == best.similarity }.singleOrNull { it.songId in local }
                ?.takeIf { best.similarity == 1.0 }
        }
        return best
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
