package org.rhythmeta.rhymes.preview.chuni.audio

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.preview.audio.TrackDownloadProgress

/**
 * Decodes a krtl Ogg Vorbis track while it is still downloading. Network bytes
 * are handed to [VorbisPcmDecoder], which appends PCM into the shared PCM buffer
 * immediately; playback starts after a short preroll instead of waiting for the
 * whole file. The shared downloader still writes the verified cache copy.
 */
internal class ChartStreamingVorbisTrack(
    private val onDownload: suspend (ChunkSink) -> Unit,
) : VorbisTrack(READY_TIMEOUT_MS) {
    interface ChunkSink {
        fun onTotalBytes(totalBytes: Long)
        fun onChunk(bytes: ByteArray, offset: Int, length: Int)
    }

    private val speedSamples = ArrayDeque<Pair<Long, Long>>()
    private val speedLock = Any()

    @Volatile
    private var receivedBytes = 0L
    @Volatile
    private var totalBytes = -1L
    private var downloadJob: Job? = null

    override val downloadProgress: TrackDownloadProgress?
        get() {
            if (complete) return null
            val received = receivedBytes
            val speed = synchronized(speedLock) {
                val now = android.os.SystemClock.elapsedRealtime()
                speedSamples.addLast(now to received)
                while (speedSamples.size > 2 && now - speedSamples.first().first > SPEED_WINDOW_MS) {
                    speedSamples.removeFirst()
                }
                val first = speedSamples.firstOrNull()
                if (first == null) 0L else {
                    val elapsed = now - first.first
                    if (elapsed <= 0L) 0L else (received - first.second) * 1_000 / elapsed
                }
            }
            return TrackDownloadProgress(received, if (totalBytes > 0L) totalBytes else 0L, speed.coerceAtLeast(0L))
        }

    override fun start() {
        if (closed || downloadJob != null) return
        downloadJob = CoroutineScope(Dispatchers.IO).launch { downloadLoop() }
    }

    override fun close() {
        if (closed) return
        closed = true
        downloadJob?.cancel()
        buffer.clear()
        synchronized(lock) { lock.notifyAll() }
    }

    private suspend fun downloadLoop() {
        val sink = object : ChunkSink {
            override fun onTotalBytes(total: Long) {
                totalBytes = total
                synchronized(lock) { lock.notifyAll() }
            }

            override fun onChunk(bytes: ByteArray, offset: Int, length: Int) {
                if (closed) throw CancellationException("Chart stream closed")
                receivedBytes += length
                decoder.consume(bytes, offset, length)
                synchronized(lock) { lock.notifyAll() }
            }
        }
        try {
            onDownload(sink)
            complete = true
            synchronized(lock) { lock.notifyAll() }
        } catch (error: Throwable) {
            if (!closed && failure == null) {
                failure = error
                Log.w(TAG, "stream download/decode failed", error)
            }
        } finally {
            synchronized(lock) { lock.notifyAll() }
        }
    }

    private companion object {
        private const val TAG = "ChartStreamingVorbis"
        private const val READY_TIMEOUT_MS = 8_000L
        private const val SPEED_WINDOW_MS = 1_000L
    }
}
