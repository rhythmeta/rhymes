package org.rhythmeta.rhymes.preview.chuni.audio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.preview.audio.ChartTrackSource
import org.rhythmeta.rhymes.preview.audio.PcmChunkBuffer

internal abstract class VorbisTrack(private val timeoutMs: Long) : ChartTrackSource {
    protected val buffer = PcmChunkBuffer()
    protected val lock = Object()

    @Volatile
    protected var closed = false
    @Volatile
    protected var failure: Throwable? = null
    @Volatile
    protected var complete = false
    @Volatile
    final override var sampleRate: Int = 0
        private set

    protected val decoder = VorbisPcmDecoder(buffer, { !closed }) { rate, _ ->
        sampleRate = rate
        synchronized(lock) { lock.notifyAll() }
    }

    override fun readFrames(startFrame: Long, out: ShortArray, outOffset: Int, frames: Int): Int =
        buffer.readFrames(startFrame, out, outOffset, frames)

    override suspend fun awaitReady(): Boolean = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            ensureActive()
            if (closed || failure != null) return@withContext false
            val rate = sampleRate
            if (rate > 0 && buffer.availableFrames() >= rate.toLong() * 400 / 1_000) {
                return@withContext true
            }
            if (complete || System.currentTimeMillis() >= deadline) {
                return@withContext buffer.availableFrames() > 0
            }
            synchronized(lock) { runCatching { lock.wait(10) } }
        }
        @Suppress("UNREACHABLE_CODE")
        false
    }
}
