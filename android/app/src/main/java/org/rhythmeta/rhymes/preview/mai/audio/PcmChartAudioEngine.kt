package org.rhythmeta.rhymes.preview.mai.audio

import android.content.Context
import android.media.AudioTrack
import android.media.PlaybackParams
import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.preview.audio.ChartTrackSource
import org.rhythmeta.rhymes.preview.audio.PcmPlaybackEngine
import org.rhythmeta.rhymes.preview.audio.supportsPlaybackSpeed
import org.rhythmeta.rhymes.preview.mai.ChartAudioEvent

internal class PcmChartAudioEngine(context: Context) :
    PcmPlaybackEngine<ChartMixEvent, ChartMixer>(context, maxSpeed = 2f) {
    private var trackSpeedKnown = false

    @Volatile
    private var answerVolume = 1f

    @Volatile
    private var judgeVolume = 1f

    @Volatile
    private var leadInMs = 0.0

    @Volatile
    private var musicOffsetMs = 0

    @Volatile
    private var sfxOffsetMs = 0

    private var rawEvents: List<ChartAudioEvent> = emptyList()

    /** Prepares a cached track file (decoded in the background while playback starts). */
    suspend fun prepare(mp3File: File, sha256: String): Boolean =
        prepare(
            trackSource = ChartPcmStream(mp3File),
            key = "${sha256.lowercase()}:${mp3File.lastModified()}:${mp3File.length()}",
        )

    override suspend fun prepareMixer(source: ChartTrackSource, generation: Long): ChartMixer? {
        if (!awaitTrack(source, generation)) return null
        val bank = withContext(Dispatchers.IO) { ChartSfxSampleBank.load(appContext.assets, source.sampleRate) }
        if (!isCurrent(generation)) return null
        val mixer = ChartMixer(source.sampleRate, bank)
        mixer.setMusicSource(source)
        applyVolumes(mixer)
        return mixer
    }

    override fun useLowLatency(rate: Int) = supportsPlaybackSpeed(rate)

    fun configure(
        events: List<ChartAudioEvent>,
        leadInMs: Double,
        durationMs: Double,
        musicOffsetMs: Int,
        sfxOffsetMs: Int,
    ) {
        this.rawEvents = events
        this.leadInMs = leadInMs
        this.chartDurationMs = durationMs
        this.musicOffsetMs = musicOffsetMs
        this.sfxOffsetMs = sfxOffsetMs
        applyConfigurationToMixer()
    }

    override fun seekTo(chartTimeMs: Double, playAfterSeek: Boolean) {
        if (!isReady) return
        val targetFrame = AudioTimeline.frameForMusicPositionMs(
            AudioTimeline.musicPositionMs(chartTimeMs, leadInMs, musicOffsetMs),
            sampleRate,
        ).coerceAtLeast(0L)
        seek(chartTimeMs, targetFrame, playAfterSeek)
    }

    override fun chartTimeForFrame(frame: Long) =
        AudioTimeline.chartTimeForFrame(frame, leadInMs, musicOffsetMs, sampleRate)

    fun setAnswerVolume(value: Float) {
        answerVolume = value.coerceIn(0f, 1f)
    }

    fun setJudgeVolume(value: Float) {
        judgeVolume = value.coerceIn(0f, 1f)
    }

    /** Rebuilds the event frames and keeps the current chart position. */
    fun setSfxOffsetMs(offsetMs: Int) {
        if (offsetMs == sfxOffsetMs) return
        sfxOffsetMs = offsetMs
        applyConfigurationToMixer()
    }

    /**
     * Changes the music offset and re-seeks so the chart position does not jump. The mapping and its
     * inverse live in [AudioTimeline], so a non-zero offset never doubles.
     */
    fun setMusicOffsetMs(offsetMs: Int) {
        if (offsetMs == musicOffsetMs) return
        val chartPosition = chartPositionMs()
        musicOffsetMs = offsetMs
        seekTo(chartPosition, playAfterSeek = mixPlaying)
        applyConfigurationToMixer()
    }

    override fun applyConfigurationToMixer() {
        if (!isReady) return
        val events = ChartMixEvents.build(
            events = rawEvents,
            leadInMs = leadInMs,
            musicOffsetMs = musicOffsetMs,
            sfxOffsetMs = sfxOffsetMs.toDouble(),
            sampleRate = sampleRate,
        )
        publish(events)
    }

    private fun applyVolumes(mixer: ChartMixer) {
        mixer.musicVolume = musicVolume
        mixer.answerVolume = answerVolume
        mixer.judgeVolume = judgeVolume
        mixer.sfxEnabled = sfxEnabled
    }

    override fun mixLoop(mixer: ChartMixer, track: AudioTrack, buffer: ShortArray) {
        while (running) {
            drainCommands(mixer, track)
            if (!running) break
            if (!mixPlaying) {
                waitForWork()
                continue
            }
            applyVolumes(mixer)
            mixer.render(buffer, FRAMES_PER_BUFFER)
            writeBuffer(track, buffer)
            pollTimestamp(track) { timestamp ->
                trackFrameBase + ((timestamp.framePosition - playheadBase) and 0xFFFF_FFFFL)
            }
        }
    }

    override fun pausePlayback(mixer: ChartMixer, track: AudioTrack) {
        if (mixPlaying) runCatching { track.pause() }
        mixPlaying = false
        clock.setPlaying(false, System.nanoTime())
        mixer.stopAllVoices()
    }

    override fun seekMixer(mixer: ChartMixer, frame: Long, resume: Boolean) {
        // Restart the decoder only when the target lies outside the buffered range.
        source?.requestSeek(frame)
        mixer.seekToFrame(frame)
        trackSpeedKnown = false
    }

    /**
     * Applies [pendingSpeed] to the AudioTrack. This must happen while the track is playing: many
     * devices reject `playbackParams` on a stopped/paused track (the previous implementation
     * swallowed that exception, leaving the music at 1x while the visual clock was sped up).
     * The visual clock only changes when the track actually accepted the new rate.
     */
    override fun syncPlaybackSpeed(mixer: ChartMixer, track: AudioTrack) {
        if (!mixPlaying) return
        val target = pendingSpeed
        if (trackSpeedKnown && target == appliedSpeed) return
        val params = PlaybackParams().setSpeed(target).setPitch(1f)
        var failure: Throwable? = null
        var accepted = runCatching { track.playbackParams = params }
            .onFailure { failure = it }
            .isSuccess
        if (!accepted) {
            // Some devices only accept the change between pause/play; always resume afterwards so a
            // failed speed request cannot leave the mix silent.
            runCatching { track.pause() }
            accepted = runCatching { track.playbackParams = params }
                .onFailure { failure = it }
                .isSuccess
            runCatching { track.play() }
        }
        if (accepted) {
            appliedSpeed = target
            trackSpeedKnown = true
            clock.setSpeed(target, System.nanoTime())
        } else {
            Log.w(TAG, "AudioTrack rejected speed=$target, keeping $appliedSpeed", failure)
            pendingSpeed = appliedSpeed
        }
    }
}
