package org.rhythmeta.rhymes.ui.chart

import org.rhythmeta.rhymes.ui.components.RhymesCompactLazyPage
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.sqrt
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.preview.BpmChangeFlash
import org.rhythmeta.rhymes.preview.ChartDensityData
import org.rhythmeta.rhymes.preview.ChartDensityLegend
import org.rhythmeta.rhymes.preview.ChartDensityTimeline
import org.rhythmeta.rhymes.preview.ChartRhythmData
import org.rhythmeta.rhymes.preview.ChartRhythmTimeline
import org.rhythmeta.rhymes.preview.chuni.ChartArt
import org.rhythmeta.rhymes.preview.chuni.ChartRenderer as ChuniRenderer
import org.rhythmeta.rhymes.preview.chuni.ChartUnavailable
import org.rhythmeta.rhymes.preview.chuni.HudPlayerArt
import org.rhythmeta.rhymes.preview.chuni.HudTitle
import org.rhythmeta.rhymes.preview.mai.*
import org.rhythmeta.rhymes.preview.mai.render.ChartRenderer
import org.rhythmeta.rhymes.preview.mai.render.TempoPainter
import org.rhythmeta.rhymes.preview.ongeki.OngekiRenderer
import org.rhythmeta.rhymes.ui.collectibles.CollectibleImages
import org.rhythmeta.rhymes.ui.collectibles.trophyImageBytes
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.chuniAjRibbon
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

// Lazy list items can leave composition while settings are expanded. Keep costly
// analysis and renderer preparation scoped to the loaded difficulty.
internal class PreviewVisuals(private val data: PreviewData) {
    // Keep the same 奏華 rank (BpRankTableRecord 22) across inline and full screen.
    val ongekiBattlePoint by lazy { kotlin.random.Random.nextInt(17_000, 19_000) }
    val maiRenderer by lazy { ChartRenderer() }
    val analysis = (data as? PreviewData.Vorbis)?.let { it.chart.analysis(it.duration) }
    val density by lazy {
        when (val source = data) {
            is PreviewData.Mai -> ChartDensityData.from(source.chart.notes, source.duration.toDouble())
            is PreviewData.Ongeki -> ChartDensityData.ongeki(source.field, source.duration.toDouble())
            is PreviewData.Vorbis -> ChartDensityData.from(requireNotNull(analysis).density)
        }
    }
    val rhythm by lazy {
        when (val source = data) {
            is PreviewData.Mai -> ChartRhythmData.from(source.chart, source.timeline)
            is PreviewData.Ongeki -> ChartRhythmData.ongeki(source.field, requireNotNull(analysis))
            is PreviewData.Vorbis -> ChartRhythmData.from(requireNotNull(analysis))
        }
    }

    private val mirroredDensity by lazy {
        ChartDensityData.ongeki((data as PreviewData.Ongeki).field, data.duration.toDouble(), true)
    }
    private val mirroredRhythm by lazy {
        ChartRhythmData.ongeki((data as PreviewData.Ongeki).field, requireNotNull(analysis), true)
    }
    fun density(mirror: Boolean) = if (mirror && data is PreviewData.Ongeki) mirroredDensity else density
    fun rhythm(mirror: Boolean) = if (mirror && data is PreviewData.Ongeki) mirroredRhythm else rhythm

    private data class StageKey(val art: ChartArt, val width: Float, val height: Float, val name: String, val rating: Double)
    private var stage: Pair<StageKey, ChuniRenderer>? = null

    fun chuniRenderer(art: ChartArt, width: Float, height: Float, name: String, rating: Double): ChuniRenderer {
        val key = StageKey(art, width, height, name, rating)
        stage?.takeIf { it.first == key }?.let { return it.second }
        return ChuniRenderer((data as PreviewData.Chuni).chart, art, width, height, name, rating)
            .also { stage = key to it }
    }
}

