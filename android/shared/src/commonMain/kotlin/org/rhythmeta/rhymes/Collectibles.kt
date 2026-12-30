package org.rhythmeta.rhymes

import io.ktor.http.Url
import kotlinx.serialization.Serializable

object MaiPresetAvatar {
    fun url(id: Int) = "$MAI_ASSETS/collections/icon/$id.png"

    // Extract the numeric ID only. Always resolve artwork on our current asset host.
    fun fromUrl(value: String): Int? {
        if (!value.startsWith("https://")) return null
        val uri = runCatching { Url(value) }.getOrNull() ?: return null
        val path = uri.encodedPath
        val directory = path.substringBeforeLast('/')
        val known = (uri.host == "assets2.lxns.net" && directory == "/maimai/icon") ||
            directory.endsWith("/lxns-icons") ||
            (uri.host == Url(MAI_ASSETS).host && directory.endsWith("/collections/icon"))
        if (!known) return null
        return path.substringAfterLast('/').removeSuffix(".png").toIntOrNull()?.takeIf { it > 0 }
    }

    // URL-only presets share collectible artwork. Local copies use icon-<id>-<uuid>.png.
    fun reference(id: Int) = "icon-$id-preset.png"

    fun fromFile(name: String?): Int? {
        if (name == null || !name.startsWith("icon-")) return null
        return name.removePrefix("icon-").substringBefore('-').toIntOrNull()?.takeIf { it > 0 }
    }
}

@Serializable
class Collectible(
    val kind: String, val id: Int, val name: String = "", val rare: String? = null,
    val image: String? = null, val condition: String? = null, val genre: String? = null,
    val description: String? = null, val translations: Map<String, CollectibleTranslation> = emptyMap(),
    val songs: List<CollectibleSong> = emptyList(), val chuni: ChuniExtras? = null,
) {
    val isTitle get() = kind == "title" || kind == "trophy"
    val filterTier get() = if (kind != "trophy") rare else when {
        condition?.contains("ALL JUSTICE") == true && rare in setOf("1", "2", "4", "6", "8") -> "aj"
        rare in setOf("13", "14", "15", "16", "17") -> "character"
        rare in setOf("18", "19", "20", "23") -> "version"
        rare in setOf("0", "1", "2", "3", "5", "7") -> "normal"
        else -> "other"
    }
    val key get() = "$kind/$id"
    val imageUrl: String? get() {
        if (kind == "characters" && id == PREVIEW_PENGUIN_ID) return PREVIEW_PENGUIN_IMAGE
        if (kind in chuniCollectibleKinds) return chuniImageUrl(kind, image)
        val extension = if (kind == "icon") "png" else "webp"
        return if (image == "$key.$extension" && kind in collectibleKinds) "$MAI_ASSETS/collections/$image" else null
    }

    fun descriptionText(translation: CollectibleTranslation? = null) =
        listOf(description to translation?.description, genre to translation?.genre)
            .filter { (source, _) -> !source.isNullOrBlank() && source != "ALL" && source != condition }
            .distinctBy { it.first }
            .mapNotNull { (source, localized) -> localized?.takeIf { it.isNotBlank() } ?: source }
            .distinct().joinToString("\n")

    fun relatedSongs(): List<CollectibleSong> {
        if (kind == "trophy" || songs.isNotEmpty()) return songs
        val source = condition ?: return emptyList()
        var start = 0
        return chartMarker.findAll(source).mapNotNull { marker ->
            val title = source.substring(start, marker.range.first).trim()
            start = marker.range.last + 1
            if (title.isEmpty()) null else CollectibleSong(null, title,
                if (marker.groupValues[1] == "でらっくす") "dx" else "std")
        }.distinct().toList()
    }

    fun relatedItems(all: List<Collectible>): List<Collectible> {
        if (kind == "characters" || kind == "systemVoice" || kind == "mapIcon") {
            // Icons and voices have independent IDs. Match complete names, including
            // rank aliases, without merging unrelated editions of the same group.
            val characters = all.filter { it.kind == "characters" }
            val aliases = characters.asSequence().filter { !it.chuni?.variants.isNullOrEmpty() }
                .groupBy { it.name.substringBefore('／') }

            fun matches(character: Collectible, item: Collectible): Boolean {
                if (item.id == 99996 || item.name.isBlank()) return false
                if (item.kind == "mapIcon") {
                    if (item.id == 1) return false
                    // The anniversary icons have no corresponding anniversary portraits.
                    if (item.name.endsWith("／10周年")) {
                        return character.name == item.name || character.name == item.name.removeSuffix("／10周年")
                    }
                }
                val base = character.name.substringBefore('／')
                return item.name == character.name || item.name == base ||
                    aliases[base].orEmpty().any { source ->
                        source.chuni?.variants?.any { it.charaName == item.name } == true
                    }
            }
            return if (kind == "characters") {
                all.filter { (it.kind == "systemVoice" || it.kind == "mapIcon") && matches(this, it) }
            } else {
                characters.filter { matches(it, this) }.sortedByDescending { it.name == name }
            }
        }
        if (kind == "trophy") {
            val names = chuni?.characters ?: return emptyList()
            return all.filter { it.kind == "characters" && it.name in names }
        }
        if (kind != "title" || condition.isNullOrBlank()) return emptyList()
        return all.filter { item ->
            item.name.isNotEmpty() && item.name in condition && (item.kind == "partner" ||
                item.kind == "chara" && "覚醒" in condition &&
                Regex(Regex.escape(item.name) + "(?:のキャラクター)?を\\d+回覚醒").containsMatchIn(condition))
        }.sortedByDescending { it.id }
    }
}

