package org.rhythmeta.rhymes.chuni

import org.rhythmeta.rhymes.*
import kotlinx.serialization.Serializable
import kotlin.math.max

@Serializable
data class ScanObservation(val field: String, val text: String, val confidence: Float, val box: ScanBox)

@Serializable
data class ScanFields(val title: String = "", val difficulty: String = "", val level: String = "", val score: String = "", val clear: String = "", val combo: String = "")

@Serializable
data class ScanChartCandidate(val songId: String, val title: String, val type: String, val difficulty: String, val level: String, val similarity: Double) {
    val key: String get() = "$songId:$type:$difficulty"
}

@Serializable
data class ScanReview(val fields: ScanFields, val parsedScore: Int?, val clear: String, val combo: String,
    val candidates: List<ScanChartCandidate>, val recommendedKey: String?)

/** OCR parsing and chart identity rules are shared by both native clients. */
object ScoreScanner {
    fun fields(observations: List<ScanObservation>): ScanFields {
        val text = observations.groupBy { it.field }.mapValues { (_, v) -> v.maxBy { it.confidence }.text.trim() }
        return ScanFields(text["title"].orEmpty(), text["difficulty"].orEmpty(), text["level"].orEmpty(),
            text["score"].orEmpty(), text["clear"].orEmpty(), text["combo"].orEmpty())
    }

    fun parseScore(raw: String): Int? {
        val text = fold(raw).replace('O', '0').replace('o', '0')
        val values = Regex("(?<![0-9])[0-9](?:[0-9,，. ]*[0-9])?(?![0-9])").findAll(text)
            .map { match -> match.value.filter(Char::isDigit).toIntOrNull() }.toList()
        return values.singleOrNull()?.takeIf({ it in 0..1_010_000 })
    }

    fun difficulty(raw: String): String? {
        val text = fold(raw).uppercase().filter(Char::isLetterOrDigit)
        return when {
            text.contains("WORLD") || text == "WE" -> "we"
            text.contains("ULTIMA") || text.contains("究极") || text.contains("究極") -> "ultima"
            text.contains("MASTER") || text.contains("大师") || text.contains("大師") -> "master"
            text.contains("EXPERT") || text.contains("专家") || text.contains("專家") -> "expert"
            text.contains("ADVANCED") -> "advanced"
            text.contains("BASIC") -> "basic"
            else -> null
        }
    }

    fun attribute(raw: String): String = fold(raw).trim().removeSurrounding("【", "】").removeSurrounding("[", "]")
        .filterNot { it.isWhitespace() || it in "☆★" }
        // Multilingual recognition can emit the simplified form of a Japanese WE attribute.
        .map { when (it) { '时' -> '時'; '击' -> '撃'; '觉', '覺' -> '覚'; '弹', '彈' -> '弾'; '两', '兩' -> '両'; '噓' -> '嘘'; else -> it } }.joinToString("")

    fun review(catalog: ScanCatalog, fields: ScanFields): ScanReview {
        val diff = difficulty(fields.difficulty)
        val title = titleKey(fields.title)
        val level = attribute(fields.level)
        val row = IntArray(title.length + 1)
        val candidates = if (title.isEmpty()) emptyList() else catalog.entries.flatMap { entry ->
            val song = entry.song
            val similarity = entry.similarity(title, row)
            if (similarity < 0.42) emptyList() else song.charts.filter { sheet ->
                when {
                    diff == "we" -> sheet.type.equals("we", true) && (level.isEmpty() || attribute(sheet.difficulty) == level)
                    diff != null -> !sheet.type.equals("we", true) && sheet.difficulty.equals(diff, true)
                    else -> true
                }
            }.map { sheet ->

                ScanChartCandidate(song.id, song.title, sheet.type, sheet.difficulty, sheet.levelLabel.orEmpty(), similarity)
            }
        }.distinctBy { it.key }.sortedWith(compareByDescending<ScanChartCandidate> { it.similarity }.thenBy { it.key }).take(12)
        val exact = candidates.filter { it.similarity == 1.0 }
        return ScanReview(fields, parseScore(fields.score), clear(fields.clear), combo(fields.combo), candidates,
            exact.singleOrNull()?.key)
    }

    /** Resolve a scanner card without a separate chart picker. Ambiguous frames keep scanning. */
    fun automaticMatch(review: ScanReview): ScanChartCandidate? {
        val difficulty = difficulty(review.fields.difficulty) ?: return null
        if (difficulty == "we" && attribute(review.fields.level).isEmpty()) return null
        review.candidates.firstOrNull { it.key == review.recommendedKey }?.let { return it }
        val best = review.candidates.firstOrNull() ?: return null
        if (best.similarity < 0.65) return null
        val runnerUp = review.candidates.getOrNull(1)
        if (runnerUp != null && best.similarity - runnerUp.similarity < 0.1) return null
        return best
    }

    private fun clear(raw: String): String {
        val text = fold(raw).uppercase().filter(Char::isLetterOrDigit)
        return when {
            "FAILED" in text || "失败" in text || "失敗" in text -> "failed"
            "CLEAR" in text || "通关" in text || "通關" in text -> "clear"
            else -> ""
        }
    }
    private fun combo(raw: String): String {
        val text = fold(raw).uppercase().filter(Char::isLetterOrDigit)
        return when {
            "AJC" in text || "ALLJUSTICECRITICAL" in text -> "alljusticecritical"
            "ALLJUSTICE" in text || "全正义" in text || "全正義" in text || text == "AJ" -> "alljustice"
            "FULLCOMBO" in text || "全连" in text || "全連" in text || text == "FC" -> "fullcombo"
            else -> ""
        }
    }
    private fun fold(raw: String): String = buildString(raw.length) {
        for (c in raw) append(if (c in '！'..'～') (c.code - 0xfee0).toChar() else c)
    }
    internal fun titleKey(raw: String): String = fold(raw).lowercase().filter(Char::isLetterOrDigit)
}

class ScanCatalog(val songs: List<CatalogSong>, val aliases: Map<String, List<String>>) {
    internal class Entry(val song: CatalogSong, aliases: List<String>) {
        private val keys = (listOf(song.title) + aliases).map(ScoreScanner::titleKey).distinct()
        fun similarity(title: String, row: IntArray): Double = keys.maxOf { key ->
            if (title == key) 1.0 else 1.0 - editDistance(key, title, row).toDouble() / max(key.length, title.length)
        }
    }

    internal val entries by lazy { songs.map { Entry(it, aliases[it.id].orEmpty()) } }
}
