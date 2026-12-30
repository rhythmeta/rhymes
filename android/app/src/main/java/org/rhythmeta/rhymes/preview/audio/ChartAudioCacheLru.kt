package org.rhythmeta.rhymes.preview.audio

import java.io.File

/** Evict a song and all its partial files together, keyed by audio ID or SHA-256. */
object ChartAudioCacheLru {
    const val MAX_TRACKS = 5

    /**
     * Deletes the least recently used song groups until at most [maxTracks] remain.
     * [keepKeys] are never deleted; pass the track being prepared now.
     */
    fun prune(
        directory: File,
        keepKeys: Set<String> = emptySet(),
        maxTracks: Int = MAX_TRACKS,
    ) {
        if (maxTracks <= 0) return
        val files = directory.listFiles()?.filter { it.isFile } ?: return
        val groups = LinkedHashMap<String, MutableList<File>>()
        for (file in files) {
            val key = groupKey(file.name) ?: continue
            groups.getOrPut(key) { mutableListOf() }.add(file)
        }
        if (groups.size <= maxTracks) return
        val keep = keepKeys.map { it.lowercase() }.toSet()
        val ordered = groups.entries.sortedBy { entry ->
            entry.value.maxOf { it.lastModified() }
        }
        var remaining = ordered.size
        for ((key, groupFiles) in ordered) {
            if (remaining <= maxTracks) break
            if (key in keep) continue
            groupFiles.forEach { it.delete() }
            remaining--
        }
    }

    /** Remove obsolete decoded PCM and its metadata. */
    fun purgeLegacyFiles(directory: File): Int {
        val files = directory.listFiles() ?: return 0
        var removed = 0
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            if (!name.endsWith(".pcm") && !name.endsWith(".meta")) continue
            if (file.delete()) removed++
        }
        return removed
    }

    private fun groupKey(name: String): String? {
        // Every cache file starts with the song key followed by '.', so the first segment
        // is the song identity. Files without a prefix (e.g. dot-files) are ignored.
        val key = name.substringBefore('.').lowercase()
        return key.takeIf { it.isNotEmpty() }
    }
}