@Serializable
class CollectibleTranslation(
    val name: String? = null, val condition: String? = null,
    val description: String? = null, val genre: String? = null, val illustrator: String? = null,
)

@Serializable
data class CollectibleSong(val id: Int?, val title: String, val chartType: String? = null)

val collectibleKinds = listOf("title", "icon", "plate", "frame", "chara", "partner")
private val chartMarker = Regex("""\[(でらっくす|スタンダード)](?:/|$)""")
private val blankNames = listOf("空白称号", "空白稱號", "空白の称号", "blank title", "未命名", "名称未登録", "unnamed")

data class CollectibleQuery(
    val kind: String = "title", val text: String = "", val rarity: String? = null,
    val byName: Boolean = false, val ascending: Boolean = false,
) {
    fun filter(items: List<Collectible>): List<Collectible> {
        val term = SearchTextNormalizer.normalize(text.trim())
        val exact = term.toIntOrNull()
        fun matches(value: String?) = value != null && term in SearchTextNormalizer.normalize(value)
        val filtered = items.filter { item ->
            if (item.kind != kind || item.isTitle && rarity != null && item.filterTier != rarity) return@filter false
            if (term.isEmpty()) return@filter text.isEmpty() || item.name.isNotEmpty() && item.name.isBlank()
            item.id == exact || term in item.id.toString() || matches(item.name) ||
                item.name.isBlank() && blankNames.any(::matches) || matches(item.condition) ||
                matches(item.description) || matches(item.genre) || matches(item.chuni?.illustrator) ||
                item.chuni?.variants?.any { matches(it.charaName) } == true ||
                item.chuni?.characters?.any(::matches) == true || item.translations.values.any {
                    matches(it.name) || matches(it.condition) || matches(it.description) || matches(it.genre) || matches(it.illustrator)
                }
        }
        val order = if (byName) {
            val names = filtered.associateWith { SearchTextNormalizer.normalize(it.name.trim()) }
            compareBy<Collectible> { names[it] }.thenBy { it.id }
        } else compareBy { it.id }
        return filtered.sortedWith(compareByDescending<Collectible> { it.id == exact }
            .thenBy { byName && it.name.isBlank() }.then(if (ascending) order else order.reversed()))
    }
}

private fun titleKey(title: String) = SearchTextNormalizer.normalize(title).filterNot(Char::isWhitespace)

fun CollectibleSong.linkedItems(items: List<Collectible>): List<Collectible> {
    val key = titleKey(title)
    return items.filter { item ->
        item.relatedSongs().any { song ->
            if (id != null && song.id != null) id == song.id else key.isNotEmpty() && titleKey(song.title) == key
        }
    }.sortedWith(compareBy<Collectible> { it.kind }.thenByDescending { it.id })
}

class CollectibleSongLookup(songs: List<CatalogSong>) {
    private val byTitle = songs.groupBy { titleKey(it.title) }
    private val byProvider = songs.flatMap { song ->
        song.charts.mapNotNull { chart -> chart.providerId?.takeIf { it > 0 }?.let { it to song } }
    }.groupBy({ it.first }, { it.second })

    fun resolve(ref: CollectibleSong): Pair<CatalogSong, String?>? {
        val candidates = byTitle[titleKey(ref.title)].orEmpty()
        val named = candidates.filter { it.title == ref.title }.ifEmpty { candidates }
        val identified = byProvider[ref.id].orEmpty().distinct()
        val song = named.singleOrNull()
            ?: named.intersect(identified.toSet()).singleOrNull()
            ?: named.singleOrNull { it.charts.any { chart -> chart.type == ref.chartType } }
            ?: identified.singleOrNull()?.takeIf { named.isEmpty() }
            ?: return null
        val chart = song.charts.firstOrNull { ref.id != null && it.providerId == ref.id }
            ?: song.charts.firstOrNull { it.type == ref.chartType }
        return song to chart?.scoreType(Game.MAIMAI)
    }
}
