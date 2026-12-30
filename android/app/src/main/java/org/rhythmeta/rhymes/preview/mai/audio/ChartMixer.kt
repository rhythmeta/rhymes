package org.rhythmeta.rhymes.preview.mai.audio

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tanh
import org.rhythmeta.rhymes.preview.audio.ChartTrackSource
import org.rhythmeta.rhymes.preview.audio.PcmMixer
import org.rhythmeta.rhymes.preview.mai.ChartSfxKind

/**
 * Pure, sample-accurate mixer for one music PCM stream plus the chart's SFX voices.
 *
 * The mix timeline is the music PCM frame position. Events are addressed in frames
 * (see [ChartMixEvents]) and are started at their exact sample offset inside a mix buffer, so
 * high-density sections cannot bunch several hits into one UI frame. The class has no Android
 * dependencies and is covered by JVM tests.
 */
internal class ChartMixer(
    private val sampleRate: Int,
    private val bank: ChartSfxSampleBank,
    maxVoices: Int = DEFAULT_MAX_VOICES,
    reserve: Int = DEFAULT_FADE_RESERVE,
    monoFadeMs: Double = DEFAULT_MONO_FADE_MS,
    evictFadeMs: Double = DEFAULT_EVICT_FADE_MS,
    maxFramesPerBuffer: Int = DEFAULT_MAX_FRAMES_PER_BUFFER,
) : PcmMixer<ChartMixEvent> {
    private val monoFadeFrames = (monoFadeMs * sampleRate / 1000.0).toInt().coerceAtLeast(1)
    private val voicePool = VoicePool(
        maxVoices = maxVoices.coerceAtLeast(1),
        reserve = reserve.coerceAtLeast(2),
        evictFadeFrames = (evictFadeMs * sampleRate / 1000.0).toInt().coerceAtLeast(1),
    )
    private val maxFrames = maxFramesPerBuffer.coerceAtLeast(64)
    private val musicBuffer = ShortArray(maxFrames * 2)
    private val mixBuffer = FloatArray(maxFrames * 2)
    private val layerVolumes = FloatArray(2)

    private var musicSource: ChartTrackSource? = null
    private var events: List<ChartMixEvent> = emptyList()
    private var touchHoldEvents: List<ChartMixEvent> = emptyList()
    private var eventCursor = 0

    override var currentFrame: Long = 0L
        private set

    var musicVolume: Float = 1f
    var answerVolume: Float = 1f
    var judgeVolume: Float = 1f
    var sfxEnabled: Boolean = true

    fun setMusicSource(source: ChartTrackSource?) {
        musicSource = source
    }

    /**
     * Publishes a new event list (chart load, offset change). The cursor is re-anchored at the
     * current frame so past events are not replayed; a touch-hold that covers the current frame is
     * restored as a looping voice.
     */
    override fun setEvents(newEvents: List<ChartMixEvent>) {
        events = newEvents.sortedBy { it.frame }
        touchHoldEvents = events.filter { it.hasTouchHoldLoop }
        reanchorCursor()
        restoreTouchHold()
    }

    fun seekToFrame(frame: Long) {
        currentFrame = frame.coerceAtLeast(0L)
        voicePool.stopAll()
        reanchorCursor()
        restoreTouchHold()
    }

    /** Stops every voice (pause, mute transition, page leave). */
    override fun stopAllVoices() {
        voicePool.stopAll()
    }

    /** Re-anchors after a pause: restores a touch-hold that covers the current frame. */
    override fun restoreAtCurrentFrame() {
        restoreTouchHold()
    }

    /**
     * Renders [frames] frames of interleaved stereo into [out] and advances the timeline.
     */
    fun render(out: ShortArray, frames: Int) {
        require(frames in 1..maxFrames) { "frames=$frames outside 1..$maxFrames" }
        require(out.size >= frames * 2) { "output buffer too small" }
        val bufferStart = currentFrame

        mixBuffer.fill(0f, 0, frames * 2)

        voicePool.updateLoops(bufferStart, monoFadeFrames)
        triggerEvents(bufferStart, frames)

        layerVolumes[0] = answerVolume
        layerVolumes[1] = judgeVolume
        val baseGain = 1f / sqrt(voicePool.audibleVoices.coerceAtLeast(1).toFloat())
        voicePool.render(mixBuffer, frames, bufferStart, layerVolumes, baseGain)

        addMusic(bufferStart, frames)

        writeOutput(out, frames)
        currentFrame += frames
    }

    override fun release() {
        voicePool.stopAll()
        musicSource?.close()
        musicSource = null
    }

    private fun triggerEvents(bufferStart: Long, frames: Int) {
        val bufferEnd = bufferStart + frames
        while (eventCursor < events.size && events[eventCursor].frame < bufferEnd) {
            val event = events[eventCursor]
            eventCursor++
            if (!sfxEnabled) continue
            val offset = (event.frame - bufferStart).coerceIn(0L, (frames - 1).toLong()).toInt()
            if (event.playsAnswer) {
                val sample = bank.sample(ChartSfxKind.ANSWER)
                if (sample != null) {
                    voicePool.start(
                        sample = sample,
                        layerIndex = 0,
                        monoGroupIndex = -1,
                        frame = event.frame,
                        offsetInBuffer = offset,
                        isLooping = false,
                        loopEnd = -1L,
                        monoFadeFrames = monoFadeFrames,
                    )
                }
            }
            for (kindOrdinal in event.judgeKinds) {
                val kind = ChartSfxKind.entries.getOrNull(kindOrdinal) ?: continue
                val sample = bank.sample(kind) ?: continue
                val looping = kind == ChartSfxKind.TOUCH_HOLD && event.hasTouchHoldLoop
                voicePool.start(
                    sample = sample,
                    layerIndex = 1,
                    monoGroupIndex = if (kind.mono) kindOrdinal else -1,
                    frame = event.frame,
                    offsetInBuffer = offset,
                    isLooping = looping,
                    loopEnd = if (looping) event.touchHoldEndFrame else -1L,
                    monoFadeFrames = monoFadeFrames,
                )
            }
        }
    }

    private fun addMusic(bufferStart: Long, frames: Int) {
        val source = musicSource ?: return
        val read = source.readFrames(bufferStart, musicBuffer, 0, frames)
        val volume = musicVolume
        var index = 0
        while (index < read * 2) {
            mixBuffer[index] += musicBuffer[index] / 32768f * volume
            index++
        }
    }

    private fun writeOutput(out: ShortArray, frames: Int) {
        var index = 0
        while (index < frames * 2) {
            val limited = softLimit(mixBuffer[index])
            out[index] = (limited * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            index++
        }
    }

    private fun reanchorCursor() {
        eventCursor = lowerBound(currentFrame)
    }

    private fun restoreTouchHold() {
        var hold: ChartMixEvent? = null
        for (event in touchHoldEvents) {
            if (event.frame > currentFrame) break
            if (currentFrame < event.touchHoldEndFrame) hold = event
        }
        val event = hold ?: return
        val kindOrdinal = ChartSfxKind.TOUCH_HOLD.ordinal
        val sample = bank.sample(ChartSfxKind.TOUCH_HOLD) ?: return
        voicePool.start(
            sample = sample,
            layerIndex = 1,
            monoGroupIndex = kindOrdinal,
            frame = currentFrame,
            offsetInBuffer = 0,
            isLooping = true,
            loopEnd = event.touchHoldEndFrame,
            monoFadeFrames = monoFadeFrames,
        )
    }

    private fun lowerBound(frame: Long): Int {
        var low = 0
        var high = events.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (events[mid].frame < frame) low = mid + 1 else high = mid
        }
        return low
    }

    /**
     * Soft knee limiter: transparent below 0.7, then bends smoothly towards 1.0 so summing many
     * voices can never clip past full scale.
     */
    private fun softLimit(value: Float): Float {
        val magnitude = abs(value)
        if (magnitude <= SOFT_KNEE) return value
        val limited = SOFT_KNEE + (1f - SOFT_KNEE) *
            tanh((magnitude - SOFT_KNEE) / (1f - SOFT_KNEE))
        return if (value < 0f) -limited else limited
    }

    companion object {
        const val DEFAULT_MAX_VOICES = 32
        const val DEFAULT_FADE_RESERVE = 8
        const val DEFAULT_MONO_FADE_MS = 15.0
        const val DEFAULT_EVICT_FADE_MS = 8.0
        const val DEFAULT_MAX_FRAMES_PER_BUFFER = 2048
        private const val SOFT_KNEE = 0.7f
    }
}
