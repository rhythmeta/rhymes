package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IosRelatedSong(val ref: CollectibleSong, val song: CatalogSong?, val preferredType: String?)

object IosCollectibles {
    @Throws(Exception::class)
    suspend fun localVoice(store: CollectibleVoiceStore, voice: ChuniVoice) = store.localVoice(voice)

    fun related(catalog: InstalledCatalog?, item: Collectible) =
        item.relatedItems(catalog?.collectibles.orEmpty())

    fun hasItems(catalog: InstalledCatalog) = catalog.collectibles.isNotEmpty()

    suspend fun search(catalog: InstalledCatalog?, query: CollectibleQuery) =
        withContext(Dispatchers.Default) { query.filter(catalog?.collectibles.orEmpty()) }

    suspend fun linked(catalog: InstalledCatalog?, ref: CollectibleSong) =
        withContext(Dispatchers.Default) { ref.linkedItems(catalog?.collectibles.orEmpty(), catalog?.ongekiSongs != null) }

    suspend fun songs(catalog: InstalledCatalog?, server: Server, item: Collectible) =
        withContext(Dispatchers.Default) {
            catalog.collectibleSongs(item, server).map { (ref, match) ->
                IosRelatedSong(ref, match?.first, match?.second)
            }
        }

    fun selected(item: Collectible, profile: Profile, variant: ChuniIllustration?): Boolean {
        if (item.kind == "trophy") return profile.trophyId == item.id && profile.title == item.name
        val appearance = profile.previewAppearance ?: ChuniPreviewAppearance()
        return appearance == appearance.withItem(item, variant)
    }

    fun applying(item: Collectible, profile: Profile, file: String?, variant: ChuniIllustration?): Profile {
        if (profile.game == Game.CHUNITHM) return when (item.kind) {
            "trophy" -> profile.copy(title = item.name, trophyId = item.id)
            else -> profile.copy(previewAppearance = (profile.previewAppearance ?: ChuniPreviewAppearance()).withItem(item, variant))
        }
        require(profile.game == Game.MAIMAI || profile.game == Game.ONGEKI && item.kind == "title")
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
