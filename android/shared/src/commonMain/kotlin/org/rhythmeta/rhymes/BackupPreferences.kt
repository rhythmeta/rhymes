package org.rhythmeta.rhymes

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.rhythmeta.rhymes.preview.chuni.PreviewSettings
import org.rhythmeta.rhymes.preview.mai.ChartPreviewSettings

private const val PREFERENCE_KEY = "rhymes.preferences.v1"
private val preferenceJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

// Only portable user choices belong here. Never copy an entire preferences domain.
@Serializable
data class BackupPreferences(
    val appearance: String,
    val scannerBoxes: Boolean,
    val hardestFirst: Boolean,
    val maiPreview: ChartPreviewSettings,
    val chuniPreview: PreviewSettings,
    val games: Map<Game, GameOptions>,
    val android: AndroidOptions? = null,
) {
    internal fun setting() = BackupSetting(PREFERENCE_KEY, "json", preferenceJson.encodeToString(serializer(), this))

    companion object {
        fun read(parts: List<BackupSnapshot>): BackupPreferences? {
            val setting = parts.flatMap { it.settings }.singleOrNull { it.key == PREFERENCE_KEY && it.kind == "json" }
                ?: return null
            // Preferences are optional. A damaged or unsupported set must not prevent score recovery.
            return runCatching {
                val value = preferenceJson.decodeFromString(serializer(), setting.stringValue)
                require(value.appearance in setOf("system", "light", "dark"))
                with(value.maiPreview) {
                    require(hiSpeed in 3.0..9.0 && playbackSpeed in 0.1..2.0 && rhythmSpeed in 0.5..2.0)
                    require(slideDelay in -1.0..1.0 && musicOffsetMs in -500..500 && sfxOffsetMs in -500..500)
                    require(listOf(musicVolume, answerVolume, judgeVolume).all { it in 0f..1f })
                }
                value.games.forEach { (game, options) -> options.validate(game) }
                value
            }.getOrNull()
        }
    }
}

@Serializable
data class BrowserOptions(val sort: String, val ascending: Boolean, val grid: Boolean, val columns: Int, val filters: CatalogFilters)

@Serializable
data class GameOptions(
    val catalog: BrowserOptions, val collections: BrowserOptions, val randomScope: String,
    val scoreGrid: Boolean, val scoreColumns: Int, val scoreOrder: Int, val scoreAscending: Boolean,
    val scoreTab: Int, val criteria: ScoreFilters,
    val constants: CatalogFilters, val scores: Boolean, val special: Boolean,
    val kind: String, val rarity: String, val byName: Boolean, val ascending: Boolean,
    // Wire IDs survive local profile ID collisions during restore.
    val profiles: Map<String, ProfileOptions>,
) {
    internal fun validate(game: Game) {
        fun checkRange(filters: CatalogFilters) {
            require(filters.minLevel in 1.0..filters.maxLevel && filters.maxLevel <= CatalogFilters.defaults(game).maxLevel)
        }
        for (browser in listOf(catalog, collections)) {
            require(browser.sort in setOf("default", "versionDate", "title", "difficulty"))
            require(browser.columns == 3 || browser.columns == 5)
            checkRange(browser.filters)
        }
        require(randomScope in setOf("CURRENT", "ANY", "ALL"))
        require(scoreColumns == 3 || scoreColumns == 5)
        require(scoreOrder in ScoreOrder.entries.indices && scoreTab in 0..3)
        checkRange(criteria.catalog)
        checkRange(constants)
        profiles.values.forEach { checkRange(it.best.filters) }
    }
}

@Serializable
data class ProfileOptions(
    val best: BestSettings, val version: String?, val goal: PlateGoal, val difficulty: String,
    val remaining: Boolean, val ranked: Boolean,
)

// iOS retains these values without applying them to its native UI.
@Serializable
data class AndroidOptions(
    val monet: Boolean, val western: String, val cjk: String, val preset: String, val accent: Int,
    val style: String, val predictiveBack: Boolean, val scale: Int, val glass: Boolean, val topBar: String,
    val homeOrder: Map<Game, String>, val homeSpans: Map<Game, String>,
) {
    fun encode() = preferenceJson.encodeToString(serializer(), this)
    companion object {
        fun read(raw: String?) = raw?.let { runCatching { preferenceJson.decodeFromString(serializer(), it) }.getOrNull() }
    }
}
