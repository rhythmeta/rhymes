package org.rhythmeta.rhymes.preview.audio

import android.content.Context
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.ui.chart.PreviewEngine

internal interface PcmMixer<Event> {
    val currentFrame: Long
    fun setEvents(newEvents: List<Event>)
    fun stopAllVoices()
    fun restoreAtCurrentFrame()
    fun release()
}

/**
 * One output thread owns the mixer. Callers publish transport commands and read
 * the audible position from the clock, including seeks the thread has yet to apply.
 * Each engine maps chart time to frames and handles its own rate and pause policy.
 */
internal abstract class PcmPlaybackEngine<Event, Mixer : PcmMixer<Event>>(
    context: Context,
    private val maxSpeed: Float,
) : PreviewEngine {
    protected val appContext = context.applicationContext
    @Volatile
    protected var sampleRate = 48_000
        private set

    @Volatile
    final override var isReady: Boolean = false
        private set

    @Volatile
    protected var clock = ChartAudioClock(48_000, maxSpeed.toDouble())
        private set

    private val commands = ConcurrentLinkedQueue<Command<Event>>()
    private val wakeLock = Object()

    private var mixer: Mixer? = null
    protected var source: ChartTrackSource? = null
        private set
    private var track: AudioTrack? = null
    private var mixThread: Thread? = null

    @Volatile
    protected var running = false
        private set

    @Volatile
    protected var mixPlaying = false

    @Volatile
    protected var trackFrameBase = 0L

    /**
     * Track playhead when the timeline was last anchored. `flush()` does not reset the AudioTrack
     * playhead, so the frame timeline is `trackFrameBase + (playhead - playheadBase)`.
     */
    @Volatile
    protected var playheadBase = 0L

    @Volatile
    private var latestSeekGeneration = 0L

    /** Chart position the playhead must show from the moment a seek is requested. */
    @Volatile
    private var requestedSeekPositionMs = 0.0

    @Volatile
    private var requestedSeekToken = 0L

    @Volatile
    private var appliedSeekToken = 0L

    @Volatile
    protected var pendingSpeed = 1f

    @Volatile
    protected var appliedSpeed = 1f

    @Volatile
    protected var musicVolume = 1f
        private set

    @Volatile
    protected var sfxEnabled = true
        private set

    @Volatile
    protected var chartDurationMs = 0.0

    @Volatile
    private var prepareGeneration = 0L
    private var preparedKey: String? = null
    private var timestampCounter = 0
    private var writeFailureCount = 0

    protected abstract suspend fun prepareMixer(source: ChartTrackSource, generation: Long): Mixer?
    protected open fun outputRate(sourceRate: Int) = sourceRate
    protected abstract fun useLowLatency(rate: Int): Boolean
    protected abstract fun applyConfigurationToMixer()
    protected abstract fun mixLoop(mixer: Mixer, track: AudioTrack, buffer: ShortArray)
    protected abstract fun chartTimeForFrame(frame: Long): Double

    protected abstract fun pausePlayback(mixer: Mixer, track: AudioTrack)
    protected abstract fun seekMixer(mixer: Mixer, frame: Long, resume: Boolean)
    protected abstract fun syncPlaybackSpeed(mixer: Mixer, track: AudioTrack)

    protected fun isCurrent(generation: Long) = generation == prepareGeneration

    protected suspend fun awaitTrack(source: ChartTrackSource, generation: Long): Boolean {
        source.start()
        return withContext(Dispatchers.IO) { source.awaitReady() } && isCurrent(generation)
    }

    suspend fun prepare(trackSource: ChartTrackSource, key: String): Boolean {
        if (preparedKey == key && isReady) return true
        if (isReady || mixer != null) withContext(Dispatchers.IO) { release() }
        val generation = ++prepareGeneration
        val startedAt = SystemClock.uptimeMillis()
        var createdTrack: AudioTrack? = null
        var createdMixer: Mixer? = null
        return try {
            createdMixer = prepareMixer(trackSource, generation) ?: return false
            val rate = outputRate(trackSource.sampleRate)
            createdTrack = createAudioTrack(rate, FRAMES_PER_BUFFER, lowLatency = useLowLatency(rate))
            if (!isCurrent(generation)) return false
            sampleRate = rate
            mixer = createdMixer
            source = trackSource
            track = createdTrack
            startThread(createdMixer, createdTrack)
            preparedKey = key
            isReady = true
            applyConfigurationToMixer()
            Log.i(TAG, "ready in ${SystemClock.uptimeMillis() - startedAt}ms (streaming decode)")
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Log.w(TAG, "PCM preparation failed; the chart will play silently", error)
            if (isCurrent(generation)) release()
            false
        } finally {
            if (createdTrack != null && track !== createdTrack) runCatching { createdTrack.release() }
            if (createdMixer != null && mixer !== createdMixer) createdMixer.release()
            if (source !== trackSource) trackSource.close()
        }
    }

    override fun play() {
        if (!isReady) return
        enqueue(Command(Type.PLAY))
    }

    override fun pause() {
        if (!isReady) return
        enqueue(Command(Type.PAUSE))
    }

    protected fun seek(chartTimeMs: Double, frame: Long, playAfterSeek: Boolean) {
        latestSeekGeneration++
        requestedSeekPositionMs = clampTime(chartTimeMs)
        requestedSeekToken = latestSeekGeneration
        enqueue(Command(Type.SEEK, frame, generation = latestSeekGeneration, playAfterSeek = playAfterSeek))
    }

    protected fun clampTime(ms: Double) =
        ms.coerceIn(0.0, if (chartDurationMs > 0) chartDurationMs else Double.MAX_VALUE)

    /** Live download statistics while the track is still streaming, or null when it is cached. */
    override fun downloadProgress(): TrackDownloadProgress? = source?.downloadProgress

    /** Audible chart position in milliseconds, extrapolated from the last AudioTrack timestamp. */
    override fun chartPositionMs(): Double {
        if (!isReady) return 0.0
        if (requestedSeekToken > appliedSeekToken) return requestedSeekPositionMs
        val frame = clock.positionFrameAt(System.nanoTime()).toLong().coerceAtLeast(0L)
        return clampTime(chartTimeForFrame(frame))
    }

    override fun setMusicVolume(value: Float) {
        musicVolume = value.coerceIn(0f, 1f)
    }

    override fun setSfxEnabled(enabled: Boolean) {
        sfxEnabled = enabled
    }

    override fun setPlaybackSpeed(value: Float) {
        val clamped = value.coerceIn(0.1f, maxSpeed)
        if (clamped == pendingSpeed) return
        pendingSpeed = clamped
        enqueue(Command(Type.SPEED))
    }

    override fun stopSfx() {
        enqueue(Command(Type.STOP_VOICES))
    }

    protected fun publish(events: List<Event>) = enqueue(Command(Type.SET_EVENTS, events = events))

    private fun enqueue(command: Command<Event>) {
        commands.add(command)
        synchronized(wakeLock) { wakeLock.notifyAll() }
    }

    private fun startThread(mixer: Mixer, track: AudioTrack) {
        running = true
        clock = ChartAudioClock(sampleRate, maxSpeed.toDouble())
        clock.reset(0.0, System.nanoTime(), playing = false)
        mixThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            mixLoop(mixer, track, ShortArray(FRAMES_PER_BUFFER * 2))
        }, "ChartAudioMix").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    protected fun drainCommands(mixer: Mixer, track: AudioTrack) {
        while (true) {
            val command = commands.poll() ?: return
            when (command.type) {
                Type.PLAY -> if (!mixPlaying) {
                    runCatching { track.play() }.onFailure { Log.w(TAG, "AudioTrack.play failed", it) }
                    mixPlaying = true
                    clock.setPlaying(true, System.nanoTime())
                    mixer.restoreAtCurrentFrame()
                    syncPlaybackSpeed(mixer, track)
                }
                Type.PAUSE -> pausePlayback(mixer, track)
                Type.SEEK -> {
                    if (command.generation != latestSeekGeneration) continue
                    val resume = mixPlaying || command.playAfterSeek
                    runCatching { track.pause() }
                    runCatching { track.flush() }
                    playheadBase = runCatching { track.playbackHeadPosition.toLong() }.getOrDefault(0L)
                    seekMixer(mixer, command.frame, resume)
                    trackFrameBase = command.frame
                    clock.reset(command.frame.toDouble(), System.nanoTime(), playing = resume)
                    if (resume) runCatching { track.play() }
                    mixPlaying = resume
                    if (resume) syncPlaybackSpeed(mixer, track)
                    appliedSeekToken = command.generation
                    Log.i(TAG, "seek applied frame=${command.frame} playheadBase=$playheadBase playing=$mixPlaying")
                }
                Type.SPEED -> syncPlaybackSpeed(mixer, track)
                Type.SET_EVENTS -> command.events?.let(mixer::setEvents)
                Type.STOP_VOICES -> mixer.stopAllVoices()
            }
        }
    }

    protected fun writeBuffer(track: AudioTrack, buffer: ShortArray): Int {
        var written = 0
        while (written < buffer.size && running) {
            val count = runCatching {
                track.write(buffer, written, buffer.size - written)
            }.getOrDefault(-1)
            if (count <= 0) break
            written += count
        }
        if (written < buffer.size && running) {
            writeFailureCount++
            if (writeFailureCount <= 5) {
                Log.w(
                    TAG,
                    "AudioTrack write incomplete: wrote=$written/${buffer.size} " +
                        "state=${track.state} playState=${track.playState}",
                )
            }
        } else {
            writeFailureCount = 0
        }
        return written
    }

    // Ignore stale timestamps reported just after a flush.
    protected inline fun pollTimestamp(track: AudioTrack, frameAt: (AudioTimestamp) -> Long?) {
        if (++timestampCounter < TIMESTAMP_POLL_BUFFERS) return
        timestampCounter = 0
        val timestamp = AudioTimestamp()
        if (!runCatching { track.getTimestamp(timestamp) }.getOrDefault(false)) return
        val frame = frameAt(timestamp) ?: return
        val mixedFrame = mixer?.currentFrame ?: return
        val tolerance = sampleRate / 2
        if (frame > mixedFrame + tolerance || frame < mixedFrame - tolerance) return
        clock.onTimestamp(frame, timestamp.nanoTime)
    }

    protected fun waitForWork() {
        synchronized(wakeLock) {
            runCatching { wakeLock.wait(20) }
        }
    }

    override fun release() {
        running = false
        synchronized(wakeLock) { wakeLock.notifyAll() }
        mixThread?.let { thread ->
            runCatching { thread.join(1_000) }
        }
        mixThread = null
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        runCatching { track?.release() }
        track = null
        mixer?.release()
        mixer = null
        // Dropping the last reference frees the decoded track (tens of MB) with the preview.
        source = null
        commands.clear()
        isReady = false
        mixPlaying = false
        preparedKey = null
    }

    private enum class Type { PLAY, PAUSE, SEEK, SPEED, SET_EVENTS, STOP_VOICES }

    private class Command<Event>(
        val type: Type,
        val frame: Long = 0L,
        val events: List<Event>? = null,
        val generation: Long = 0L,
        val playAfterSeek: Boolean = false,
    )

    protected companion object {
        const val FRAMES_PER_BUFFER = 256
        private const val TIMESTAMP_POLL_BUFFERS = 8
        const val TAG = "PcmChartAudioEngine"
    }
}
