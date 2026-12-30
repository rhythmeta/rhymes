package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keep the catalog index, generated pools and full score map on the Kotlin side. */
class IosDan private constructor(private val detail: DanDetail) {
    companion object {
        @Throws(Exception::class)
        suspend fun load(
            catalog: InstalledCatalog, profile: Profile, version: String, category: DanClass, library: Library,
        ): IosDan = withContext(Dispatchers.Default) {
            IosDan(DanDetail(catalog, profile, version, category, library.playsFor(profile.id)))
        }
    }

    fun entry(track: DanTrack): IosDanEntry {
        val match = detail.index.resolve(track)
        val pool = track.poolId?.let { detail.pools[it] }
        val difficulty = if (track.isWorldsEnd) "WE" else CatalogChart(track.type.orEmpty(), track.difficulty, null).level()
        return IosDanEntry(match, pool, match?.sheetKey?.let { detail.scores[it] }, difficulty)
    }
}

class IosDanEntry(
    val match: DanSongMatch?, val pool: DanPool?, val score: ResultValue?, val difficulty: String,
)
