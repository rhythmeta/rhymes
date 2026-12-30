package org.rhythmeta.rhymes.preview.chuni.audio

import android.util.Log
import java.io.File

/**
 * Decodes a cached Ogg Vorbis track from disk into memory on a background
 * thread and exposes the growing PCM buffer to the mixer.
 */
internal class ChartPcmFileTrack(private val source: File) : VorbisTrack(READY_TIMEOUT_MS) {
    private var thread: Thread? = null

    override fun start() {
        if (closed || thread != null) return
        thread = Thread({ decodeLoop() }, "ChartPcmFileDecode").apply {
            priority = Thread.NORM_PRIORITY
            isDaemon = true
            start()
        }
    }

    override fun close() {
        closed = true
        buffer.clear()
        thread?.let { worker ->
            if (worker !== Thread.currentThread()) runCatching { worker.join(500) }
        }
        thread = null
        synchronized(lock) { lock.notifyAll() }
    }

    private fun decodeLoop() {
        try {
            source.inputStream().use { input ->
                val chunk = ByteArray(64 * 1024)
                while (!closed) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    if (count > 0) {
                        decoder.consume(chunk, 0, count)
                        synchronized(lock) { lock.notifyAll() }
                    }
                }
            }
            if (!closed) complete = true
        } catch (error: Throwable) {
            if (!closed) {
                failure = error
                Log.w(TAG, "decode failed for ${source.name}", error)
            }
        } finally {
            synchronized(lock) { lock.notifyAll() }
        }
    }

    private companion object {
        private const val TAG = "ChartPcmFileTrack"
        private const val READY_TIMEOUT_MS = 5_000L
    }
}
