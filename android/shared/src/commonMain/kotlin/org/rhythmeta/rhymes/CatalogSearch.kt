package org.rhythmeta.rhymes

/** One normalized search query; prepare once and reuse for every song. */
data class SearchQuery(val normalized: String, val compact: String)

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
