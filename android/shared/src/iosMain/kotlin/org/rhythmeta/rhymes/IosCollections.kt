package org.rhythmeta.rhymes

import kotlin.time.Clock
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IosFolderRow(val item: BackupCollectionItem, val song: CatalogSong?, val chart: CatalogChart?) {
    val id get() = item.id
}

class IosFolderSummary(val folder: BackupCollection, val count: Int, val previews: List<IosFolderRow>)

object IosCollections {
    private fun now() = Clock.System.now().toEpochMilliseconds()
    private fun id() = Uuid.random().toString()

    fun add(data: Library, source: SharedFolder, folderId: String) = data.addFolder(source, folderId, now(), ::id)

    @Throws(Exception::class)
    fun name(data: Library, game: Game, folderId: String?, text: String): Library {
        val name = text.trim()
        val folders = data.collections[game].orEmpty()
        require(name.isNotEmpty() && name.length <= 200 && folders.none { it.id != folderId && it.name == name })
        if (folderId == null) return add(data, SharedFolder(game, name, emptyList()), id())
        require(folders.any { it.id == folderId })
        val updated = folders.map { if (it.id == folderId) it.copy(name = name, updatedAt = now()) else it }
        return data.copy(collections = data.collections + (game to updated))
    }

    fun remove(data: Library, game: Game, folderId: String, itemId: String?) =
        data.removeFromFolder(game, folderId, itemId, now())

    @Throws(Exception::class)
    suspend fun share(data: Library, game: Game, folder: BackupCollection): String = withContext(Dispatchers.Default) {
        val charts = data.collectionItems[game].orEmpty().filter { it.collectionId == folder.id }
            .sortedBy { it.position }.map { SharedChart(it.songId, it.chartType, it.difficulty) }
        SongCollectionCodec.encode(SharedFolder(game, folder.name, charts))
    }

    @Throws(Exception::class)
    suspend fun decode(text: String): SharedFolder = withContext(Dispatchers.Default) { SongCollectionCodec.decode(text) }

    private fun BackupCollectionItem.resolve(song: CatalogSong?): IosFolderRow {
        val chart = song?.charts?.find { it.type.equals(chartType, true) && it.difficulty.equals(difficulty, true) }
        return IosFolderRow(this, song, chart)
    }

    @Throws(Exception::class)
    suspend fun summaries(data: Library, profile: Profile, catalog: InstalledCatalog?): List<IosFolderSummary> =
        withContext(Dispatchers.Default) {
            val songs = catalog?.songs?.get(profile.server).orEmpty().associateBy { it.id }
            val items = data.collectionItems[profile.game].orEmpty().groupBy { it.collectionId }
            data.collections[profile.game].orEmpty().sortedBy { it.sortIndex }.map { folder ->
                val entries = items[folder.id].orEmpty()
                val previews = entries.sortedBy { it.position }.asSequence().map { it.resolve(songs[it.songId]) }
                    .filter { it.song?.playable == true && it.song.imageName in catalog?.covers.orEmpty() }
                    .distinctBy { it.song?.imageName }.take(4).toList()
                IosFolderSummary(folder, entries.size, previews)
            }
        }

    @Throws(Exception::class)
    suspend fun browse(data: Library, profile: Profile, folderId: String, catalog: InstalledCatalog,
                       text: String, filters: CatalogFilters, sort: String, ascending: Boolean,
                       community: IosAliasIndex?): List<IosFolderRow> = withContext(Dispatchers.Default) {
        val songs = catalog.songs[profile.server].orEmpty().associateBy { it.id }
        val favorites = data.favorites[profile.game].orEmpty()
        val query = CatalogSearch.prepare(text)
        val rows = data.collectionItems[profile.game].orEmpty().filter { it.collectionId == folderId }
            .sortedBy { it.position }.map { it.resolve(songs[it.songId]) }.filter { row ->
                val song = row.song
                val item = row.item
                if (song == null || row.chart == null) {
                    !filters.playableOnly && !filters.hideDeleted && filters.categories.isEmpty() && filters.versions.isEmpty() &&
                        (!filters.favoritesOnly || item.songId in favorites) &&
                        (filters.types.isEmpty() || item.chartType.lowercase() in filters.types) &&
                        (filters.difficulties.isEmpty() || item.difficulty.lowercase() in filters.difficulties) &&
                        CatalogSearch.matchesFields(listOf(item.songId, item.chartType, item.difficulty), query)
                } else filters.matches(song, favorites, row.chart) && (query.normalized.isEmpty() ||
                    CatalogSearch.matches(song, catalog.aliasIndex.aliasesFor(song, catalog.aliases) +
                        community?.aliases(catalog, song).orEmpty(), query))
            }
        rows.catalogOrder(profile.game, sort, ascending, { it.song }, { it.song?.title ?: it.item.songId },
            { it.chart?.constant ?: it.chart?.filterLevel })
    }
}
