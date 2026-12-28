package org.rhythmeta.rhymes

import kotlin.time.Clock

class WahlapException(val code: String) : Exception(code)

data class WahlapScore(
    val title: String,
    val difficulty: Int,
    val score: Int,
    val clear: String?,
    val fullCombo: String?,
    val fullChain: String?,
)

data class WahlapPayload(val fetched: Int, val scores: List<WahlapScore>)

class WahlapImportResult(val summary: ImportSummary, val skippedTitles: List<String>)

/** 通过未知曲库版本匹配后，交由 [ScoreBatch] 合并；未匹配标题保留给页面展示。 */
class WahlapBatch internal constructor(
    private val scores: ScoreBatch,
    val skippedTitles: List<String>,
) {
    fun merge(library: Library): Pair<Library, ImportSummary> = scores.merge(library)
}

/**
 * 华立（Wahlap）国服 NET 以 HTML 返回每个难度的最佳成绩，不包含游玩时间。
 * 解析只关注 `musiclist_box` 块里的标题、最高分和灯牌图标。
 */
object WahlapImportPolicy {
    val PAGE_NAMES = listOf("basic", "advanced", "expert", "master", "ultima", "worldsEnd")

    fun isEligible(server: Server?) = server == Server.CN

    fun isEligible(profile: Profile?) =
        profile != null && profile.game == Game.CHUNITHM && isEligible(profile.server)

    fun decode(pages: Map<String, String>): WahlapPayload {
        val scores = PAGE_NAMES.flatMapIndexed { difficulty, name ->
            val page = pages[name] ?: throw WahlapException("invalid_response")
            decodePage(page, difficulty)
        }
        return WahlapPayload(scores.size, scores)
    }

    fun batch(
        payload: WahlapPayload,
        profile: Profile,
        catalog: InstalledCatalog,
        version: String,
    ): WahlapBatch {
        if (!isEligible(profile)) throw WahlapException("profile_ineligible")
        if (catalog.songs[Server.CN].orEmpty().isEmpty()) throw WahlapException("catalog_empty")
        val matcher = ChartMatcher(profile, catalog, version)
        val now = Clock.System.now().toEpochMilliseconds()
        val plays = mutableListOf<Play>()
        val skippedTitles = mutableListOf<String>()
        for ((title, difficulty, score, clear, fullCombo, fullChain) in payload.scores) {
            val level = levels.getOrNull(difficulty) ?: continue
            val worldEnd = if (difficulty == 5) worldEndTitle.matchEntire(title.trim()) else null
            val baseTitle = worldEnd?.groupValues?.get(3) ?: title
            val tag = worldEnd?.let { match -> match.groupValues[1].ifEmpty { match.groupValues[2] } }
            val (song, chart) = matcher.match(baseTitle, level, tag) ?: run {
                skippedTitles += "$title [${PAGE_NAMES[difficulty]}]"
                continue
            }
            val combo = when {
                score == 1_010_000 -> "AJC"
                else -> fullCombo?.lowercase()?.let { value ->
                    when (value) {
                        "alljusticecritical" -> "AJC"
                        "alljustice" -> "AJ"
                        "fullcombo" -> "FC"
                        else -> null
                    }
                }
            }
            val sync = fullChain?.lowercase()?.let { value ->
                when (value) {
                    "fullchain3" -> "彩 FC"
                    "fullchain" -> "铂 FC"
                    "fullchain2" -> "金 FC"
                    else -> null
                }
            }
            val clearValue = clear?.uppercase()?.takeIf { it in clearNames } ?: "FAILED"
            plays += Play(
                profileId = profile.id,
                title = song.title,
                difficulty = level,
                chartType = "",
                constant = chart.constant?.takeIf { it in 1.0..20.0 } ?: 0.0,
                isNew = song.version?.let { catalog.versions.badge(profile.game, it) } == version,
                result = ResultValue.Chuni(score),
                playedAt = now,
                songId = song.id,
                combo = combo,
                sync = sync,
                clear = clearValue,
                chartKey = chart.key(song.id, profile.game),
                bestOnly = true,
            )
        }
        return WahlapBatch(ScoreBatch(profile, payload.fetched, plays), skippedTitles)
    }

