package org.rhythmeta.rhymes.ui.chart

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.preview.audio.ChartTrackSource
import org.rhythmeta.rhymes.preview.audio.TrackDownloadProgress
import org.rhythmeta.rhymes.preview.ongeki.OngekiSounds
import org.rhythmeta.rhymes.preview.chuni.audio.ChartStreamingVorbisTrack
import org.rhythmeta.rhymes.preview.chuni.audio.ChartTrackCache as ChuniCache
import org.rhythmeta.rhymes.preview.chuni.audio.PcmChartAudioEngine as ChuniEngine
import org.rhythmeta.rhymes.preview.mai.ChartAudioCacheIntegrity
import org.rhythmeta.rhymes.preview.mai.ChartAudioEvents
import org.rhythmeta.rhymes.preview.mai.ChartTrackCache as MaiCache
import org.rhythmeta.rhymes.preview.mai.audio.ChartStreamingTrack
import org.rhythmeta.rhymes.preview.mai.audio.PcmChartAudioEngine as MaiEngine

interface PreviewEngine {
    val isReady: Boolean
    fun downloadProgress(): TrackDownloadProgress?
    fun play()
    fun pause()
    fun stopSfx()
    fun seekTo(chartTimeMs: Double, playAfterSeek: Boolean = false)
    fun chartPositionMs(): Double
    fun setPlaybackSpeed(value: Float)
    fun setMusicVolume(value: Float)
    fun setSfxEnabled(enabled: Boolean)
    fun release()
}

private suspend fun MaiEngine.load(context: Context, data: PreviewData.Mai, repository: ChartPreviews): Boolean {
    val asset = data.asset ?: return false
    val cached = withContext(Dispatchers.IO) {
        MaiCache.cachedFile(context, asset)?.takeIf { ChartAudioCacheIntegrity.matches(it, asset.size, asset.sha256) }
    }
    if (cached != null && prepare(cached, asset.sha256)) {
        cached.setLastModified(System.currentTimeMillis())
        return true
    }
    if (prepare(ChartStreamingTrack(asset.size) { sink ->
        MaiCache.stream(context, asset, repository, sink::onChunk)
    }, "stream:${asset.sha256}")) return true
    currentCoroutineContext().ensureActive()
    val file = withContext(Dispatchers.IO) { MaiCache.ensure(context, asset, repository) }
    return prepare(file, asset.sha256)
}

private suspend fun ChuniEngine.load(context: Context, path: String, repository: ChartPreviews): Boolean {
    val cached = withContext(Dispatchers.IO) { ChuniCache.touch(context, path) }
    if (cached != null) {
        if (prepare(cached, "file:$path:${cached.length()}:${cached.lastModified()}")) return true
        withContext(Dispatchers.IO) { ChuniCache.evict(context, path) }
    }
    return prepare(ChartStreamingVorbisTrack { sink ->
        ChuniCache.stream(repository, context, path, sink::onTotalBytes, sink::onChunk)
    }, "stream:$path")
}

// Some OGKR entries have no music source. Keep the same sample clock for their cues.
private object EffectsOnlyTrack : ChartTrackSource {
    override val sampleRate = 48_000
    override fun start() = Unit
    override suspend fun awaitReady() = true
    override fun readFrames(startFrame: Long, out: ShortArray, outOffset: Int, frames: Int) = 0
    override fun close() = Unit
}

internal class PreviewPlayback(val data: PreviewData, val engine: PreviewEngine) {
    var position by mutableDoubleStateOf(0.0)
        private set
    var playing by mutableStateOf(false)
    var waiting by mutableStateOf(true)
    var audioError by mutableStateOf(false)
    var attempt by mutableIntStateOf(0)
    var boost by mutableStateOf(false)
    var progress by mutableStateOf<String?>(null)
    val visuals = PreviewVisuals(data)
    var scrubbing by mutableStateOf(false)
        private set
    private var resume = false

    fun toggle() {
        if (waiting) return
        if (position >= data.duration) {
            position = 0.0
            engine.seekTo(0.0)
        }
        boost = false
        playing = !playing
    }

    fun scrub(ms: Double) {
        if (waiting) return
        if (!scrubbing) {
            resume = playing
            scrubbing = true
            if (playing) engine.pause()
        }
        position = ms.coerceIn(0.0, data.duration.toDouble())
    }

    fun finish() {
        if (!scrubbing) return
        scrubbing = false
        engine.seekTo(position, playing && resume)
        resume = false
    }

