package org.rhythmeta.rhymes

enum class PlateGoal(val label: String, val requirement: String) {
    KIWAMI("极", "FC 或以上"), SHO("将", "SSS 或以上"), SHIN("神", "AP 或以上"), MAIMAI("舞舞", "FDX 或以上"),
    SPIRIT("Spirit", "S 或以上"), TRIBUTE("Tribute", "SSS 或以上"), LEGEND("Legend", "AJ 或以上"), FOREVER("Forever", "金 FC 或以上"),
    ABFB("AB + FB", "AB + FB"), AB("AB", "AB"), FB("FB", "FB");

    companion object {
        fun defaultFor(game: Game) = when (game) {
            Game.MAIMAI -> SHO
            Game.CHUNITHM -> SPIRIT
            Game.ONGEKI -> ABFB
        }
    }

    fun marker(play: Play?): String? {
        if (play == null) return null
        return when (this) {
            KIWAMI -> play.combo?.takeIf { it == "FC" || it == "FC+" || it == "AP" || it == "AP+" }
            SHO -> (play.result as? ResultValue.Mai)?.takeIf { it.achievement >= 100.0 }?.rank?.name
            SHIN -> play.combo?.takeIf { it == "AP" || it == "AP+" }
            MAIMAI -> play.sync?.takeIf { it == "FDX" || it == "FDX+" }
            SPIRIT, TRIBUTE -> (play.result as? ResultValue.Chuni)
                ?.takeIf { it.score >= (if (this == SPIRIT) 975000 else 1007500) }?.rank?.name
            LEGEND -> play.combo?.takeIf { it == "AJ" || it == "AJC" }
            AB -> play.combo?.takeIf { it == "AB" || it == "AB+" }
            FB -> play.sync?.takeIf { it == "FB" }
            ABFB -> if (AB.marker(play) != null && FB.marker(play) != null) "ABFB" else null
            FOREVER -> play.sync?.takeIf { it == "金 FC" || it == "铂 FC" || it == "彩 FC" }
        }
    }
}

private val baseDifficulties = listOf("BAS", "ADV", "EXP", "MAS")
private val difficultyOptions = listOf("") + baseDifficulties
private val maiGoals = listOf(PlateGoal.KIWAMI, PlateGoal.SHO, PlateGoal.SHIN, PlateGoal.MAIMAI)
private val chuniGoals = listOf(PlateGoal.SPIRIT, PlateGoal.TRIBUTE, PlateGoal.LEGEND, PlateGoal.FOREVER)

private val ongekiGoals = listOf(PlateGoal.ABFB, PlateGoal.AB, PlateGoal.FB)

// Only released special plates. The bundle groups the three bright MEMORY Acts together.
// https://info-ongeki.sega.jp/7412/ and https://info-ongeki.sega.jp/12225/
private val ongekiPlates = linkedMapOf(
    "オンゲキ" to "桜撃", "オンゲキ PLUS" to "進撃",
    "SUMMER" to "夏撃", "SUMMER PLUS" to "波撃",
    "R.E.D." to "赤撃", "R.E.D. PLUS" to "皇撃", "bright" to "輝撃",
    "bright MEMORY Act.1" to "耀撃", "bright MEMORY Act.2" to "閃撃",
    "bright MEMORY Act.3" to "想撃", "Re:Fresh Act.1" to "爽撃",
)

private fun CatalogSong.ongekiPlateVersion(): String? {
    if (category == "ボーナストラック") return null
    return when (originalVersion) {
        "bright MEMORY" -> {
            val date = releaseDate ?: return null
            when {
                date < "2022-08-04" -> "bright MEMORY Act.1"
                date < "2024-03-07" -> "bright MEMORY Act.2"
                else -> "bright MEMORY Act.3"
            }
        }
        "Re:Fresh" -> "Re:Fresh Act.1"
        else -> originalVersion
    }
}

class PlateChart(val song: CatalogSong, val chart: CatalogChart, val best: Play?) {
    val difficulty = chart.level()
    fun badge(goal: PlateGoal): String? = if (goal == PlateGoal.ABFB)
        goal.marker(best) ?: PlateGoal.AB.marker(best) ?: PlateGoal.FB.marker(best)
    else goal.marker(best)
    val level = chart.levelLabel?.takeIf { it.isNotBlank() } ?: "?"
}

class PlateGroup(
    val name: String, val prefix: String, val charts: List<PlateChart>,
    val goals: List<PlateGoal>, val difficulties: List<String>, val classic: Boolean = false,
    val displayName: String = name,
    val specialPlate: Collectible? = null,
) {
    // https://info-ongeki.sega.jp/12225/ supplies a preview until the bundle includes 爽撃.
    val useRefreshPreview get() = specialPlate == null && prefix == "爽撃"

    fun supportedGoal(value: PlateGoal) = value.takeIf { it in goals } ?: goals.first()
    fun supportedDifficulty(value: String) = value.takeIf { it in difficulties } ?: "MAS"

    fun scope(goal: PlateGoal, difficulty: String): List<PlateChart> =
        if (goal == PlateGoal.FOREVER || difficulty.isEmpty()) charts
        else charts.filter { it.difficulty == difficulty }

    fun progress(goal: PlateGoal, difficulty: String): Float {
        val effective = supportedGoal(goal)
        val scope = scope(effective, supportedDifficulty(difficulty))
        return if (scope.isEmpty()) 0f else scope.count { effective.marker(it.best) != null }.toFloat() / scope.size
    }
}