    private fun decodePage(page: String, difficulty: Int): List<WahlapScore> {
        val starts = boxStart.findAll(page).map { it.range.first }.toList()
        // 正常难度页总会列出谱面（无论是否游玩）。登录墙、维护页等都不是成绩页。
        if (starts.isEmpty()) throw WahlapException("invalid_response")
        return starts.mapIndexedNotNull { index, start ->
            // 每个谱面位于独立 form 中；截到 form 结尾，避免页面尾部杂项图标干扰。
            val formEnd = page.indexOf("</form>", start).takeIf { it >= 0 } ?: page.length
            val block = page.substring(start, minOf(starts.getOrNull(index + 1) ?: page.length, formEnd))
            val title = titleText(block, difficulty) ?: return@mapIndexedNotNull null
            val score = highScore(block) ?: return@mapIndexedNotNull null
            val icons = iconName.findAll(block).map { it.groupValues[1].lowercase() }.toSet()
            WahlapScore(
                title = title,
                difficulty = difficulty,
                score = score,
                // 有成绩却没有通关图标，按 HARD 等 gauge 失败处理。
                clear = clearIcons.firstOrNull { it in icons } ?: "failed",
                fullCombo = when {
                    score == 1_010_000 -> "alljusticecritical"
                    else -> comboIcons.firstOrNull { it in icons }
                },
                fullChain = chainIcons.firstOrNull { it in icons },
            )
        }
    }

    private fun titleText(block: String, difficulty: Int): String? {
        val pattern = if (difficulty == 5) worldsEndTitlePattern else musicTitle
        val inner = pattern.find(block)?.groupValues?.get(1) ?: return null
        return decodeEntities(stripTags(inner)).replace(Regex("\\s+"), " ").trim()
            .takeIf(String::isNotBlank)
    }

    private fun highScore(block: String): Int? {
        val inner = highScoreElement.find(block)?.groupValues?.get(1) ?: return null
        val digits = scoreNumber.find(stripTags(inner))?.value ?: return null
        return digits.replace(",", "").toIntOrNull()?.takeIf { it in 0..1_010_000 }
    }

    private fun stripTags(html: String): String = html
        .replace(Regex("(?i)<br\\s*/?>"), " ")
        .replace(Regex("<[^>]*>"), "")

    private fun decodeEntities(text: String): String = entity.replace(text) { match ->
        val body = match.groupValues[1]
        when {
            body.startsWith("#x", true) -> codePoint(body.drop(2).toIntOrNull(16)) ?: match.value
            body.startsWith("#") -> codePoint(body.drop(1).toIntOrNull()) ?: match.value
            else -> namedEntities[body.lowercase()] ?: match.value
        }
    }

    private fun codePoint(code: Int?): String? = when {
        code == null || code !in 1..0x10FFFF || code in 0xD800..0xDFFF -> null
        code <= 0xFFFF -> code.toChar().toString()
        else -> {
            val offset = code - 0x10000
            buildString {
                append((0xD800 + (offset shr 10)).toChar())
                append((0xDC00 + (offset and 0x3FF)).toChar())
            }
        }
    }

    private val levels = listOf("BAS", "ADV", "EXP", "MAS", "ULT", "WE")
    private val clearNames = setOf("CATASTROPHY", "ABSOLUTE", "BRAVE", "HARD", "CLEAR", "FAILED")
    private val worldEndTitle = Regex("^(?:\\[([^]]+)]|【([^】]+)】)\\s*(.+)$")

    // 最强优先，与 HTML 灯牌以及 rhymes 的成绩模型一致。
    private val clearIcons = listOf(
        "catastrophy", "absolute", "brave", "hard", "clear", "failed",
    )
    private val comboIcons = listOf(
        "alljusticecritical", "alljustice", "fullcombo",
    )
    private val chainIcons = listOf(
        "fullchain3", "fullchain", "fullchain2",
    )
    private val namedEntities = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "copy" to "©", "reg" to "®", "trade" to "™",
        "hellip" to "…", "mdash" to "—", "ndash" to "–", "middot" to "·",
        "laquo" to "«", "raquo" to "»", "times" to "×", "divide" to "÷",
        "plusmn" to "±", "deg" to "°", "micro" to "µ", "para" to "¶",
        "sect" to "§", "yen" to "¥", "euro" to "€", "pound" to "£", "cent" to "¢",
    )

    private val boxStart = Regex("""class\s*=\s*"[^"]*\bmusiclist_box\b[^"]*"""")
    private val musicTitle = Regex(
        """class\s*=\s*"[^"]*\bmusic_title\b[^"]*"[^>]*>(.*?)</div>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val worldsEndTitlePattern = Regex(
        """class\s*=\s*"[^"]*\bmusiclist_worldsend_title\b[^"]*"[^>]*>(.*?)</div>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val highScoreElement = Regex(
        """class\s*=\s*"[^"]*\bplay_musicdata_highscore\b[^"]*"[^>]*>(.*?)</div>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val scoreNumber = Regex("""[0-9][0-9,]*""")
    private val iconName = Regex("""icon_([A-Za-z0-9]+)\.png""", RegexOption.IGNORE_CASE)
    private val entity = Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|[A-Za-z][A-Za-z0-9]+);""")
}
