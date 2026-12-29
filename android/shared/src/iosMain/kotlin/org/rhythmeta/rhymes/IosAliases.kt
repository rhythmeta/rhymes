package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import kotlin.time.Clock

// Only public, fully synchronized rows are persisted. Personal submissions stay in memory.
@Serializable
class IosAliasSnapshot internal constructor(
    val rows: List<CommunityAliasSyncRow>,
    private val syncedAt: Long,
) {
    val fresh get() = Clock.System.now().toEpochMilliseconds() - syncedAt in 0L until 600_000L
    @kotlinx.serialization.Transient
    internal val names = rows.groupBy({ it.songIdentifier }, { it.aliasText })
}

class IosAliasCache(directory: String, private val game: Game) {
    private val fs = FileSystem.SYSTEM
    private val path = directory.toPath() / "community-aliases-${game.name.lowercase()}.json"

    @Throws(Exception::class)
    suspend fun read(): IosAliasSnapshot? = withContext(Dispatchers.Default) {
        if (!fs.exists(path)) return@withContext null
        val text = fs.source(path).buffer().use { it.readUtf8() }
        Json.decodeFromString(IosAliasSnapshot.serializer(), text)
    }

    @Throws(Exception::class)
    suspend fun refresh(client: IosCloud): IosAliasSnapshot = withContext(Dispatchers.Default) {
        val rows = client.approved(game)
        val snapshot = IosAliasSnapshot(rows, Clock.System.now().toEpochMilliseconds())
        val temp = path.parent!! / "${path.name}.tmp"
        try {
            val text = Json.encodeToString(IosAliasSnapshot.serializer(), snapshot)
            fs.sink(temp).buffer().use { it.writeUtf8(text) }
            fs.atomicMove(temp, path)
        } catch (_: okio.IOException) {
            // Keep the previous file and use the new data for this session.
            runCatching { fs.delete(temp) }
        }
        snapshot
    }
}

// Immutable so an in-flight catalog search keeps its own account's snapshot.
class IosAliasIndex(snapshot: IosAliasSnapshot?, personal: Map<String, List<String>>) {
    internal val names = snapshot?.names.orEmpty().toMutableMap().apply {
        personal.forEach { (id, own) -> this[id] = (this[id].orEmpty() + own).distinctBy(String::lowercase) }
    }

    fun aliases(catalog: InstalledCatalog, song: CatalogSong) = catalog.aliasIndex.aliasesFor(song, names)
}
