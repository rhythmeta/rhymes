package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object IosConstants {
    @Throws(Exception::class)
    suspend fun load(catalog: InstalledCatalog, profile: Profile, library: Library) =
        withContext(Dispatchers.Default) { ConstantTable(catalog, profile, library.playsFor(profile.id)) }

    @Throws(Exception::class)
    suspend fun select(table: ConstantTable, filters: CatalogFilters, favorites: Set<String>, special: Boolean, scores: Boolean) =
        withContext(Dispatchers.Default) { table.select(filters, favorites, special, scores) }
}