@Composable
private fun rememberPreviewBitmap(url: String?, sampleSize: Int): Bitmap? = key(url, sampleSize) {
    val context = LocalContext.current.applicationContext
    produceState<Bitmap?>(null) {
        if (url == null) return@produceState
        try {
            val file = CollectibleImages.resolve(context, url) ?: return@produceState
            value = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { value = null }
    }.value
}

@Composable
internal fun ChartPreviewPage(profile: Profile, rating: Double, song: CatalogSong, initial: CatalogChart,
                              repository: ChartPreviews, back: () -> Unit) {
    val game = profile.game
    var choices by remember(song, initial.type) { mutableStateOf(emptyList<PreviewChoice>()) }
    var index by rememberSaveable(song.id, initial.type) { mutableIntStateOf(-1) }
    val selected = choices.getOrNull(index)?.sheet ?: initial
    val context = LocalContext.current.applicationContext
    val catalog = LocalCatalogs.current[game]
    val hudTitle = key(catalog, profile.id, profile.title, profile.trophyId) {
        produceState<HudTitle?>(null) {
            if (game != Game.CHUNITHM || profile.title.isBlank()) return@produceState
            try {
                val item = catalog?.previewTrophy(profile) ?: return@produceState
                value = withContext(Dispatchers.Default) {
                    val image = item.trophyImageBytes()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    val picture = image?.takeIf { it.width == 608 && it.height >= 72 }
                    val type = item.rare?.toIntOrNull()
                    val frame = if (type == 4 || type == 6) chuniAjRibbon(type) else null
                    HudTitle(item.rare, picture ?: frame, showText = picture == null)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { value = null }
        }
    }
    val appearance = profile.previewAppearance.takeIf { game == Game.CHUNITHM }
    val ogPlate = remember(catalog, profile.previewAppearance, game) {
        if (game == Game.ONGEKI) catalog?.collectibles?.firstOrNull {
            it.kind == "ogPlate" && it.id == (profile.previewAppearance?.namePlateId ?: 1)
        }?.imageUrl else null
    }
    val namePlate = rememberPreviewBitmap(ogPlate ?: appearance?.namePlateUrl, sampleSize = 1)
    // The character occupies an 82 × 82 slot. Decode 1080px portraits once at quarter size.
    val character = rememberPreviewBitmap(appearance?.characterUrl, sampleSize = 4)
    val playerArt = remember(hudTitle.value, namePlate, character) {
        HudPlayerArt(hudTitle.value, namePlate, character)
    }
    val options = remember(game) { PreviewOptions(context, game) }
    val toast = rememberMochiToastState()
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current
    var sharing by remember { mutableStateOf(false) }
    var formats by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var data by remember(song, index, retry) { mutableStateOf<PreviewData?>(null) }
    var track by remember(song) { mutableStateOf<String?>(null) }
    var error by remember(song, index, retry) { mutableStateOf<Exception?>(null) }
    val model = catalog?.covers?.get(song.imageName)?.model?.collectAsState()?.value
    val jacket = model?.takeIf { game == Game.ONGEKI || it.startsWith("/") }
    var art by remember(song) { mutableStateOf<ChartArt?>(null) }
    var artError by remember(song, retry) { mutableStateOf(false) }
    LaunchedEffect(song, retry, jacket) {
        if (game == Game.CHUNITHM && (art == null || jacket != null)) {
            try {
                artError = false
                art = withContext(Dispatchers.IO) { ChartArt.load(jacket) { context.assets.open(it) } }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { artError = true }
        }
    }
    LaunchedEffect(song, initial.type, index, retry) {
        try {
            if (choices.isEmpty()) {
                choices = repository.options(game, song, initial.type)
                if (index !in choices.indices) {
                    index = choices.indexOfFirst { it.sheet === initial }.takeIf { game == Game.ONGEKI && it >= 0 } ?: choices.lastIndex
                    return@LaunchedEffect
                }
            }
            val loaded = repository.load(choices[index])
            track = loaded.track
            data = loaded
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e }
    }
    val engine = rememberPreviewEngine(game, track)
    val clock = remember(data, engine) { data?.let { PreviewPlayback(it, engine) } }
    if (!artError) clock?.Bind(options, repository)
    LaunchedEffect(options.m, options.c, options.ongekiSpeed, options.stealthField) { options.save() }

    if (full && clock != null && !artError) {
        Fullscreen(options.ongeki, { full = false }) {
            PreviewStage(clock, options, profile, rating, art, jacket, playerArt) { full = false }
        }
    } else RhymesCompactLazyPage(
        title = appString(R.string.text_chart_preview), listState = rememberLazyListState(), contentSpacing = 12.dp,
        navigationIcon = { MochiBackButton(onClick = back) },
        actions = {
            val source = data as? PreviewData.Mai
            if (source != null && clock != null) {
                if (sharing) MochiActivityIndicator()
                else MochiBarIconDropdown(expanded = formats, onExpandedChange = { formats = it },
                    items = ChartPackageFormat.entries.map { MochiItem(appString(R.string.text_share_chart_pack, it.fileSuffix)) }.toImmutableList(),
                    onItemClick = { choice ->
                        formats = false
                        val format = ChartPackageFormat.entries[choice]
                        sharing = true
                        scope.launch {
                            try {
                                val file = packageChart(context, repository, source, song.title, selected.difficulty, jacket, format)
                                shareChartPackage(activity, file, format, appString(R.string.text_share_chart_pack_detail))
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { toast.show(appString(R.string.text_could_not_package_charts_try_again_later)) }
                            finally { sharing = false }
                        }
                    }) { Symbol("share-2", label = appString(R.string.text_share_chart_pack_detail)) }
            }
        },
    ) {
        if (choices.size > 1 && index in choices.indices) item {
            MochiSegmentedControl(selectedIndex = index, onSelect = { index = it },
                items = choices.map { choice ->
                    when (val level = choice.sheet.level()) {
                        "WE", "宴" -> choice.sheet.difficulty.ifBlank { level }
                        "Re:M" -> "ReM"
                        else -> level
                    }
                }.toImmutableList(),
                modifier = Modifier.fillMaxWidth())
        }
        if (clock == null || artError) item {
            when {
                error is ChartUnavailable -> MochiEmptyState(
                    appString(R.string.text_no_chart_preview), Modifier.padding(top = 48.dp),
                    message = appString(R.string.text_this_chart_is_not_available_yet_try),
                    icon = { Symbol("music", size = 44) },
                    action = { MochiButton({ retry++ }) { Text(appString(R.string.text_retry)) } },
                )
                artError || error != null -> MochiListSection {
                    MochiListRow(if (artError) appString(R.string.text_could_not_load_preview) else appString(R.string.text_could_not_load_chart),
                        subtitle = appString(R.string.text_try_again_later), leading = { Symbol("cloud-off") })
                    MochiListRow(appString(R.string.text_retry), onClick = { retry++ }, chevron = true)
                }
                else -> Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                    MochiActivityIndicator()
                }
            }
        } else {
            item { PreviewStage(clock, options, profile, rating, art, jacket, playerArt) }
            item { Transport(clock, options) { full = true } }
            item { Density(clock, false, mirror = options.ongeki && options.c.mirror) }
            item {
                val scale = options.rhythm / if (options.keep) options.speed * (if (!options.mai && clock.boost) 1.5f else 1f) else 1f
                ChartRhythmTimeline(data = clock.visuals.rhythm(options.ongeki && options.c.mirror),
                    positionMs = { clock.position }, speedScale = scale, isPlaying = clock.playing)
            }
            item { ChartDensityLegend(clock.visuals.density.style) }
            if (clock.audioError || clock.data.track == null) item {
                MochiListSection {
                    if (clock.audioError) MochiListRow(appString(R.string.text_audio_failed_to_load_tap_to_retry), onClick = { clock.attempt++ })
                    else if (clock.data is PreviewData.Ongeki) MochiListRow(appString(R.string.text_no_music_track))
                    else MochiListRow(appString(R.string.text_no_audio))
                }
            }
            item { options.InlineSettings() }
        }
    }
    MochiToastHost(toast)
}

@Composable
private fun Fullscreen(portrait: Boolean, exit: () -> Unit, stage: @Composable () -> Unit) {
    val activity = LocalActivity.current
    val view = LocalView.current
    BackHandler(onBack = exit)
    DisposableEffect(activity, view) {
        val previous = activity?.requestedOrientation
        val controller = activity?.let { WindowCompat.getInsetsController(it.window, view) }
        val behavior = controller?.systemBarsBehavior
        activity?.requestedOrientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            if (previous != null) activity.requestedOrientation = previous
            if (behavior != null) controller.systemBarsBehavior = behavior
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { stage() }
}

private val exitTargetSize = 60.dp

@Composable
private fun PreviewStage(clock: PreviewPlayback, options: PreviewOptions, profile: Profile, rating: Double,
                         art: ChartArt?, jacket: String?, playerArt: HudPlayerArt, exitFullscreen: (() -> Unit)? = null) {
    val full = exitFullscreen != null
    val disabled = full && options.lock
    var reveal by remember(clock, full) { mutableIntStateOf(0) }
    LaunchedEffect(reveal, clock.scrubbing) {
        if (reveal != 0 && !clock.scrubbing) { delay(2500); reveal = 0 }
    }
    val frame = when {
        full && options.ongeki -> Modifier.aspectRatio(OngekiRenderer.ASPECT_RATIO, matchHeightConstraintsFirst = true)
        options.ongeki -> Modifier.fillMaxWidth().aspectRatio(OngekiRenderer.ASPECT_RATIO)
        full && options.mai -> Modifier.fillMaxSize()
        full -> Modifier.aspectRatio(16f / 9f)
        options.mai -> Modifier.fillMaxWidth().aspectRatio(1f)
        else -> Modifier.fillMaxWidth().layout { measurable, constraints ->
            val units = minOf(120, constraints.maxWidth / 16)
            val stage = measurable.measure(Constraints.fixed(16 * units, 9 * units))
            layout(constraints.maxWidth, stage.height) { stage.place((constraints.maxWidth - stage.width) / 2, 0) }
        }
    }.clip(MochiRoundedRectangle(if (full) 0.dp else MochiListDefaults.SectionCorner))
    BoxWithConstraints(frame.background(Color.Black), contentAlignment = Alignment.Center) {
        when (val data = clock.data) {
            is PreviewData.Mai -> MaiStage(data, clock, options, jacket, full)
            is PreviewData.Ongeki -> key(data) {
                OngekiStage(data, clock, options, profile, rating, jacket, playerArt.namePlate)
            }
            is PreviewData.Chuni -> if (art != null) {
                val name = profile.name
                val current by rememberUpdatedState(options.c)
                val scale by rememberUpdatedState(options.c.speedScale(options.speed * if (clock.boost) 1.5f else 1f))
                val draw = remember(art, data, name, rating, playerArt) {
                    Modifier.drawWithCache {
                        val renderer = clock.visuals.chuniRenderer(art, size.width, size.height, name, rating)
                        onDrawBehind { renderer.draw(drawContext.canvas.nativeCanvas, clock.position.toFloat(), current, scale, playerArt) }
                    }
                }
                Box(Modifier.fillMaxSize().then(draw))
                if (playerArt.title?.showText != false) {
                    val unit = maxWidth / 1920f
                    val style = TextStyle(fontSize = with(LocalDensity.current) { (unit * 22).toSp() },
                        fontWeight = FontWeight.Bold)
                    val title = remember(profile.title) { profile.chuniPreviewTitle() }
                    // Measure once against the full inner face. Only overflowing text scrolls.
                    val slot = art.hud.titleStrip.dst
                    val viewport = unit * (slot.width() - 26f)
                    Box(
                        Modifier.align(Alignment.TopStart).absoluteOffset(unit * slot.centerX() - viewport / 2, unit * slot.top)
                            .size(viewport, unit * slot.height()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(title, color = Color(0xff171717), style = style, maxLines = 1,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = unit * 40))
                    }
                }
            }
        }
        Box(Modifier.matchParentSize().pointerInput(clock, disabled) {
            if (!disabled) detectTapGestures(
                onTap = { if (full && !clock.waiting) reveal = if (reveal == 0) 1 else 0 },
                onDoubleTap = { reveal++; clock.toggle() },
                onLongPress = { if (clock.playing) clock.boost = true },
                onPress = { try { tryAwaitRelease() } finally { clock.boost = false } },
            )
        }.pointerInput(clock, disabled, clock.waiting) {
            if (disabled || clock.waiting) return@pointerInput
            var origin = 0.0
            var distance = 0f
            try {
                detectHorizontalDragGestures(onDragStart = { origin = clock.position; distance = 0f; reveal++ },
                    onDragEnd = clock::finish, onDragCancel = clock::finish) { _, dx ->
                    distance += dx
                    clock.scrub(origin + distance / size.width * clock.data.duration)
                }
            } finally { clock.finish() }
        })
        if (clock.waiting || (clock.data is PreviewData.Chuni && art == null)) MochiActivityIndicator()
        else if (!clock.playing && !clock.scrubbing) MochiBarIconButton(clock::toggle) {
            Symbol("play", size = 32, label = appString(R.string.text_play))
        }
        if (full && !disabled) {
            AnimatedVisibility(
                visible = reveal != 0 || clock.scrubbing,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                val inset = Modifier.displayCutoutPadding()
                val mask = remember {
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        .38f to Color.Black.copy(alpha = .72f),
                        1f to Color.Black.copy(alpha = .9f),
                    )
                }
                Density(clock, true, inset.background(mask)
                    .padding(start = 16.dp, end = exitTargetSize, top = 32.dp, bottom = 6.dp),
                    mirror = options.ongeki && options.c.mirror) { reveal++ }
            }
        }
        if (clock.boost || (BuildConfig.DEBUG && clock.progress != null && (!full || (!options.mai && reveal == 0 && !clock.scrubbing)))) {
            val bottom = if (options.mai && !full && options.m.showBreakCount) {
                maxOf(34.dp, maxHeight * .1f)
            } else 10.dp
            Text(if (clock.boost) "1.5×" else clock.progress.orEmpty(), color = Color.White,
                style = MochiTheme.textStyles.footnote, modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = bottom))
        }
        if (exitFullscreen != null) {
            // Keep the entire reserved corner above the timeline and stage gesture layers.
            Box(
                Modifier.align(Alignment.BottomEnd).displayCutoutPadding().size(exitTargetSize)
                    .clickable(interactionSource = null, indication = mochiPressIndication(MochiCapsule),
                        role = Role.Button, onClick = exitFullscreen),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(40.dp).background(Color.Black.copy(alpha = .48f), MochiCapsule),
                    contentAlignment = Alignment.Center) {
                    Symbol("minimize", Color.White, label = appString(R.string.text_exit_fullscreen))
                }
            }
        }
    }
}

@Composable
private fun MaiStage(data: PreviewData.Mai, clock: PreviewPlayback, options: PreviewOptions, jacket: String?, full: Boolean) {
    val context = LocalContext.current.applicationContext
    val sensor by produceState<android.graphics.Bitmap?>(null) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("maimai/chart/sensor.webp").use { BitmapFactory.decodeStream(it) }
        }
    }
    val cover by produceState<android.graphics.Bitmap?>(null, jacket, data, clock.progress == null, clock.waiting) {
        value = withContext(Dispatchers.IO) {
            val cached = data.asset?.let { ChartTrackCache.cachedFile(context, it) }
            cached?.let { Mp3CoverArt.read(it) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                ?: jacket?.let { BitmapFactory.decodeFile(it) }
        }
    }
    val renderer = clock.visuals.maiRenderer
    val config = options.m.toRenderConfig(appString(R.string.text_combo), appString(R.string.text_no_ex))
    val stage = if (full) config.copy(showBpm = false, showNoteTotal = false, showBreakCount = false) else config
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = if (full) minOf(maxHeight, maxWidth * .6f) else maxWidth
        Canvas(Modifier.size(side)) {
            renderer.render(drawContext.canvas.nativeCanvas, size.minDimension, data.chart,
                data.timeline.beatFromMs(clock.position), stage, clock.playing, cover, sensor,
                if (clock.boost && !full) 1.5f else 1f)
        }
        if (full) {
            ChartFullscreenStats(data.chart, remember(data) { renderer.prepare(data.chart) },
                config.hudBreakNoExLabel.takeIf { config.showBreakCount }) { clock.position }
            FullscreenTempo(data.chart, clock, side, Modifier.align(Alignment.TopStart).displayCutoutPadding().padding(12.dp))
            val width = fullscreenRhythmWidth(maxWidth.value, maxHeight.value, side.value, 54f).dp
            ChartRhythmTimeline(modifier = Modifier.align(Alignment.TopEnd).width(width).padding(top = 12.dp),
                data = clock.visuals.rhythm,
                positionMs = { clock.position }, speedScale = options.rhythm / if (options.keep) options.speed else 1f,
                isPlaying = clock.playing, showBpm = false)
        }
    }
}

