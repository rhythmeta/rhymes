package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IosRelatedSong(val ref: CollectibleSong, val song: CatalogSong?, val preferredType: String?)

object IosCollectibles {
    fun hasItems(catalog: InstalledCatalog) = catalog.collectibles.isNotEmpty()

    suspend fun search(catalog: InstalledCatalog, query: CollectibleQuery) =
        withContext(Dispatchers.Default) { query.filter(catalog.collectibles) }

    suspend fun linked(catalog: InstalledCatalog, ref: CollectibleSong) =
        withContext(Dispatchers.Default) { ref.linkedItems(catalog.collectibles) }

    suspend fun songs(catalog: InstalledCatalog, server: Server, item: Collectible) =
        withContext(Dispatchers.Default) {
            val refs = item.relatedSongs()
            if (refs.isEmpty()) return@withContext emptyList()
            val lookup = CollectibleSongLookup(catalog.songs[server].orEmpty())
            refs.map { ref ->
                val match = lookup.resolve(ref)
                IosRelatedSong(ref, match?.first, match?.second)
            }
        }

    fun applying(item: Collectible, profile: Profile, file: String?): Profile {
        require(profile.game == Game.MAIMAI)
        return when (item.kind) {
            "title" -> profile.copy(title = item.name)
            "icon" -> profile.copy(avatarFile = requireNotNull(file))
            else -> error("Unsupported collectible")
        }
    }

    @Throws(Exception::class)
    suspend fun media(store: PartnerStore, id: Int, receive: (PartnerMedia) -> Unit) {
        // flowOn(IO) keeps file and network work off the SwiftUI callback's main actor.
        withContext(Dispatchers.Main) {
            store.media(id).collect { receive(it) }
        }
    }

    @Throws(Exception::class)
    suspend fun localFile(store: PartnerStore, asset: PartnerAsset) = store.localFile(asset)
}
