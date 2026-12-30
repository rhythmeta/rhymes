package org.rhythmeta.rhymes

enum class PlateGoal(val label: String, val requirement: String) {
    KIWAMI("极", "FC 或以上"), SHO("将", "SSS 或以上"), SHIN("神", "AP 或以上"), MAIMAI("舞舞", "FDX 或以上"),
    SPIRIT("Spirit", "S 或以上"), TRIBUTE("Tribute", "SSS 或以上"), LEGEND("Legend", "AJ 或以上"), FOREVER("Forever", "金 FC 或以上");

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
            FOREVER -> play.sync?.takeIf { it == "金 FC" || it == "铂 FC" || it == "彩 FC" }
        }
    }
}

private val baseDifficulties = listOf("BAS", "ADV", "EXP", "MAS")
private val difficultyOptions = listOf("") + baseDifficulties
private val maiGoals = listOf(PlateGoal.KIWAMI, PlateGoal.SHO, PlateGoal.SHIN, PlateGoal.MAIMAI)
private val chuniGoals = listOf(PlateGoal.SPIRIT, PlateGoal.TRIBUTE, PlateGoal.LEGEND, PlateGoal.FOREVER)

class PlateChart(val song: CatalogSong, val chart: CatalogChart, val best: Play?) {
    val difficulty = chart.level()
    val level = chart.levelLabel?.takeIf { it.isNotBlank() } ?: "?"
}

class PlateGroup(
    val name: String, val prefix: String, val charts: List<PlateChart>,
    val goals: List<PlateGoal>, val difficulties: List<String>, val classic: Boolean = false,
    val displayName: String = name,
) {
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
        for (chart in song.charts) {
            if (!chart.playable) continue
            val level = chart.level()
            if (level !in baseDifficulties && !(mai && level == "Re:M")) continue
            if (!mai && !chart.type.equals("std", true) && !chart.type.equals("standard", true)) continue
            val version = if (mai) chart.originalVersion?.takeIf { it.isNotBlank() } ?: song.originalVersion ?: continue
                else chuniPlateName(song.originalVersion?.takeIf { it.isNotBlank() } ?: continue)
            val best = scores[Triple("id:${song.id}", level, chart.scoreType(profile.game))]
            byVersion.getOrPut(version) { mutableListOf() }.add(PlateChart(song, chart, best))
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
