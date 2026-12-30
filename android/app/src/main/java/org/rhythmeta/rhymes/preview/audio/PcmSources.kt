package org.rhythmeta.rhymes.preview.audio

/** Live download statistics of a track that is still being fetched. */
data class TrackDownloadProgress(
    val receivedBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
) {
    /** 0..100; 0 when the total size is unknown. */
    val percent: Int
        get() = if (totalBytes <= 0L) 0 else ((receivedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
}

/**
 * Music track that can be prepared asynchronously (from a cached file or straight off the network)
 * and then read by the mixer while it is still being decoded.
 */
interface ChartTrackSource {
    val sampleRate: Int

    /** Read up to [frames] interleaved stereo PCM16 frames. */
    fun readFrames(startFrame: Long, out: ShortArray, outOffset: Int, frames: Int): Int

    fun close()

    /** Starts the background decode/download. Idempotent. */
    fun start()

    /** File decoders can restart when a seek leaves the buffered range. */
    fun requestSeek(frame: Long) = Unit

    /** Download statistics while the track is still arriving, or null for a cached file. */
    val downloadProgress: TrackDownloadProgress? get() = null

    /** Suspends until the format is known and a short preroll is decoded. */
    suspend fun awaitReady(): Boolean
}
