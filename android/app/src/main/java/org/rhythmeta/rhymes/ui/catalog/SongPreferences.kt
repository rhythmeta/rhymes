package org.rhythmeta.rhymes.ui.catalog

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString

internal enum class SongSort(private val resource: Int) {
    DEFAULT(R.string.text_default_order), TIME(R.string.text_time), TITLE(R.string.text_song_title), CONSTANT(R.string.text_highest_constant);

    val label: String get() = appString(resource)
}

internal class SongPreferences(context: Context, val game: Game, collections: Boolean = false, storeName: String? = null) {
    private val store = context.getSharedPreferences(
        storeName ?: if (collections) "collections_${game.name}" else "songs_${game.name}", Context.MODE_PRIVATE)
    private val defaults = CatalogFilters.defaults(game)
    var sort by mutableStateOf(SongSort.entries.firstOrNull { it.name == store.getString("sort", null) } ?:
        if (collections) SongSort.DEFAULT else SongSort.TIME)
        private set
    var ascending by mutableStateOf(store.getBoolean("ascending", collections))
        private set
    var grid by mutableStateOf(store.getBoolean("grid", false))
        private set
    var gridColumns by mutableIntStateOf(if (store.getInt("gridColumns", 5) == 3) 3 else 5)
        private set
    var filter by mutableStateOf(CatalogFilters.restore(game, store.getString("filters", null)))
        private set
    var randomScope: SongScope
        get() {
            val saved = store.getString("randomScope", null)
            return SongScope.entries.firstOrNull { it.name == saved }
                ?: if (store.getBoolean("randomPlayableOnly", true)) SongScope.CURRENT else SongScope.ALL
        }
        set(value) = store.edit().putString("randomScope", value.name).apply()

    var favorites by mutableStateOf(store.getStringSet("favorites", emptySet()).orEmpty().toSet())
        private set
    val active get() = filter != defaults

    fun setOrder(value: SongSort) {
        sort = value
        store.edit().putString("sort", value.name).apply()
    }

    fun reverseOrder() {
        ascending = !ascending
        store.edit().putBoolean("ascending", ascending).apply()
    }

    fun selectGridColumns(columns: Int) {
        require(columns == 3 || columns == 5)
        if (gridColumns == columns) return
        gridColumns = columns
        store.edit().putInt("gridColumns", columns).apply()
    }

    fun toggleGrid() {
        grid = !grid
        store.edit().putBoolean("grid", grid).apply()
    }

    fun update(value: CatalogFilters) {
        if (value == filter) return
        filter = value
        store.edit().putString("filters", value.encode()).apply()
    }

    fun reset() = update(defaults)
}
