package org.rhythmeta.rhymes

import kotlinx.serialization.Serializable

internal fun String.isWorldsEndCategory() = trim().lowercase() in setOf("we", "world's end", "worlds end")

@Serializable
data class CatalogFilters(
    val categories: Set<String> = emptySet(),
    val versions: Set<String> = emptySet(),
    val difficulties: Set<String> = emptySet(),
    val types: Set<String> = emptySet(),
    val minLevel: Double = 1.0,
    val maxLevel: Double,
    val favoritesOnly: Boolean = false,
    val playableOnly: Boolean = true,
    val hideDeleted: Boolean = false,
) {
    internal fun migrateLevelRange(game: Game): CatalogFilters =
        if (game == Game.ONGEKI && maxLevel == 16.0) copy(maxLevel = defaults(game).maxLevel) else this

    fun forCatalog(catalog: InstalledCatalog?): CatalogFilters {
        if (catalog == null || versions.isEmpty()) return this
        val selected = versions.mapNotNullTo(mutableSetOf(), catalog::filterVersion)
        return if (selected == versions) this else copy(versions = selected)
    }

    fun matches(song: CatalogSong, favorites: Set<String>, chart: CatalogChart? = null): Boolean {
        if (favoritesOnly && song.id !in favorites) return false
        if (playableOnly && !song.playable || hideDeleted && !song.available) return false
        if (categories.isNotEmpty() && song.category !in categories) return false
        if (versions.isNotEmpty() && song.version !in versions) return false
        if (chart != null) {
            if (playableOnly && !chart.playable) return false
            if (types.isNotEmpty() && chart.type.lowercase() !in types) return false
            return difficulties.isEmpty() || matchesDifficulty(chart.type, chart.difficulty, chart.filterLevel)
        }
        // The two selectors need not match the same chart in the legacy clients.
        if (types.isNotEmpty() && song.charts.none { it.type.lowercase() in types }) return false
        return difficulties.isEmpty() || song.charts.any {
            matchesDifficulty(it.type, it.difficulty, it.filterLevel)
        }
    }

    private fun matchesDifficulty(type: String, difficulty: String, level: Double?): Boolean {
        if (difficulty == "lunatic" && level == 0.0) return "lunatic" in difficulties && minLevel <= 1.0
        if (type.equals("we", true) && "world's end" in difficulties) return true
        return difficulty.lowercase() in difficulties && level != null && level in minLevel..maxLevel
    }

    fun matchesManual(play: Play): Boolean {
        if (categories.isNotEmpty() || versions.isNotEmpty() || favoritesOnly || playableOnly || hideDeleted) return false
        val type = if (play.chartType == "DX") "dx" else "std"
        if (types.isNotEmpty() && type !in types) return false
        val difficulty = when (play.difficulty) {
            "BAS" -> "basic"
            "ADV" -> "advanced"
            "EXP" -> "expert"
            "MAS" -> "master"
            "Re:M" -> "remaster"
            "ULT" -> "ultima"
            else -> play.difficulty
        }
        return difficulties.isEmpty() || matchesDifficulty(type, difficulty, play.constant)
    }

    fun encode(): String = catalogJson.encodeToString(serializer(), this)

    companion object {
        fun defaults(game: Game) = CatalogFilters(maxLevel = when (game) {
            Game.MAIMAI -> 15.0
            Game.CHUNITHM -> 16.0
            Game.ONGEKI -> Double.MAX_VALUE // Full range follows the installed catalog.
        })

        fun restore(game: Game, saved: String?): CatalogFilters {
            if (saved == null) return defaults(game)
            return runCatching {
                val value = catalogJson.decodeFromString(serializer(), saved).migrateLevelRange(game)
                require(value.minLevel >= 1.0 && value.minLevel <= value.maxLevel && value.maxLevel <= defaults(game).maxLevel)
                if (game == Game.CHUNITHM) value.copy(categories = value.categories.filterNot { it.isWorldsEndCategory() }.toSet())
                else value
            }.getOrElse { defaults(game) }
        }
    }
}
