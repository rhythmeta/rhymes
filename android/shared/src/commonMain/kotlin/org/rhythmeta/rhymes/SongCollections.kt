@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
package org.rhythmeta.rhymes

import kotlin.io.encoding.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber

internal const val CollectionMaxRawSize = 1_000_000
internal expect fun deflateCollection(bytes: ByteArray, compress: Boolean): ByteArray

@Serializable
data class SharedChart(
    @ProtoNumber(1) val songId: String = "",
    @ProtoNumber(2) val chartType: String = "",
    @ProtoNumber(3) val difficulty: String = "",
)

// Fields 1 and 2 retain the MMD2 / CHMD1 layout. RHY requires an explicit game.
@Serializable
private data class CollectionMessage(
    @ProtoNumber(1) val name: String = "",
    @ProtoNumber(2) val entries: List<SharedChart> = emptyList(),
    @ProtoNumber(3) val game: String = "",
)

data class SharedFolder(val game: Game, val name: String, val entries: List<SharedChart>)

object SongCollectionCodec {
    private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    private val link = Regex("""(?:https://dash\.rhythmeta\.org/collection/|(?:maimaid|chunithmd|rhymes)://collection/)([^/?#]+)(?:[?#].*)?""", RegexOption.IGNORE_CASE)
    private val token = Regex("""(MMD2|CHMD1|RHY)\.([A-Za-z0-9_-]+={0,2})""")

    private fun CollectionMessage.normalized(): CollectionMessage {
        require(name.isNotBlank() && name.length <= 200 && entries.size <= 10_000)
        return copy(name = name.trim(), entries = entries.map {
            require(it.songId.isNotBlank() && it.songId.length <= 200)
            require(it.chartType.isNotBlank() && it.chartType.length <= 32)
            require(it.difficulty.isNotBlank() && it.difficulty.length <= 64)
            it.copy(chartType = it.chartType.lowercase(), difficulty = it.difficulty.lowercase())
        }.distinct())
    }

    fun encode(folder: SharedFolder): String {
        val message = CollectionMessage(folder.name, folder.entries, folder.game.name).normalized()
        val raw = ProtoBuf.encodeToByteArray(CollectionMessage.serializer(), message)
        require(raw.size <= CollectionMaxRawSize)
        return "RHY." + base64.encode(deflateCollection(raw, true))
    }

    @Throws(Exception::class)
    fun decode(text: String): SharedFolder {
        require(text.length <= 2_000_000)
        val input = text.filterNot(Char::isWhitespace)
        val code = link.matchEntire(input)?.groupValues?.get(1) ?: input
        val (_, prefix, data) = requireNotNull(token.matchEntire(code)).groupValues
        val compressed = base64.decode(data)
        require(compressed.size <= CollectionMaxRawSize + 1024)
        val message = ProtoBuf.decodeFromByteArray(CollectionMessage.serializer(),
            deflateCollection(compressed, false)).normalized()
        val game = when (prefix) {
            "MMD2" -> Game.MAIMAI
            "CHMD1" -> Game.CHUNITHM
            else -> Game.valueOf(message.game)
        }
        require(message.game.isEmpty() || message.game == game.name)
        return SharedFolder(game, message.name, message.entries)
    }
}

fun Library.addFolder(source: SharedFolder, id: String, now: Long, newId: () -> String): Library {
    val game = source.game
    val folders = collections[game].orEmpty()
    val names = folders.mapTo(mutableSetOf()) { it.name }
    var name = source.name
    var index = 2
    while (name in names) {
        val suffix = " (${index++})"
        name = source.name.take(200 - suffix.length) + suffix
    }
    val folder = BackupCollection(id, name, (folders.maxOfOrNull { it.sortIndex } ?: -1) + 1, now, now)
    val items = source.entries.mapIndexed { position, chart ->
        BackupCollectionItem(newId(), id, chart.songId, chart.chartType, chart.difficulty, position, now, now)
    }
    return copy(collections = collections + (game to folders + folder),
        collectionItems = collectionItems + (game to collectionItems[game].orEmpty() + items))
}

fun Library.removeFromFolder(game: Game, folderId: String, itemId: String?, now: Long): Library {
    val folders = collections[game].orEmpty().mapNotNull {
        when {
            it.id != folderId -> it
            itemId == null -> null
            else -> it.copy(updatedAt = now)
        }
    }
    val items = collectionItems[game].orEmpty().filterNot {
        it.collectionId == folderId && (itemId == null || itemId == it.id)
    }
    return copy(collections = collections + (game to folders), collectionItems = collectionItems + (game to items))
}

fun BackupCollectionItem.matchesChart(chart: SharedChart) = songId == chart.songId &&
    chartType.equals(chart.chartType, true) && difficulty.equals(chart.difficulty, true)

fun Library.setMembership(game: Game, folderId: String, chart: SharedChart, included: Boolean,
    now: Long, newId: () -> String): Library {
    val folders = collections[game].orEmpty()
    require(folders.any { it.id == folderId })
    val items = collectionItems[game].orEmpty()
    val existing = items.filter { it.collectionId == folderId }
    if (existing.any { it.matchesChart(chart) } == included) return this
    val next = if (included) items + BackupCollectionItem(newId(), folderId, chart.songId,
        chart.chartType, chart.difficulty, (existing.maxOfOrNull { it.position } ?: -1) + 1, now, now)
    else items.filterNot { it.collectionId == folderId && it.matchesChart(chart) }
    return copy(collections = collections + (game to folders.map { if (it.id == folderId) it.copy(updatedAt = now) else it }),
        collectionItems = collectionItems + (game to next))
}