@Composable
private fun Density(clock: PreviewPlayback, full: Boolean, modifier: Modifier = Modifier, mirror: Boolean = false, reveal: () -> Unit = {}) {
    ChartDensityTimeline(
        data = clock.visuals.density(mirror),
        positionMs = { clock.position },
        onScrubStart = { reveal(); clock.scrub(it) },
        onScrub = clock::scrub,
        onScrubEnd = clock::finish,
        modifier = modifier,
        enabled = !clock.waiting,
        onDarkBackground = full,
    )

}

@Composable
private fun Transport(clock: PreviewPlayback, options: PreviewOptions, enterFullscreen: () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        MochiBarIconButton({ options.muted = !options.muted }, modifier = Modifier.align(Alignment.CenterStart),
            enabled = options.mai || !clock.waiting) {
            Symbol(if (options.muted) "volume-x" else "volume-2", label = if (options.muted) appString(R.string.text_enable_hit_sounds) else appString(R.string.text_disable_hit_sounds))
        }
        Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            MochiBarIconButton({ clock.jump(true) }, enabled = !clock.waiting) {
                Symbol("chevron-left", label = appString(R.string.text_previous_measure))
            }
            MochiBarIconButton(clock::toggle, enabled = !clock.waiting) {
                Symbol(if (clock.playing) "pause" else "play", label = if (clock.playing) appString(R.string.text_pause) else appString(R.string.text_play))
            }
            MochiBarIconButton({ clock.jump(false) }, enabled = !clock.waiting) {
                Symbol("chevron-right", label = appString(R.string.text_next_measure))
            }
        }
        MochiBarIconButton(enterFullscreen, modifier = Modifier.align(Alignment.CenterEnd)) {
            Symbol("maximize", label = appString(R.string.text_full_screen))
        }
    }
}

