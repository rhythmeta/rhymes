package org.rhythmeta.rhymes.preview.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams

internal fun createAudioTrack(rate: Int, framesPerBuffer: Int, lowLatency: Boolean): AudioTrack {
    val minBytes = AudioTrack.getMinBufferSize(
        rate,
        AudioFormat.CHANNEL_OUT_STEREO,
        AudioFormat.ENCODING_PCM_16BIT,
    )
    require(minBytes > 0) { "AudioTrack min buffer unavailable ($minBytes)" }
    val bufferBytes = maxOf(minBytes, framesPerBuffer * 2 * 2 * 4)
    return buildAudioTrack(rate, bufferBytes, lowLatency)
}

private fun buildAudioTrack(rate: Int, bufferBytes: Int, lowLatency: Boolean): AudioTrack =
    AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build(),
        )
        .setBufferSizeInBytes(bufferBytes)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setPerformanceMode(
            if (lowLatency) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
            else AudioTrack.PERFORMANCE_MODE_NONE,
        )
        .build()

/**
 * Fast tracks cannot time-stretch: on several devices a 48 kHz low-latency track rejects
 * `setPlaybackParams(speed != 1)`. Probe once with a throw-away track before choosing the
 * performance mode for the real one; if speed is unsupported we accept the slightly higher
 * output latency (the chart clock follows AudioTrack timestamps either way) so 0.5x-2x and the
 * long-press boost keep working.
 */
internal fun supportsPlaybackSpeed(rate: Int): Boolean {
    val minBytes = AudioTrack.getMinBufferSize(
        rate,
        AudioFormat.CHANNEL_OUT_STEREO,
        AudioFormat.ENCODING_PCM_16BIT,
    )
    if (minBytes <= 0) return false
    val probe = runCatching {
        buildAudioTrack(rate, maxOf(minBytes, 4096), lowLatency = true)
    }.getOrNull() ?: return false
    return try {
        probe.setVolume(0f)
        probe.play()
        val buffer = ShortArray(256)
        probe.write(buffer, 0, buffer.size)
        probe.playbackParams = PlaybackParams().setSpeed(1.5f).setPitch(1f)
        true
    } catch (error: Throwable) {
        false
    } finally {
        runCatching { probe.pause() }
        runCatching { probe.release() }
    }
}
