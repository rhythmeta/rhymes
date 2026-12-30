package org.rhythmeta.rhymes.preview.chuni.audio

import android.content.Context
import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * One decoded cue sample. [samples] is interleaved signed 16-bit PCM at the
 * bank's sample rate; [channels] is 1 (mono) or 2 (stereo). When
 * [loopEndFrame] > [loopStartFrame], a looping voice wraps inside that sample
 * range exactly like the reference Web Audio buffer source.
 */
data class SfxSample(
    val samples: ShortArray,
    val channels: Int = 1,
    val loopStartFrame: Int = 0,
    val loopEndFrame: Int = 0,
)

/**
 * Loads the CHUNPACK cue samples into memory for the PCM mixer.
 *
 * The APK carries the original FLAC assets; the first chart preview decodes them alongside the
 * music into the persistent [ChartSfxCache]. Subsequent previews read cached stereo PCM16
 * directly. The mixer keeps the original 48 kHz loop points at every music rate.
 */
class ChartSfxSampleBank private constructor(
    private val samples: Map<ChartSfxKind, SfxSample>,
) {
    fun sample(kind: ChartSfxKind): SfxSample? = samples[kind]

    companion object {
        private const val TAG = "ChartSfxSampleBank"
        const val ASSET_RATE = 48_000
        private const val ASSET_CHANNELS = 2

        /**
         * Prepares the persistent FLAC -> PCM cache at 48 kHz and loads the bank at its native rate.
         * Cancellation while converting propagates so leaving the preview stops work promptly;
         * other conversion failures degrade to an empty bank (the music still plays).
         */
        suspend fun load(context: Context): ChartSfxSampleBank =
            withContext(Dispatchers.IO) {
                val workerContext = coroutineContext
                val directory = ChartSfxCache.directory(context)
                try {
                    ChartSfxCache.ensure(
                        directory = directory,
                        openAsset = { path -> context.assets.open(path) },
                        isActive = {
                            workerContext.ensureActive()
                            true
                        },
                    )
                    loadFromCacheDirectory(directory)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Throwable) {
                    Log.w(TAG, "Unable to prepare PCM cue cache", error)
                    ChartSfxSampleBank(emptyMap())
                }
            }

        /** Loads already converted PCM files from [directory]; missing cues are skipped. */
        private fun loadFromCacheDirectory(directory: File): ChartSfxSampleBank {
            val loaded = HashMap<ChartSfxKind, SfxSample>()
            val byIndex = HashMap<Int, SfxSample>()
            for (kind in ChartSfxKind.entries) {
                try {
                    val sample = byIndex.getOrPut(kind.index) {
                        val shorts = ChartSfxCache.readPcm(directory, kind.index)
                        val loop = LOOPS[kind.index]
                        SfxSample(
                            samples = shorts,
                            channels = ASSET_CHANNELS,
                            loopStartFrame = loop?.first ?: 0,
                            loopEndFrame = loop?.second ?: 0,
                        )
                    }
                    loaded[kind] = sample
                } catch (error: Throwable) {
                    Log.w(TAG, "Unable to load cue ${kind.index}", error)
                }
            }
            return ChartSfxSampleBank(loaded)
        }

        // Loop ranges from the reference sfx/voices sample metadata (48 kHz frames).
        private val LOOPS = mapOf(
            3 to (139_429 to 180_563),
            5 to (139_429 to 180_563),
            12 to (178_265 to 262_589),
        )
    }
}
