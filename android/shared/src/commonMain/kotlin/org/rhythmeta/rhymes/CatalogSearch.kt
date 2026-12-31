package org.rhythmeta.rhymes

/** One normalized search query; prepare once and reuse for every song. */
data class SearchQuery(val normalized: String, val compact: String)

private val utagePrefix = Regex("^\\s*(?:\\[[^\\]]+\\]|【[^】]+】|［[^］]+］)\\s*")
private val worldsEndPrefix = Regex("^\\s*\\(WE\\)\\s*", RegexOption.IGNORE_CASE)

/**
 * Song search matching modes shared by both clients:
 * normalized variant matching (traditional / simplified / JP variants / full-width),
 * whitespace-insensitive compact matching, aliases, artist, short song ids,
 * we-chart display titles, chart designer names and exact provider song ids.
 */
object CatalogSearch {
    fun prepare(raw: String): SearchQuery {
        val normalized = SearchTextNormalizer.normalize(raw).trim()
        return SearchQuery(normalized, normalized.filterNot(Char::isWhitespace))
    }

    fun matches(song: CatalogSong, aliases: Iterable<String>, query: SearchQuery): Boolean {
        if (query.normalized.isEmpty()) return true
        return song.searchFields.matches(query) || aliases.any { it.isNotBlank() && it.matchesQuery(query) }
    }

    fun matches(song: CatalogSong, aliases: Iterable<String>, raw: String): Boolean =
        matches(song, aliases, prepare(raw))

    /** Generic field matching for manually entered songs and score-query rows. */
    fun matchesFields(fields: Iterable<String>, query: SearchQuery): Boolean =
        query.normalized.isEmpty() || fields.any { it.matchesQuery(query) }

    fun matchesFields(fields: Iterable<String>, raw: String): Boolean =
        matchesFields(fields, prepare(raw))

    private fun String.matchesQuery(query: SearchQuery): Boolean {
        val normalized = SearchTextNormalizer.normalize(this).trim()
        if (normalized.contains(query.normalized)) return true
        if (query.compact.isEmpty()) return false
        val compact = if (normalized.any(Char::isWhitespace)) {
            normalized.filterNot(Char::isWhitespace)
        } else {
            normalized
        }
        return compact.contains(query.compact)
    }
}

internal fun CatalogSong.titleWithWorldsEndMarkers(): String {
    val markers = charts.filter { it.type.equals("we", ignoreCase = true) }
        .map { it.difficulty.trim().removeSurrounding("【", "】").trim() }
        .filter { it.isNotEmpty() }
        .distinct()
    if (markers.isEmpty()) return title
    val prefix = markers.joinToString(separator = "][", prefix = "[", postfix = "]")
    return if (title.startsWith(prefix)) title else "$prefix $title"
}

/** Resolve chart relationships once, independently of changing community aliases. */
class CatalogAliasIndex(songs: Iterable<CatalogSong>) {
    private val relatedIds: Map<String, List<String>>

    init {
        val rows = songs.distinctBy { it.id }
        val special = rows.filter { it.isSpecialChart() }.associate { it.id to it.baseTitleKey() }
        val groups = special.values.associateWith { mutableListOf<String>() }
        for (song in rows) {
            val key = special[song.id] ?: song.baseTitleKey()
            if (key.isNotEmpty()) groups[key]?.add(song.id)
        }
        relatedIds = special.mapValues { (id, key) -> groups.getValue(key).filterNot { it == id } }
    }

    fun aliasesFor(song: CatalogSong, aliases: Map<String, List<String>>): List<String> {
        val own = aliases[song.id].orEmpty()
        val related = relatedIds[song.id] ?: return own
        return (own + related.flatMap { aliases[it].orEmpty() })
            .map(String::trim).filter(String::isNotEmpty).distinctBy(String::lowercase)
    }

    private fun CatalogSong.isSpecialChart(): Boolean = charts.any {
        it.type.equals("we", ignoreCase = true) || it.type.contains("utage", ignoreCase = true)
    }

    private fun CatalogSong.baseTitleKey(): String {
        val special = isSpecialChart()
        val stripped = when {
            !special -> title
            charts.any { it.type.equals("we", ignoreCase = true) } -> worldsEndPrefix.replace(title, "")
            else -> utagePrefix.replace(title, "")
        }
        return SearchTextNormalizer.normalize(stripped).trim()
    }
}

// A normalized substring match also matches after whitespace removal.
internal class SongSearchFields(song: CatalogSong) {
    private val text = buildList {
        add(song.title)
        song.titleWithWorldsEndMarkers().takeIf { it != song.title }?.let(::add)
        add(song.artist)
        song.battle?.let { battle ->
            battle.character?.let { add(it) }
            battle.chapter?.let { add(it) }
            if (song.charts.any { it.level() == "LUN" }) add("LUNATIC")
        }
        add(song.id)
        for (chart in song.charts) {
            val name = chart.designer
            if (!name.isNullOrBlank() && name !in this) add(name)
        }
    }.map { CatalogSearch.prepare(it).compact }
    private val providers = buildList {
        for (chart in song.charts) {
            val id = chart.providerId ?: continue
            if (id > 0 && id !in this) add(id)
        }
    }.map { it.toString() }

    fun matches(query: SearchQuery) = text.any { query.compact in it } || query.normalized in providers
}

class CatalogSearchIndex(
    songs: Iterable<CatalogSong>,
    aliases: Map<String, List<String>>,
    index: CatalogAliasIndex = CatalogAliasIndex(songs),
) {
    private val aliasesBySongId = songs.associate { it.id to index.aliasesFor(it, aliases) }
    private val keys by lazy {
        aliasesBySongId.mapValues { (_, names) -> names.map { CatalogSearch.prepare(it).compact } }
    }

    fun aliasesFor(song: CatalogSong): List<String> = aliasesBySongId[song.id].orEmpty()

    fun matches(song: CatalogSong, query: SearchQuery): Boolean =
        query.normalized.isEmpty() || song.searchFields.matches(query) ||
            keys[song.id].orEmpty().any { query.compact in it }
}
