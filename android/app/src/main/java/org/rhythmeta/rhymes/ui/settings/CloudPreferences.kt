package org.rhythmeta.rhymes.ui.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.preview.chuni.PreviewSettings
import org.rhythmeta.rhymes.preview.mai.ChartPreviewSettings
import org.rhythmeta.rhymes.ui.best.BestPreferences
import org.rhythmeta.rhymes.ui.catalog.SongPreferences
import org.rhythmeta.rhymes.ui.catalog.SongSort
import org.rhythmeta.rhymes.ui.theme.ThemePreferences

internal class CloudPreferences(private val app: RhymesApplication) {
    private fun store(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun home(game: Game) = store("home_grid_${game.name.lowercase()}")
    private fun collectibles(game: Game) = store("${game.name.lowercase()}_collectibles")
    private fun plate(profile: Profile) = store("plate_${profile.game}_${profile.id}")
    private val sorts = mapOf(SongSort.DEFAULT to "default", SongSort.TIME to "versionDate",
        SongSort.TITLE to "title", SongSort.CONSTANT to "difficulty")

    fun export(data: Library): BackupPreferences {
        val theme = ThemePreferences(app)
        val preview = store("preview")
        val mai = runCatching {
            Json.decodeFromString(ChartPreviewSettings.serializer(), preview.getString("mai", null) ?: "{}")
        }.getOrDefault(ChartPreviewSettings())
        return BackupPreferences(
            theme.load().mode.name.removePrefix("Monet").lowercase(),
            store("appearance").getBoolean("boxes", false), store("maimai_dan").getBoolean("hardestFirst", false),
            mai, PreviewSettings.decode(preview.getString("chuni", null)),
            Game.entries.associateWith { game -> exportGame(game, data.profiles.filter { it.game == game }) },
            theme.backup(Game.entries.associateWith { home(it).getString("order", null).orEmpty() },
                Game.entries.associateWith { home(it).getString("spans", null).orEmpty() }),
        )
    }

    private fun SongPreferences.browser() = BrowserOptions(sorts.getValue(sort), ascending, grid, gridColumns, filter)

    private fun exportGame(game: Game, profiles: List<Profile>): GameOptions {
        val songs = SongPreferences(app, game)
        val scores = store("score_query_$game")
        val constants = store("constants_$game")
        val filters = constants.getString("filterV2", null)?.let { CatalogFilters.restore(game, it) }
            ?: constants.getString("filter", null)?.let { CatalogFilters.restore(game, it).copy(playableOnly = true, hideDeleted = false) }
            ?: CatalogFilters.defaults(game).let { if (game == Game.ONGEKI) it else it.copy(minLevel = it.maxLevel - 1) }
        val items = collectibles(game)
        val mai = game == Game.MAIMAI
        return GameOptions(
            songs.browser(), SongPreferences(app, game, collections = true).browser(), songs.randomScope.name,
            scores.getBoolean("grid", true), if (scores.getInt("gridColumns", 5) == 3) 3 else 5,
            scores.getInt("order", 0).coerceIn(ScoreOrder.entries.indices), scores.getBoolean("ascending", false),
            scores.getInt("tab", 0).coerceIn(0, 3), ScoreFilters.restore(game, scores.getString("criteria", null)),
            filters, constants.getBoolean("scores", false), constants.getBoolean("special", false),
            items.getString("kind", null) ?: if (mai) "title" else "trophy", items.getString("rarity", null).orEmpty(),
            items.getBoolean("byName", false), items.getBoolean("ascending", false),
            profiles.associate { profile ->
                val p = plate(profile)
                (profile.sourceId ?: profile.id) to ProfileOptions(BestPreferences(app, profile).settings,
                    p.getString("version", null), PlateGoal.entries.find { it.name == p.getString("goal", null) }
                        ?: if (mai) PlateGoal.SHO else PlateGoal.SPIRIT,
                    p.getString("difficulty", null) ?: if (mai) "MAS" else "",
                    p.getBoolean("remaining", false), p.getBoolean("ranked", true))
            },
        )
    }

    private fun SharedPreferences.Editor.browser(value: BrowserOptions) =
        putString("sort", sorts.entries.first { it.value == value.sort }.key.name)
            .putBoolean("ascending", value.ascending).putBoolean("grid", value.grid)
            .putInt("gridColumns", value.columns).putString("filters", value.filters.encode())

    // Prepare all conversions before committing the library. Publish only after the DataStore edit succeeds.
    fun prepare(options: BackupPreferences, data: Library): () -> Unit {
        val changes = mutableListOf<SharedPreferences.Editor>()
        changes += store("appearance").edit().putBoolean("boxes", options.scannerBoxes)
        changes += store("maimai_dan").edit().putBoolean("hardestFirst", options.hardestFirst)
        changes += store("preview").edit().putString("mai", Json.encodeToString(ChartPreviewSettings.serializer(), options.maiPreview))
            .putString("chuni", options.chuniPreview.encode())
        val best = store("best_table").edit()
        changes += best
        for ((game, value) in options.games) {
            changes += store("songs_$game").edit().browser(value.catalog).putString("randomScope", value.randomScope)
            changes += store("collections_$game").edit().browser(value.collections)
            changes += store("score_query_$game").edit().putBoolean("grid", value.scoreGrid)
                .putInt("gridColumns", value.scoreColumns).putInt("order", value.scoreOrder)
                .putBoolean("ascending", value.scoreAscending).putInt("tab", value.scoreTab)
                .putString("criteria", value.criteria.encode())
            changes += store("constants_$game").edit().remove("filter").putString("filterV2", value.constants.encode())
                .putBoolean("scores", value.scores).putBoolean("special", value.special)
            changes += collectibles(game).edit().putString("kind", value.kind).putString("rarity", value.rarity.ifEmpty { null })
                .putBoolean("byName", value.byName).putBoolean("ascending", value.ascending)
            for (profile in data.profiles.filter { it.game == game }) {
                val saved = value.profiles[profile.sourceId ?: profile.id] ?: continue
                best.putString("$game:${profile.id}", saved.best.encode())
                changes += plate(profile).edit().putString("version", saved.version).putString("goal", saved.goal.name)
                    .putString("difficulty", saved.difficulty).putBoolean("remaining", saved.remaining)
                    .putBoolean("ranked", saved.ranked)
            }
            options.android?.let {
                changes += home(game).edit().putString("order", it.homeOrder[game]).putString("spans", it.homeSpans[game])
            }
        }
        return {
            ThemePreferences(app).restore(options.appearance, options.android)
            changes.forEach { it.apply() }
            app.reloadPreferences()
        }
    }
}
