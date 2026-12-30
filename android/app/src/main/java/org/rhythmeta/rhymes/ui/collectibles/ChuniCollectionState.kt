package org.rhythmeta.rhymes.ui.collectibles

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import org.rhythmeta.rhymes.ChuniCollectibleStore
import org.rhythmeta.rhymes.Collectible
import org.rhythmeta.rhymes.PREVIEW_PENGUIN_ID

internal class ChuniCollectionState(private val store: ChuniCollectibleStore) {
    private val penguin = Collectible("characters", PREVIEW_PENGUIN_ID, "何意味？")
    var items by mutableStateOf<List<Collectible>>(emptyList())
        private set
    var failed by mutableStateOf(false)
        private set
    var attempt by mutableIntStateOf(0)
        private set

    fun retry() { attempt++ }

    suspend fun load() {
        failed = false
        try {
            store.records().collect { records ->
                items = records.filterNot { it.key == penguin.key } + penguin
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            failed = true
            if (items.isEmpty()) items = listOf(penguin)
        }
    }
}
