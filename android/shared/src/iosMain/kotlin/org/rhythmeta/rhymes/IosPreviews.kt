package org.rhythmeta.rhymes

import org.rhythmeta.rhymes.preview.chuni.ChartUnavailable

// Convert network and parser exceptions into Swift errors at the platform boundary.
class IosPreviews(private val repository: ChartPreviews) {
    @Throws(Exception::class)
    suspend fun options(game: Game, song: CatalogSong, type: String): List<PreviewChoice> =
        try { repository.options(game, song, type) } catch (_: ChartUnavailable) { emptyList() }

    @Throws(Exception::class)
    suspend fun load(choice: PreviewChoice): PreviewData = repository.load(choice)

    @Throws(Exception::class)
    suspend fun download(path: String, directory: String, name: String, total: (Long) -> Unit, progress: (Int) -> Unit) {
        repository.streamChuni(path, directory, name, total) { _, _, count -> progress(count) }
    }
}
