package org.rhythmeta.rhymes

import kotlin.random.Random

object RandomSongQuery {
    fun defaults(game: Game) = CatalogFilters.defaults(game)

    fun filter(songs: List<CatalogSong>, filters: CatalogFilters, favorites: Set<String>) =
        songs.filter { filters.matches(it, favorites) }

    // Each reel draws independently, even when the pool is smaller than the reel count.
    fun draw(pool: List<CatalogSong>, count: Int, random: Random = Random.Default): List<CatalogSong> =
        if (pool.isEmpty()) emptyList() else List(count.coerceIn(3, 4)) { pool.random(random) }
}
