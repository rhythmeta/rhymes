package org.rhythmeta.rhymes.preview.chuni.audio

import kotlin.math.ceil
import org.rhythmeta.rhymes.preview.audio.ChartTrackSource
import org.rhythmeta.rhymes.preview.audio.PcmMixer
import org.rhythmeta.rhymes.preview.chuni.ChartSound

/**
 * Chart position advances at playback speed, output always runs at 48 kHz. Only the music
 * reader changes stride. SFX sample positions and release durations are in output frames.
 */
internal class ChartMixer(
    private val sampleRate: Int,
    private val bank: ChartSfxSampleBank,
    private val maxFramesPerBuffer: Int = 2048,
) : PcmMixer<ChartSound> {
    private val voices = VoicePool()
    private val sourceRatio = sampleRate / 48_000.0
    private val music = ShortArray((ceil(maxFramesPerBuffer * sourceRatio * 3).toInt() + 2) * 2)
    private val mix = FloatArray(maxFramesPerBuffer * 2)
    private var source: ChartTrackSource? = null
    private var events: List<ChartSound> = emptyList()
    private var cursor = 0
    // Several transport commands may arrive between buffers. Only restore the final position.
    private var restoreLoopsOnly: Boolean? = null
    private var position = 0.0
    override val currentFrame get() = position.toLong()
    var speed = 1.0
        private set
    var musicVolume = 1f
    var sfxVolume = 1f
    var sfxEnabled = true
    private var musicGain = Float.NaN
    private var soundGain = Float.NaN

    fun setMusicSource(value: ChartTrackSource?) { source = value }

    override fun setEvents(newEvents: List<ChartSound>) {
        events = newEvents
        restoreAtCurrentFrame()
    }

    fun seekToFrame(frame: Long) {
        position = frame.coerceAtLeast(0).toDouble()
        voices.cut()
        restoreLoopsOnly = false
    }

    fun setSpeed(value: Double) {
        val next = value.coerceIn(0.1, 3.0)
        if (next == speed) return
        speed = next
        voices.cut()
        restoreLoopsOnly = true
    }

    val hasTail get() = voices.count > 0

    override fun stopAllVoices() {
        voices.cut()
        restoreLoopsOnly = null
    }

    fun renderTail(out: ShortArray, frames: Int) {
        mix.fill(0f, 0, frames * 2)
        voices.render(mix, frames)
        for (i in 0 until frames * 2) {
            out[i] = if (sfxEnabled) (mix[i] * soundGain).toInt().coerceIn(-32768, 32767).toShort() else 0
        }
    }

    override fun restoreAtCurrentFrame() {
        voices.clear()
        restoreLoopsOnly = false
    }

    private fun anchor(loopsOnly: Boolean) {
        cursor = 0
        while (cursor < events.size && events[cursor].frame < position) {
            val event = events[cursor++]
            if (event.stopFrame >= 0 && event.stopFrame <= position) continue
            val offset = (event.frame - position) / speed
            if (!event.kind.resumeOnSeek && (loopsOnly || offset < -2400)) continue
            start(event, offset)
        }
    }

    private fun start(event: ChartSound, offset: Double) {
        val sample = bank.sample(event.kind) ?: return
        val stop = if (event.stopFrame < 0) Double.POSITIVE_INFINITY else (event.stopFrame - position) / speed
        voices.start(event, sample, offset, stop, speed)
    }

    fun render(out: ShortArray, frames: Int) {
        require(frames in 1..maxFramesPerBuffer && out.size >= frames * 2)
        restoreLoopsOnly?.let { anchor(it) }
        restoreLoopsOnly = null
        mix.fill(0f, 0, frames * 2)
        while (cursor < events.size) {
            val event = events[cursor]
            val offset = (event.frame - position) / speed
            if (offset > frames - 1) break
            cursor++
            // Keep the silent bus running so unmuting also resumes in-progress holds.
            start(event, offset)
        }
        voices.render(mix, frames)
        val step = speed * sourceRatio
        val origin = position * sourceRatio
        val base = origin.toLong()
        val needed = (origin - base + (frames - 1) * step).toInt() + 2
        val read = source?.readFrames(base, music, 0, needed) ?: 0
        if (musicGain.isNaN()) musicGain = musicVolume
        if (soundGain.isNaN()) soundGain = sfxVolume
        for (frame in 0 until frames) {
            // setTargetAtTime with a 10 ms time constant at 48 kHz.
            musicGain += (musicVolume - musicGain) * SMOOTHING
            soundGain += (sfxVolume - soundGain) * SMOOTHING
            val at = origin - base + frame * step
            val index = at.toInt()
            val fraction = (at - index).toFloat()
            for (channel in 0..1) {
                val dest = frame * 2 + channel
                var value = if (sfxEnabled) mix[dest] * soundGain else 0f
                if (index < read) {
                    val a = music[index * 2 + channel].toInt()
                    val b = if (index + 1 < read) music[index * 2 + channel + 2].toInt() else a
                    value += (a + (b - a) * fraction) * musicGain
                }
                out[dest] = value.toInt().coerceIn(-32768, 32767).toShort()
            }
        }
        position += frames * speed
    }

    override fun release() {
        voices.clear()
        source?.close()
        source = null
    }

    private companion object {
        const val SMOOTHING = 0.0020811647f // 1 - exp(-1/480)
    }
}
