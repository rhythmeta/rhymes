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
        val fields = buildList {
            add(song.title)
            song.searchDisplayTitle()?.let { if (it != song.title) add(it) }
            add(song.artist)
            if (song.id != song.title) add(song.id)
            aliases.forEach { if (it.isNotBlank()) add(it) }
            song.charts.forEach { chart ->
                chart.designer?.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        if (fields.any { it.matchesQuery(query) }) return true
        return song.charts.any { chart ->
            val id = chart.providerId
            id != null && id > 0 && id.toString() == query.normalized
        }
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

    private fun CatalogSong.searchDisplayTitle(): String? {
        val markers = charts.filter { it.type.equals("we", ignoreCase = true) }
            .map { it.difficulty.trim().removeSurrounding("【", "】").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (markers.isEmpty()) return null
        val prefix = markers.joinToString(separator = "][", prefix = "[", postfix = "]")
        return if (title.startsWith(prefix)) title else "$prefix $title"
    }
}

/**
 * Shared alias lookup for catalog search. WORLD'S END and UTAGE charts are separate catalog
 * rows in the old clients; their base song's aliases must also match the special chart.
 */
class CatalogSearchIndex(
    songs: Iterable<CatalogSong>,
    aliases: Map<String, List<String>>,
) {
    private val aliasesBySongId: Map<String, List<String>>

    init {
        val rows = songs.distinctBy { it.id }
        val aliasesByBaseTitle = mutableMapOf<String, MutableList<String>>()
        for (song in rows) {
            val values = aliases[song.id].orEmpty()
            if (values.isEmpty()) continue
            val target = aliasesByBaseTitle.getOrPut(song.baseTitleKey()) { mutableListOf() }
            values.forEach { alias -> if (target.none { it.equals(alias, ignoreCase = true) }) target.add(alias) }
        }
        aliasesBySongId = rows.associate { song ->
            val own = aliases[song.id].orEmpty()
            if (!song.isSpecialChart()) {
                song.id to own
            } else {
                val merged = own.toMutableList()
                aliasesByBaseTitle[song.baseTitleKey()].orEmpty().forEach { alias ->
                    if (merged.none { it.equals(alias, ignoreCase = true) }) merged.add(alias)
                }
                song.id to merged
            }
        }
    }

    fun aliasesFor(song: CatalogSong): List<String> = aliasesBySongId[song.id].orEmpty()

    fun matches(song: CatalogSong, query: SearchQuery): Boolean =
        CatalogSearch.matches(song, aliasesFor(song), query)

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
