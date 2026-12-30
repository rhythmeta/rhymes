package org.rhythmeta.rhymes.preview.chuni.audio

import android.content.Context
import android.media.AudioTrack
import java.io.File
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.rhythmeta.rhymes.preview.audio.ChartTrackSource
import org.rhythmeta.rhymes.preview.audio.PcmPlaybackEngine
import org.rhythmeta.rhymes.preview.chuni.ChartSound
import org.rhythmeta.rhymes.preview.chuni.PreviewChart

internal class PcmChartAudioEngine(context: Context) :
    PcmPlaybackEngine<ChartSound, ChartMixer>(context, maxSpeed = 3f) {
    private var submittedFrames = 0L
    private var speedBase = 0L
    private var chart: PreviewChart? = null
    @Volatile
    private var sfxVolume = 1f

    /** Prepares a cached track file (decoded in memory while playback starts). */
    suspend fun prepare(file: File, key: String): Boolean =
        prepare(ChartPcmFileTrack(file), key)

    override suspend fun prepareMixer(source: ChartTrackSource, generation: Long): ChartMixer? {
        // Decode the bundled FLAC cues alongside the song download.
        val cues = CoroutineScope(kotlin.coroutines.coroutineContext).async(Dispatchers.IO) {
            ChartSfxSampleBank.load(appContext)
        }
        try {
            if (!awaitTrack(source, generation)) return null
            val bank = cues.await()
            if (!isCurrent(generation)) return null
            val mixer = ChartMixer(source.sampleRate, bank)
            mixer.setMusicSource(source)
            applyVolumes(mixer)
            return mixer
        } finally {
            cues.cancel()
        }
    }

    override fun outputRate(sourceRate: Int) = ChartSfxSampleBank.ASSET_RATE

    override fun useLowLatency(rate: Int) = true

    /** Publishes the chart whose SFX events are baked into the music PCM. */
    fun configure(chart: PreviewChart, durationMs: Double) {
        this.chart = chart
        this.chartDurationMs = durationMs
        applyConfigurationToMixer()
    }

    override fun seekTo(chartTimeMs: Double, playAfterSeek: Boolean) {
        if (!isReady) return
        val target = clampTime(chartTimeMs)
        seek(target, (target * sampleRate / 1000).roundToLong(), playAfterSeek)
    }

    override fun chartTimeForFrame(frame: Long) = frame * 1000.0 / sampleRate

    fun setSfxVolume(value: Float) {
        sfxVolume = value.coerceIn(0f, 1f)
    }

    override fun applyConfigurationToMixer() {
        if (!isReady) return
        publish(chart?.sounds ?: return)
    }

    private fun applyVolumes(mixer: ChartMixer) {
        mixer.musicVolume = musicVolume
        mixer.sfxVolume = sfxVolume
        mixer.sfxEnabled = sfxEnabled
    }

    override fun mixLoop(mixer: ChartMixer, track: AudioTrack, buffer: ShortArray) {
        trackFrameBase = 0L
        speedBase = 0L
        submittedFrames = 0L
        playheadBase = 0L
        appliedSpeed = 1f
        var draining = false
        while (running) {
            drainCommands(mixer, track)
            if (!running) break
            if (!mixPlaying && !mixer.hasTail) {
                if (draining) {
                    // A streaming track drains its queue on stop and resets its playback head.
                    runCatching { track.stop() }
                    trackFrameBase = mixer.currentFrame
                    submittedFrames = 0L
                    speedBase = 0L
                    playheadBase = 0L
                    draining = false
                }
                waitForWork()
                continue
            }
            applyVolumes(mixer)
            draining = true
            if (mixPlaying) mixer.render(buffer, FRAMES_PER_BUFFER)
            else mixer.renderTail(buffer, FRAMES_PER_BUFFER)
            submittedFrames += writeBuffer(track, buffer) / 2
            if (!mixPlaying) {
                trackFrameBase = mixer.currentFrame
                speedBase = submittedFrames
                continue
            }
            pollTimestamp(track) { timestamp ->
                if (timestamp.nanoTime <= 0L) return@pollTimestamp null
                val delta = (timestamp.framePosition - playheadBase) and 0xFFFF_FFFFL
                // Queued frames from the previous rate still use its old clock mapping.
                if (delta < speedBase) return@pollTimestamp null
                trackFrameBase + ((delta - speedBase) * appliedSpeed.toDouble()).roundToLong()
            }
        }
    }

    override fun pausePlayback(mixer: ChartMixer, track: AudioTrack) {
        // Keep the track running until the release tails have drained.
        mixer.stopAllVoices()
        mixPlaying = false
        clock.setPlaying(false, System.nanoTime())
    }

    override fun seekMixer(mixer: ChartMixer, frame: Long, resume: Boolean) {
        mixer.seekToFrame(frame)
        if (!resume) mixer.restoreAtCurrentFrame()
        submittedFrames = 0L
        speedBase = 0L
    }

    override fun syncPlaybackSpeed(mixer: ChartMixer, track: AudioTrack) {
        val target = pendingSpeed
        if (target == appliedSpeed) return
        trackFrameBase = mixer.currentFrame
        speedBase = submittedFrames
        appliedSpeed = target
        mixer.setSpeed(target.toDouble())
        clock.setSpeed(target, System.nanoTime())
    }
}
