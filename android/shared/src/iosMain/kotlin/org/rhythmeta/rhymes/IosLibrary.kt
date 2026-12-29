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

    suspend fun browse(
        catalog: InstalledCatalog, profile: Profile, text: String, filters: CatalogFilters,
        favorites: Set<String>, sort: String, ascending: Boolean, community: IosAliasIndex?,
    ): List<CatalogSong> = withContext(Dispatchers.Default) {
        val query = CatalogSearch.prepare(text)
        val rows = catalog.songs[profile.server].orEmpty().filter {
            filters.matches(it, favorites) &&
                (query.normalized.isEmpty() || CatalogSearch.matches(it, aliases(catalog, it) + community?.aliases(catalog, it).orEmpty(), query))
        }
        when (sort) {
            "versionDate" -> {
                val (known, unknown) = rows.partition { it.versionOrder != null }
                val byDate = compareBy<CatalogSong>({ it.versionOrder }, { it.releaseDate.orEmpty() })
                val chuni = profile.game == Game.CHUNITHM
                val order = if (chuni) byDate.thenBy { it.title } else byDate
                val sorted = known.sortedWith(if (ascending) order else order.reversed())
                if (chuni && ascending) unknown + sorted else sorted + unknown
            }
            "title" -> if (ascending) rows.sortedBy { it.title.lowercase() }
                       else rows.sortedByDescending { it.title.lowercase() }
            "difficulty" -> {
                val ranked = rows.map { song -> song to song.charts.mapNotNull { it.constant }.maxOrNull() }
                val sorted = if (ascending) ranked.sortedBy { it.second ?: Double.POSITIVE_INFINITY }
                             else ranked.sortedByDescending { it.second }
                sorted.map { it.first }
            }
            else -> if (ascending) rows else rows.asReversed()
        }
    }
}
