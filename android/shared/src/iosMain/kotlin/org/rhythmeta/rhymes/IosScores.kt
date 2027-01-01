package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IosScores private constructor(
    private val query: ScoreQuery,
    val types: List<String>,
    private val game: Game,
) {
    companion object {
        @Throws(Exception::class)
        suspend fun load(
            library: Library, profile: Profile, catalog: InstalledCatalog, automatic: String, aliases: IosAliasIndex?,
        ): IosScores = withContext(Dispatchers.Default) {
            val types = if (profile.game == Game.MAIMAI) listOf("dx", "std")
                else catalog.songs[profile.server].orEmpty().flatMap { song -> song.charts.map { it.type.lowercase() } }.distinct()
            IosScores(ScoreQuery(profile, catalog, library.playsFor(profile.id), automatic, aliases?.names.orEmpty()), types, profile.game)
        }
    }

    @Throws(Exception::class)
    suspend fun results(
        filters: ScoreFilters, favorites: Set<String>, order: ScoreOrder, ascending: Boolean,
    ): IosScoreResults = withContext(Dispatchers.Default) {
        IosScoreResults(game, query, query.results(filters, favorites, order, ascending))
    }
}

class IosScoreResults internal constructor(
    private val game: Game, private val query: ScoreQuery, val entries: List<QueryScore>,
) {
    private val distributions = ScoreDimension.entries.filterNot {
        it == if (game == Game.CHUNITHM) ScoreDimension.Stars else ScoreDimension.Clear
    }.associateWith { dimension ->
        dimension.distribution(game, entries).map { IosScoreBucket(it.key, it.value) }
    }

    @Throws(Exception::class)
    suspend fun search(text: String): IosScoreResults = withContext(Dispatchers.Default) {
        IosScoreResults(game, query, query.search(entries, text))
    }

    fun buckets(dimension: ScoreDimension) = distributions[dimension].orEmpty()
}

class IosScoreBucket(val label: String, val count: Int)
