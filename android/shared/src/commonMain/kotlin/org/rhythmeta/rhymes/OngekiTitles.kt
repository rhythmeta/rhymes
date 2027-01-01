package org.rhythmeta.rhymes

// The original ONGEKI bundle carries trophy descriptions but no song references.
internal fun ongekiTitleSongs(condition: String): List<CollectibleSong> {
    val text = condition.trim().replace("\r", "")
    val type: String
    val titles = when {
        "\n/全難易度/FULLBELL/ALLBREAK" in text -> {
            type = "std"
            val songs = text.substringBefore("\n/全難易度")
            // A long subtitle may wrap onto a second line. Multi-song awards list an artist per line.
            if (songs.lines().all { " - " in it }) songs.lines() else listOf(songs.replace("\n", ""))
        }
        "\n/LUNATIC/" in text -> {
            type = "lun"
            listOf(text.substringBefore("\n/LUNATIC/").replace("\n", ""))
        }
        text.endsWith("を\n30回プレイ") -> {
            type = "std"
            listOf(text.removeSuffix("を\n30回プレイ"))
        }
        text.startsWith("オンゲキ楽曲の豆知識") && "\n楽曲「" in text && text.endsWith("」のジャンル名です") -> {
            type = ""
            text.substringAfter("\n楽曲「").removeSuffix("」のジャンル名です").split("」「")
        }
        else -> return emptyList()
    }
    return titles.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        .map { CollectibleSong(null, it, type.ifEmpty { null }) }
}

private fun songKey(value: String) = SearchTextNormalizer.normalize(value)
    .replace("…", "...").replace('’', '\'').filterNot(Char::isWhitespace)

internal class OngekiSongLookup(songs: List<CatalogSong>) {
    private val named = songs.groupBy { songKey(it.title) }

    fun resolve(ref: CollectibleSong): CatalogSong? {
        fun candidates(name: String) = named[songKey(name)].orEmpty().filter { song ->
            ref.chartType == null || song.charts.any { it.type == ref.chartType }
        }
        val exact = candidates(ref.title)
        if (exact.isNotEmpty()) {
            return exact.singleOrNull() ?: exact.singleOrNull { song -> song.charts.any { it.type == "std" } }
        }
        // Check the full name first, since solo versions include a hyphen in the song title.
        if (" - " !in ref.title) return null
        val artist = songKey(ref.title.substringAfterLast(" - "))
        return candidates(ref.title.substringBeforeLast(" - ")).singleOrNull { songKey(it.artist).startsWith(artist) }
    }
}
