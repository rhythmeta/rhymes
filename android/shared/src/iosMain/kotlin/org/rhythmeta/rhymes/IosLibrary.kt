package org.rhythmeta.rhymes

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Keep native callers out of erased StateFlow and large bridged catalog maps. */
class IosLibrary {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun observe(updates: CatalogUpdates, game: Game, status: (BundleStatus) -> Unit, covers: (CoverProgress) -> Unit) {
        updates.status(game).onEach(status).launchIn(scope)
        updates.covers(game).onEach {
            covers(it)
            if (it.active) delay(200)
        }.launchIn(scope)
    }

    fun favorites(library: Library, game: Game) = library.favorites[game].orEmpty()

    fun toggle(library: Library, game: Game, id: String): Library {
        val old = favorites(library, game)
        return library.copy(favorites = library.favorites + (game to if (id in old) old - id else old + id))
    }

    fun aliases(catalog: InstalledCatalog, song: CatalogSong) = catalog.aliasIndex.aliasesFor(song, catalog.aliases)
    fun cover(catalog: InstalledCatalog, song: CatalogSong) = catalog.covers[song.imageName]?.model?.value

    @Throws(Exception::class)
    suspend fun loadBest(library: Library, profile: Profile, catalog: InstalledCatalog?, automatic: String): Best? =
        withContext(Dispatchers.Default) { library.best(profile, catalog, automatic) }

    @Throws(Exception::class)
    suspend fun bestTable(
        library: Library, profile: Profile, catalog: InstalledCatalog?, automatic: String, settings: BestSettings,
    ): BestPoster? = withContext(Dispatchers.Default) {
        val best = if (settings == BestSettings.defaults(profile.game)) {
            library.best(profile, catalog, automatic)
        } else {
            settings.calculate(profile, library.playsFor(profile.id), catalog, automatic)
        }
        best?.poster(profile, catalog)
    }

    @Throws(Exception::class)
    suspend fun recommendations(
        catalog: InstalledCatalog, profile: Profile, library: Library, automatic: String,
        oldSlots: Int, newSlots: Int, orderBy: RecommendationOrder,
    ): Recommendations = withContext(Dispatchers.Default) {
        catalog.recommendations(profile, library.playsFor(profile.id), automatic, oldSlots, newSlots, orderBy)
    }

    fun randomPool(
        catalog: InstalledCatalog, profile: Profile, filters: CatalogFilters, favorites: Set<String>,
    ) = IosRandomPool(catalog.songs[profile.server].orEmpty(), filters, favorites)

    suspend fun songHistory(library: Library, profile: Profile): Map<String, List<Play>> =
        withContext(Dispatchers.Default) {
            library.playsFor(profile.id).filter { it.songId != null }.groupBy { it.songId!! }
        }

    suspend fun randomHistory(library: Library, profile: Profile, ids: Set<String>): List<Play> =
        withContext(Dispatchers.Default) {
            library.playsFor(profile.id).filter { it.songId in ids }
        }

    suspend fun reelArtwork(catalog: InstalledCatalog, profile: Profile): List<String> = withContext(Dispatchers.Default) {
        val songs = catalog.songs[profile.server].orEmpty()
        if (songs.isEmpty()) return@withContext emptyList()
        val local = linkedSetOf<String>()
        val remote = linkedSetOf<String>()
        val first = songs.indices.random()
        for (i in 0 until minOf(96, songs.size)) {
            val path = cover(catalog, songs[(first + i) % songs.size]) ?: continue
            if (path.startsWith("/")) local += path else if (remote.size < 12) remote += path
            if (local.size == 24) break
        }
        local.ifEmpty { remote }.toList()
    }

    private class Search(catalog: InstalledCatalog, val server: Server, val community: IosAliasIndex?) {
        val catalogKey = catalog.cacheKey
        val index = CatalogSearchIndex(catalog.songs[server].orEmpty(),
            catalog.aliases.toMutableMap().apply {
                community?.names?.forEach { (id, names) -> this[id] = this[id].orEmpty() + names }
            }, catalog.aliasIndex)
    }
    private val search = MutableStateFlow<Search?>(null)

    suspend fun browse(
        catalog: InstalledCatalog, profile: Profile, text: String, filters: CatalogFilters,
        favorites: Set<String>, sort: String, ascending: Boolean, community: IosAliasIndex?,
    ): List<CatalogSong> = withContext(Dispatchers.Default) {
        val query = CatalogSearch.prepare(text)
        val index = if (query.normalized.isEmpty()) null else (search.value?.takeIf {
            it.catalogKey === catalog.cacheKey && it.server == profile.server && it.community === community
        } ?: Search(catalog, profile.server, community).also { search.value = it }).index
        val rows = catalog.songs[profile.server].orEmpty().filter {
            filters.matches(it, favorites) && (index == null || index.matches(it, query))
        }
        rows.catalogOrder(profile.game, sort, ascending, { it }, { it.title },
            { song -> song.charts.mapNotNull { it.constant }.maxOrNull() })
    }
}

internal fun <T> List<T>.catalogOrder(
    game: Game, sort: String, ascending: Boolean, song: (T) -> CatalogSong?, title: (T) -> String, constant: (T) -> Double?,
): List<T> = when (sort) {
    "versionDate" -> {
        val (known, unknown) = partition { song(it)?.versionOrder != null }
        val byDate = compareBy<T>({ song(it)?.versionOrder }, { song(it)?.releaseDate.orEmpty() })
        val chuni = game == Game.CHUNITHM
        val order = if (chuni) byDate.thenBy { title(it) } else byDate
        val sorted = known.sortedWith(if (ascending) order else order.reversed())
        if (chuni && ascending) unknown + sorted else sorted + unknown
    }
    "title" -> if (ascending) sortedBy { title(it).lowercase() } else sortedByDescending { title(it).lowercase() }
    "difficulty" -> {
        val ranked = map { it to constant(it) }
        val sorted = if (ascending) ranked.sortedBy { it.second ?: Double.POSITIVE_INFINITY }
                     else ranked.sortedByDescending { it.second }
        sorted.map { it.first }
    }
    else -> if (ascending) this else asReversed()
}

class IosRandomPool internal constructor(
    songs: List<CatalogSong>, filters: CatalogFilters, favorites: Set<String>,
) {
    val isEmpty = songs.none { filters.matches(it, favorites) }
    private val pool by lazy { RandomSongQuery.filter(songs, filters, favorites) }
    fun draw(count: Int) = RandomSongQuery.draw(pool, count)
}
