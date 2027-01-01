package org.rhythmeta.rhymes.preview.chuni.audio

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.ChartPreviews
import org.rhythmeta.rhymes.preview.audio.ChartAudioCacheLru

/**
 * Persistent on-disk cache for krtl chart audio, aligned with maimaid's `ChartTrackCache`.
 *
 * Only the downloaded OGG is cached, at `filesDir/chart-audio/<audioId>.ogg`; decoded PCM stays in
 * memory. The directory holds at most [ChartAudioCacheLru.MAX_TRACKS] songs; touching or adding a
 * track evicts the least recently used group, while the track being prepared is always protected.
 */
object ChartTrackCache {
    private const val AUDIO_PREFIX = "audio/"
    private const val OGG_EXTENSION = ".ogg"
    private const val LEGACY_DIRECTORY = "chart-audio-chuni"

    fun cacheDirectory(context: Context): File =
        File(context.applicationContext.filesDir, LEGACY_DIRECTORY).apply { mkdirs() }

    private fun directory(context: Context, path: String) =
        if (path.startsWith("ongeki/")) File(context.filesDir, "chart-audio-ongeki").apply { mkdirs() }
        else cacheDirectory(context)

    /** `audio/2999.ogg` -> `2999`; also the LRU group key and flat cache file stem. */
    fun audioId(audioPath: String): String {
        val prefix = if (audioPath.startsWith("ongeki/")) "ongeki/" else AUDIO_PREFIX
        val name = audioPath.removePrefix(prefix)
        val id = name.removeSuffix(OGG_EXTENSION)
        require(prefix + id + OGG_EXTENSION == audioPath && id.matches(Regex("""\d+"""))) {
            "Unsupported audio path: $audioPath"
        }
        return id
    }

    fun cacheFileName(audioPath: String): String = "${audioId(audioPath)}$OGG_EXTENSION"

    fun cachedFile(context: Context, audioPath: String): File? {
        val file = File(directory(context, audioPath), cacheFileName(audioPath))
        return file.takeIf { it.isFile && it.length() > 0L }
    }

    /** Marks a cached song as recently used, cleans leftovers, and enforces the five-song cap. */
    fun touch(context: Context, audioPath: String): File? {
        val file = cachedFile(context, audioPath) ?: return null
        val directory = directory(context, audioPath)
        file.setLastModified(System.currentTimeMillis())
        withDirectoryLock(directory) {
            ChartAudioCacheLru.purgeLegacyFiles(directory)
            ChartAudioCacheLru.prune(directory, keepKeys = setOf(audioId(audioPath)))
        }
        return file
    }

    /** Removes a corrupt/incomplete cached song together with any temporary siblings. */
    fun evict(context: Context, audioPath: String) {
        val directory = directory(context, audioPath)
        val id = audioId(audioPath)
        withDirectoryLock(directory) {
            directory.listFiles()
                ?.filter { it.isFile && it.name.substringBefore('.').lowercase() == id }
                ?.forEach { it.delete() }
            ChartAudioCacheLru.prune(directory)
        }
    }

    /**
     * Downloads [audioPath] straight into the persistent cache and forwards every chunk so the
     * decoder can start immediately. The verified file keeps the usual `<audioId>.ogg` name.
     */
    suspend fun stream(
        client: ChartPreviews,
        context: Context,
        audioPath: String,
        onTotalBytes: (Long) -> Unit,
        onChunk: (ByteArray, Int, Int) -> Unit,
    ): File {
        val directory = directory(context, audioPath)
        val fileName = cacheFileName(audioPath)
        val destination = File(directory, fileName)
        client.streamChuni(
            audioPath = audioPath,
            cacheDirectory = directory.absolutePath,
            cacheFileName = fileName,
            onTotalBytes = onTotalBytes,
            onChunk = onChunk,
        )
        return withContext(Dispatchers.IO) {
            destination.setLastModified(System.currentTimeMillis())
            withDirectoryLock(directory) {
                ChartAudioCacheLru.purgeLegacyFiles(directory)
                ChartAudioCacheLru.prune(directory, keepKeys = setOf(audioId(audioPath)))
            }
            destination
        }
    }

    /** Removes the pre-maimaid-parity cache in cacheDir; persistent filesDir cache replaces it. */
    fun cleanupLegacyDirectory(context: Context) {
        val legacy = File(context.applicationContext.cacheDir, LEGACY_DIRECTORY)
        if (legacy.exists()) legacy.deleteRecursively()
    }

    private val directoryLock = Any()

    private inline fun <T> withDirectoryLock(directory: File, block: () -> T): T =
        synchronized(directoryLock) { block() }
}