    fun jump(previous: Boolean) {
        val target = when (data) {
            is PreviewData.Vorbis -> requireNotNull(visuals.analysis).jump(position.toFloat(), previous).toDouble()
            is PreviewData.Mai -> {
                val measure = kotlin.math.floor(data.timeline.beatFromMs(position) / 4)
                val start = data.timeline.msFromBeat(measure * 4)
                val delta = if (!previous) 1 else if (position - start < 200) -1 else 0
                data.timeline.msFromBeat((measure + delta).coerceAtLeast(0.0) * 4)
            }
        }
        scrub(target)
        finish()
    }

    suspend fun frames(rate: State<Float>) {
        var previous = 0L
        while (playing) withFrameNanos { now ->
            if (!scrubbing && playing) {
                val elapsed = if (previous == 0L) 0.0 else (now - previous) / 1_000_000.0
                val next = if (engine.isReady) engine.chartPositionMs() else position + elapsed * rate.value
                position = next.coerceIn(0.0, data.duration.toDouble())
                if (position >= data.duration) playing = false
            }
            previous = now
        }
    }
}

@Composable
internal fun rememberPreviewEngine(game: Game, track: String?): PreviewEngine {
    val context = LocalContext.current.applicationContext
    val engine = remember(game, track) {
        if (game == Game.MAIMAI) MaiEngine(context) else ChuniEngine(context, ongeki = game == Game.ONGEKI)
    }
    DisposableEffect(engine) { onDispose { engine.release() } }
    return engine
}

@Composable
internal fun PreviewPlayback.Bind(options: PreviewOptions, repository: ChartPreviews) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val rate = rememberUpdatedState(options.speed * if (boost) 1.5f else 1f)
    DisposableEffect(this, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                playing = false
                boost = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            engine.pause()
            engine.stopSfx()
        }
    }
    LaunchedEffect(this, attempt) {
        playing = false
        waiting = true
        audioError = false
        try {
            when (val source = data) {
                is PreviewData.Mai -> {
                    val pcm = engine as MaiEngine
                    val events = withContext(Dispatchers.Default) { ChartAudioEvents.prepare(source.chart.notes) }
                    pcm.configure(events, data.lead.toDouble(), data.duration.toDouble(), options.m.musicOffsetMs, options.m.sfxOffsetMs)
                    if (source.asset != null && !pcm.isReady) audioError = !pcm.load(context, source, repository)
                }
                is PreviewData.Vorbis -> {
                    val pcm = engine as ChuniEngine
                    val sounds = withContext(Dispatchers.Default) {
                        when (source) {
                            is PreviewData.Ongeki -> OngekiSounds.build(source.field)
                            is PreviewData.Chuni -> source.chart.sounds
                        }
                    }
                    pcm.configure(sounds, data.duration.toDouble())
                    if (!pcm.isReady) {
                        val path = source.track
                        audioError = if (path == null) !pcm.prepare(EffectsOnlyTrack, "effects-only")
                            else !pcm.load(context, path, repository)
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { audioError = true }
        engine.seekTo(position)
        waiting = false
        playing = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }
    LaunchedEffect(this, waiting, options.m, options.c, options.muted, rate.value) {
        engine.setPlaybackSpeed(rate.value)
        engine.setSfxEnabled(!options.muted)
        when (engine) {
            is MaiEngine -> {
                engine.setMusicVolume(options.m.musicVolume)
                engine.setJudgeVolume(options.m.judgeVolume)
                engine.setAnswerVolume(options.m.answerVolume)
                engine.setMusicOffsetMs(options.m.musicOffsetMs)
                engine.setSfxOffsetMs(options.m.sfxOffsetMs)
            }
            is ChuniEngine -> {
                engine.setMusicVolume(options.c.music)
                engine.setSfxVolume(options.c.effects)
            }
        }
    }
    LaunchedEffect(this) {
        while (isActive) {
            progress = engine.downloadProgress()?.let { "${it.percent}% · ${it.bytesPerSecond / 1024} KB/s" }
            delay(250)
        }
    }
    LaunchedEffect(this, playing) {
        if (!playing) {
            engine.pause()
            engine.stopSfx()
            return@LaunchedEffect
        }
        val original = view.keepScreenOn
        view.keepScreenOn = true
        try {
            engine.play()
            frames(rate)
        } finally {
            view.keepScreenOn = original
        }
    }
}