/** The lower-left corner of the lane comes closest to the disc. Keep a 4 dp gap. */
internal fun fullscreenRhythmWidth(width: Float, height: Float, diameter: Float, laneBottom: Float): Float {
    val radius = diameter / 2 + 4f
    val dy = (height / 2 - laneBottom).coerceIn(0f, radius)
    return (width / 2 - sqrt(radius * radius - dy * dy)).coerceAtLeast(0f)
}
@Composable
private fun FullscreenTempo(chart: Chart, clock: PreviewPlayback, stageSide: Dp, modifier: Modifier) {
    val tempo = remember { TempoPainter() }
    val timeline = remember(chart) { TimingTimeline.fromChart(chart) }
    val presses = remember(chart) { ChartKeyDensity.pressTimes(chart.notes) }
    val flash = remember(chart) { BpmChangeFlash() }
    Canvas(modifier.fillMaxSize()) {
        val ms = clock.position
        val beat = timeline.beatFromMs(ms)
        val bpm = timeline.bpmAtBeat(beat)
        drawIntoCanvas { canvas ->
            tempo.draw(
                canvas = canvas.nativeCanvas,
                radius = stageSide.toPx() * .45f,
                padding = 0f,
                currentBpm = bpm,
                currentBeats = beat,
                divisor = timeline.divisorAtBeat(beat),
                keysPerSecond = ChartKeyDensity.keysPerSecond(presses, ms),
                bpmFlashColor = flash.colorFor(bpm, clock.playing, ChartConstants.Colors.WHITE),
            )
        }
    }
}
