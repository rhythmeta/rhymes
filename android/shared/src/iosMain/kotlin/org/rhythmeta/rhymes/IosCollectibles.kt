package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IosRelatedSong(val ref: CollectibleSong, val song: CatalogSong?, val preferredType: String?)

class IosChuniIndex internal constructor(records: List<Collectible>) {
    private val penguin = Collectible("characters", PREVIEW_PENGUIN_ID, "何意味？")
    internal val items = records.filterNot { it.kind == penguin.kind && it.id == penguin.id } + penguin
    private val byKey = items.associateBy { it.key }
    fun translation(key: String, language: String) = byKey[key]?.translations?.get(language)
    private val titles = records.filter { it.kind == "trophy" && it.image != null }.associateBy { it.name.lowercase() }
    fun trophy(name: String) = titles[name.lowercase()]
}

object IosCollectibles {
    fun builtins() = IosChuniIndex(emptyList())

    @Throws(Exception::class)
    suspend fun load(store: ChuniCollectibleStore, receive: (IosChuniIndex) -> Unit) {
        withContext(Dispatchers.Main) {
            store.records().collect { records ->
                receive(withContext(Dispatchers.Default) { IosChuniIndex(records) })
            }
        }
    }

    @Throws(Exception::class)
    suspend fun localVoice(store: ChuniCollectibleStore, voice: ChuniVoice) = store.localVoice(voice)

    @Throws(Exception::class)
    suspend fun previewTrophy(store: ChuniCollectibleStore, profile: Profile) = store.previewTrophy(profile)

    fun related(catalog: InstalledCatalog?, index: IosChuniIndex?, item: Collectible) =
        item.relatedItems(index?.items ?: catalog?.collectibles.orEmpty())

    fun hasItems(catalog: InstalledCatalog) = catalog.collectibles.isNotEmpty()

    suspend fun search(catalog: InstalledCatalog?, index: IosChuniIndex?, query: CollectibleQuery) =
        withContext(Dispatchers.Default) { query.filter(index?.items ?: catalog?.collectibles.orEmpty()) }

    suspend fun linked(catalog: InstalledCatalog?, index: IosChuniIndex?, ref: CollectibleSong) =
        withContext(Dispatchers.Default) { ref.linkedItems(index?.items ?: catalog?.collectibles.orEmpty()) }

    suspend fun songs(catalog: InstalledCatalog?, server: Server, item: Collectible) =
        withContext(Dispatchers.Default) {
            val refs = item.relatedSongs()
            if (refs.isEmpty()) return@withContext emptyList()
            val lookup = CollectibleSongLookup(catalog?.songs?.get(server).orEmpty())
            refs.map { ref ->
                val match = lookup.resolve(ref)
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
