package org.rhythmeta.rhymes

import org.rhythmeta.rhymes.chuni.*

class IosScanReading(
    val song: CatalogSong, val chart: CatalogChart? = null, val value: Double? = null,
    val dx: Int? = null, val combo: String? = null, val sync: String? = null, val clear: String? = null,
    val isScore: Boolean = chart != null,
)

object IosMaiScanCatalog {
    fun aliases(catalog: InstalledCatalog, song: CatalogSong, community: IosAliasIndex?): List<String> =
        (catalog.aliasIndex.aliasesFor(song, catalog.aliases) + community?.aliases(catalog, song).orEmpty())
            .distinctBy(String::lowercase)
}

// One instance per camera or still image, serialized by the recognition actor.
class IosChuniScanner(profile: Profile, catalog: InstalledCatalog) {
    private val songs = catalog.songs[profile.server].orEmpty()
    private val chuni = ScanCatalog(songs, catalog.aliases)
    private val titles = LiveSongStabilizer()
    private val scores = LiveScanStabilizer()
    private var previous: IosScanReading? = null

    @Throws(Exception::class)
    fun chunithm(photo: Boolean, songMode: Boolean, observations: List<ScanObservation>): IosScanReading? {
        val fields = ScoreScanner.fields(observations)
        if (songMode) {
            val hit = SongScanner.match(chuni, fields.title)
            if (photo || titles.accept(hit)) {
                previous = hit?.let { match -> songs.firstOrNull { it.id == match.songId }?.let { IosScanReading(it) } }
            } else if (titles.shouldClear) previous = null
        } else {
            val review = ScoreScanner.review(chuni, fields)
            val hit = ScoreScanner.automaticMatch(review)
            if ((photo || scores.accept(review)) && hit != null && review.parsedScore != null) {
                val song = songs.first { it.id == hit.songId }
                val chart = song.charts.first { it.type == hit.type && it.difficulty == hit.difficulty }
                previous = IosScanReading(song, chart, review.parsedScore.toDouble(), clear = review.clear)
            } else if (photo || scores.shouldClear) previous = null
        }
        return previous
    }
}