private fun chuniPlateName(version: String) = version.trim().uppercase().removePrefix("CHUNITHM")
    .replace("（初代）", "").replace("(初代)", "").replace("+", " PLUS").trim().let {
        when (it) {
            "", "ORIGIN" -> "ORIGIN"
            "PLUS" -> "ORIGIN PLUS"
            else -> it
        }
    }

// Aggregate independent best lamps once, before changing version, difficulty or goal.
fun InstalledCatalog.plateGroups(profile: Profile, history: List<Play>): List<PlateGroup> {
    val mai = profile.game == Game.MAIMAI
    val scores = history.asSequence().filter { it.profileId == profile.id }
        .map { play ->
            if (play.combo == null && (play.result as? ResultValue.Mai)?.circleAp == true) play.copy(combo = "AP")
            else play
        }.groupBy { it.chart }.mapValues { it.value.chartSummary() }
    val byVersion = mutableMapOf<String, MutableList<PlateChart>>()
    for (song in songs[profile.server].orEmpty()) {
        if (!song.playable || song.category.contains("utage", true) || '宴' in song.category) continue
        val version = when (profile.game) {
            Game.MAIMAI -> song.originalVersion
            Game.CHUNITHM -> chuniPlateName(song.originalVersion?.takeIf { it.isNotBlank() } ?: continue)
            Game.ONGEKI -> song.ongekiPlateVersion() ?: continue
        }
        for (chart in song.charts) {
            if (!chart.playable) continue
            val level = chart.level()
            if (level !in baseDifficulties && !(mai && level == "Re:M")) continue
            if (!mai && !chart.type.equals("std", true) && !chart.type.equals("standard", true)) continue
            val release = if (mai) chart.originalVersion?.takeIf { it.isNotBlank() } ?: version else version
            val best = scores[Triple("id:${song.id}", level, chart.scoreType(profile.game))]
            byVersion.getOrPut(release ?: continue) { mutableListOf() }.add(PlateChart(song, chart, best))
        }
    }
    if (profile.game == Game.ONGEKI) {
        val plates = collectibles.asSequence().filter { it.kind == "ogPlate" && it.imageUrl != null }
            .associateBy { it.name }
        return ongekiPlates.mapNotNull { (version, plate) ->
            val charts = byVersion[version] ?: return@mapNotNull null
            PlateGroup(version, plate, charts.sortedBy { it.song.title.lowercase() }, ongekiGoals, difficultyOptions,
                specialPlate = plates[plate])
        }
    }
    if (mai) {
        val releases = versions.maiReleases
        val classic = releases.takeWhile { !it.name.contains("でらっくす") && !it.name.contains(" DX", true) }
        val groups = releases.groupBy { release ->
            val label = release.abbreviation.ifBlank { release.name }
            label.substringAfterLast('(').substringBefore(')').trim()
        }.mapNotNull { (prefix, releases) ->
            // Individual plates stop at MASTER. Only 舞代 includes Re:MASTER in its full scope.
            val entries = releases.flatMap { byVersion[it.name].orEmpty() }.filter { it.difficulty in baseDifficulties }
            if (entries.isEmpty()) return@mapNotNull null
            val name = releases.joinToString(" / ") { it.name }
            PlateGroup(name, prefix, entries, if (prefix == "真") maiGoals - PlateGoal.SHO else maiGoals,
                difficultyOptions, classic = releases.first() in classic,
                displayName = releases.map { versions.badge(Game.MAIMAI, it.name) }.distinct().joinToString(" / "))
        }
        val old = classic.flatMap { byVersion[it.name].orEmpty() }
        return if (old.isEmpty()) groups else listOf(
            PlateGroup("舞代", "舞", old, maiGoals, difficultyOptions + "Re:M")
        ) + groups
    }
    val releases = versions.options(Game.CHUNITHM).asReversed().associateBy(::chuniPlateName)
    val ordered = releases.keys.toList()
    val latest = chuniPlateName(versions.automatic(Game.CHUNITHM, Server.JP, ""))
    val mate = ordered.indexOf("MATE PLUS")
    val unreleased = if (mate >= 0 && ordered.indexOf(latest) >= mate) latest else "MATE PLUS"
    return (ordered + byVersion.keys).distinct().mapNotNull { name ->
        val charts = byVersion[name] ?: return@mapNotNull null
        val sorted = charts.distinctBy { it.chart.key(it.song.id, Game.CHUNITHM) }
            .sortedWith(compareBy({ it.song.title.lowercase() }, { baseDifficulties.indexOf(it.difficulty) }))
        PlateGroup(name, name, sorted, if (name == unreleased) chuniGoals - PlateGoal.FOREVER else chuniGoals,
            difficultyOptions, displayName = versions.badge(Game.CHUNITHM, releases[name] ?: name))
    }
}
