package org.rhythmeta.rhymes

/** Conservative matching: exact title, difficulty and note count, with no fuzzy fallback. */
internal class AstroDxSheetMatcher(songs: List<CatalogSong>, private val nfkc: (String) -> String) {
    private val songsByTitle = songs.groupBy { normalize(it.title) }


    fun match(score: AstroDxScore): Pair<CatalogSong, CatalogChart>? {
        val difficulty = difficulties[score.difficultyId]
        if (difficulty == null && score.difficultyId != 7) return null
        val title = normalize(score.title)
        val hints = typeTag.findAll("$title ${normalize(score.path)}").map {
            if (it.groupValues[1] == "dx") "dx" else "std"
        }.toSet()
        if (hints.size > 1) return null
        var cleaned = typeTag.replace(title, "").trim()
        val utageTag = if (score.difficultyId == 7) utagePrefix.find(cleaned)?.groupValues?.get(1) else null
        if (utageTag != null) cleaned = utagePrefix.replaceFirst(cleaned, "").trim()
        val candidates = songsByTitle[cleaned].orEmpty().flatMap { song -> song.charts.map { song to it } }
            .filter { (_, sheet) ->
                sheet.notes?.total == score.totalNotes && if (score.difficultyId == 7) {
                    sheet.type.equals("utage", ignoreCase = true) &&
                        (utageTag == null || normalizeUtage(sheet.difficulty) == utageTag)
                } else {
                    sheet.type in setOf("std", "standard", "dx") &&
                        sheet.level() == difficulty &&
                        (hints.isEmpty() || (if (sheet.type == "standard") "std" else sheet.type) in hints)
                }
            }
        return candidates.singleOrNull()
    }

    private fun normalize(value: String) = nfkc(value).trim().lowercase()
    private fun normalizeUtage(value: String) = nfkc(value).filter(Char::isLetterOrDigit)

    private companion object {
        val difficulties = mapOf(2 to "BAS", 3 to "ADV", 4 to "EXP", 5 to "MAS", 6 to "Re:M")
        val typeTag = Regex("\\[(dx|st|std)]")
        val utagePrefix = Regex("^(?:\\[|【)([宴光星協耐蛸習蔵回覚逆速遅舞狂跳撫滑割弾技音傾？疑嘘])(?:]|】)")
    }
}
