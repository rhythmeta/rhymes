package org.rhythmeta.rhymes.ui.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.chuni.*
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.ml.chuni.*
import org.rhythmeta.rhymes.core.ml.requiredPacks
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import org.rhythmeta.rhymes.ui.song.RecordScoreSheet
import org.rhythmeta.rhymes.ui.song.ScoreEntryTarget
import org.rhythmeta.rhymes.ui.song.display
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiBlurCrossfade
import ui.feice.mochi.effect.content.MochiBlurTransition
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.MochiTheme

private sealed interface ScanPanel {
    data class Code(val value: String) : ScanPanel
    class Match(val reading: State<ScanReading>, val row: SongRow) : ScanPanel
    data class Notice(val title: String, val subtitle: String? = null, val chevron: Boolean = true,
        val action: (() -> Unit)? = null) : ScanPanel
}

@Composable
internal fun ScannerPage(
    active: Boolean, profile: Profile?, history: List<Play>, showSong: (String) -> Unit,
    openImport: (String) -> Unit, scanData: () -> Unit, staticData: () -> Unit,
    profiles: () -> Unit, record: suspend (Play) -> Unit,
) {
    val context = LocalContext.current
    val catalog = LocalCatalogs.current[profile?.game]
    val app = context.applicationContext as RhymesApplication
    val files = app.scanFiles
    val account by app.cloud.api.session.collectAsState()
    val aliases = app.communityAliases.searchable(profile?.game ?: Game.MAIMAI, account?.user?.id)
    val boxes = remember(active) { context.getSharedPreferences("appearance", 0).getBoolean("boxes", false) }
    var overlay by remember { mutableStateOf<ScanOverlay?>(null) }
    fun report(bitmap: Bitmap, rotation: Int): ((List<ScanObservation>) -> Unit)? =
        if (!boxes) null else { observations ->
            overlay = ScanOverlay(bitmap.width, bitmap.height, rotation, observations)
        }
    val packs by files.states.collectAsState()
    val ready = profile != null && requiredPacks(profile.game).all { packs[it]?.ready == true }
    val mai = profile?.game != Game.CHUNITHM
    val permission = Manifest.permission.CAMERA
    var granted by remember(active) { mutableStateOf(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var requested by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(active, ready) {
        if (active && (mai || ready) && !granted && !requested) {
            requested = true
            request.launch(permission)
        }
    }
    val camera = remember { ScannerCameraController() }
    val sheet = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    val canAct = pageActionGuard(sheet)
    var saved by remember { mutableStateOf(false) }
    var entry by remember { mutableStateOf<ScoreEntryTarget?>(null) }
    var image by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Uri?>(null) }
    var reading by remember { mutableStateOf<ScanReading?>(null) }
    var code by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var processing by remember { mutableStateOf(false) }
    var landscape by remember { mutableStateOf(false) }
    var resultRotation by remember { mutableIntStateOf(0) }
    var generation by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf<ScanSession?>(null) }
    var frameJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun resume() {
        frameJob?.cancel()
        overlay = null
        image = null
        saved = false
        code = null
        reading = null
        failure = null
        generation++
    }

    LaunchedEffect(active, ready, profile, catalog, aliases, generation) {
        if (!active || !ready || catalog == null) return@LaunchedEffect
        val owner = try {
            withContext(Dispatchers.Default) { ScanSession(files, profile, catalog, aliases) }
        } catch (e: LinkageError) {
            failure = appString(R.string.text_cannot_load_runtime_clear_it_and_download)
            return@LaunchedEffect
        }
        failure = null
        session = owner
        try { awaitCancellation() } finally {
            if (session === owner) session = null
            withContext(NonCancellable + Dispatchers.Default) { owner.close() }
        }
    }
    LaunchedEffect(active) {
        if (!active) {
            overlay = null
            frameJob?.cancel()
            if (image == null) { reading = null; code = null }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            frameJob?.cancel()
            reading = null
            code = null
            failure = null
            saved = false
            overlay = null
            image = uri
        }
    }
    LaunchedEffect(image, session, active) {
        if (!active) return@LaunchedEffect
        val uri = image ?: return@LaunchedEffect
        val owner = session
        processing = true
        try {
            val (qr, found) = withContext(Dispatchers.Default) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > 2560) {
                        fun scaled(n: Int) = if (mai) (n * (2560f / longest)).toInt() else (n * (2560.0 / longest)).roundToInt()
                        decoder.setTargetSize(scaled(info.size.width).coerceAtLeast(1), scaled(info.size.height).coerceAtLeast(1))
                    }
                }
                try {
                    val qr = readSgwCode(bitmap)
                    qr to if (qr == null) owner?.read(bitmap, photo = true, landscape = false) else null
                } finally { bitmap.recycle() }
            }
            code = qr
            reading = found
            if (qr == null && found == null && owner != null) {
                toast(appString(R.string.text_no_matching_song_scan_again))
                image = null
            }
        } catch (e: CancellationException) { throw e }
        catch (e: LinkageError) { failure = appString(R.string.text_cannot_load_runtime_clear_it_and_download) }
        catch (e: Exception) { failure = e.localizedMessage ?: appString(R.string.text_recognition_failed) }
        finally { processing = false }
    }
    LaunchedEffect(active, image, reading, entry) {
        if (active && image != null && reading != null && entry == null) {
            delay(5000)
            resume()
        }
    }
    BackHandler(active && image != null && entry == null) { resume() }

    var lastScan by remember { mutableLongStateOf(0L) }
    var lastSeen by remember { mutableLongStateOf(0L) }
    val backdrop = rememberMochiBackdrop(background = Color.Black)
        .takeIf { active && MochiTheme.materials.controlGlass != null }
    val preview = Modifier.fillMaxSize().mochiBackdropSource(backdrop).background(Color.Black)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (granted && active) {
            ScannerCameraPreview(true, mai, image == null && entry == null,
                isProcessingFrame = { frameJob?.isActive == true }, controller = camera,
                onFrame = { bitmap, rotation, sideways ->
                    if (frameJob?.isActive == true || entry != null || image != null) bitmap.recycle()
                    else frameJob = scope.launch {
                        try {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastScan >= 700L) {
                                lastScan = now
                                val qr = withContext(Dispatchers.Default) { readSgwCode(bitmap) }
                                if (qr != null) lastSeen = now
                                if (qr != null || now - lastSeen > 1500L) code = qr
                            }
                            val owner = session ?: return@launch
                            val result = withContext(Dispatchers.Default) { owner.read(bitmap, false, sideways, report(bitmap, rotation)) }
                            if (owner === session && image == null && entry == null) {
                                // Keep the last angle while the outgoing result animates away.
                                if (result != null) resultRotation = if (!mai && sideways) rotation else 0
                                reading = result
                                failure = null
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (e: LinkageError) { failure = appString(R.string.text_cannot_load_runtime_clear_it_and_download) }
                        catch (e: Exception) { failure = e.localizedMessage ?: appString(R.string.text_recognition_failed) }
                    }.also { it.invokeOnCompletion { bitmap.recycle() } }
                }, onLandscapeChanged = {
                    if (it != landscape) {
                        landscape = it
                        frameJob?.cancel()
                        if (image == null && entry == null) {
                            reading = null
                            overlay = null
                        }
                    }
                }, onError = { if (it != null && image == null) failure = it }, modifier = preview)
        } else {
            Box(preview)
            if (!granted) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Symbol("camera", Color.White, 48)
                Text(appString(R.string.text_camera_access_is_required_for_live_scanning), color = Color.White)
                MochiButton({ request.launch(permission) }) { Text(appString(R.string.text_allow_camera_access)) }
            }
        }
        if (boxes && active && image == null && code == null) overlay?.let { ScannerDebugOverlay(it, Modifier.fillMaxSize()) }
        Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp)) {
            if (image != null) MochiBarIconButton({ resume() }) { Symbol("x", label = appString(R.string.text_back_to_live_scan)) }
            val openAlbum = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            if (backdrop == null) {
                MochiBarIconButton(openAlbum) { Symbol("images", label = appString(R.string.text_choose_photo)) }
            } else {
                val presses = remember { MutableInteractionSource() }
                MochiGlassSurface(
                    backdrop = backdrop,
                    interactionSource = presses,
                    modifier = Modifier.size(MochiButtonDefaults.BarItemSize).clickable(
                        interactionSource = presses, indication = null, role = Role.Button, onClick = openAlbum,
                    ),
                ) {
                    Symbol("images", tint = LocalContentColor.current, label = appString(R.string.text_choose_photo))
                }
            }
        }
        val hit = reading
        val qr = code
        val error = failure
        val panel = when {
            qr != null -> ScanPanel.Code(qr)
            processing -> ScanPanel.Notice(appString(R.string.text_scanning_photo))
            profile == null -> ScanPanel.Notice(appString(R.string.text_choose_player_profile), action = profiles)
            catalog == null -> ScanPanel.Notice(appString(R.string.text_download_song_library), action = staticData)
            !ready -> ScanPanel.Notice(appString(R.string.text_download_scan_resources), appString(R.string.text_download_runtimes_and_recognition_models_in_game), action = scanData)
            error != null -> ScanPanel.Notice(error, if (image == null) appString(R.string.text_tap_to_retry) else appString(R.string.text_back_to_live_scan), chevron = false) { resume() }
            hit != null -> key(hit.song, hit.chart, hit.isScore) {
                // Refresh OCR fields in place. Outgoing cards keep their last reading until the exit finishes.
                val latest = rememberUpdatedState(hit)
                remember { ScanPanel.Match(latest, hit.song.asRow(profile, catalog)) }
            }
            else -> null
        }
        val transition = remember {
            MochiBlurTransition(
                blur = 4.dp, scale = 0.8f, slide = 0.65f, exitScale = 0.94f,
                enter = MochiSprings.bouncy(510, extraBounce = 0.16, visibilityThreshold = 0.001f),
                exit = MochiSprings.smooth(260),
            )
        }
        val capture = (panel as? ScanPanel.Match)?.takeIf {
            granted && image == null && it.reading.value.chart != null
        }
        val rotation = if (!mai && image == null && (panel == null || panel is ScanPanel.Match)) resultRotation else 0
        ScannerControls(rotation, shutter = {
            MochiBlurCrossfade(capture, transition = transition, direction = 1) { target ->
                val result = target?.reading?.value ?: return@MochiBlurCrossfade
                val chart = result.chart ?: return@MochiBlurCrossfade
                MochiBarIconButton({
                    val description = "${result.song.title} · ${chart.level()} · ${result.result?.display().orEmpty()}"
                    camera.capture(context, description) { toast(if (it) appString(R.string.text_photo_saved) else appString(R.string.text_photo_could_not_be_saved)) }
                }, enabled = target === capture) {
                    Box(Modifier.rotate(rotation.toFloat())) { Symbol("camera", label = appString(R.string.text_save_photo)) }
                }
            }
        }) {
            MochiBlurCrossfade(panel, transition = transition, direction = 1,
                contentAlignment = Alignment.BottomCenter) { displayed ->
                val current = displayed == panel
                when (displayed) {
                    null -> Unit
                    is ScanPanel.Code -> MochiListSection {
                        MochiListRow(appString(R.string.text_sgwcmaid_code), subtitle = appString(R.string.text_tap_to_import_maimai_scores_from_china),
                            leading = { Symbol("qr-code") }, chevron = true, enabled = current,
                            onClick = { resume(); openImport(displayed.value) })
                    }
                    is ScanPanel.Notice -> MochiListSection {
                        MochiListRow(displayed.title, subtitle = displayed.subtitle, enabled = current,
                            chevron = displayed.action != null && displayed.chevron,
                            onClick = displayed.action)
                    }
                    is ScanPanel.Match -> if (profile != null && catalog != null) {
                        val result by displayed.reading
                        val chart = result.chart
                        ScannerResultCard(result, displayed.row, profile.game, saved,
                            enabled = current && (!result.isScore || chart != null && !saved)) {
                            if (!canAct()) return@ScannerResultCard
                            if (!result.isScore) showSong(displayed.row.source)
                            else {
                                frameJob?.cancel()
                                entry = result.target(profile, catalog, history)
                                sheet.show()
                            }
                        }
                    }
                }
            }
        }
    }
    MochiSheet(state = sheet, onDismiss = { entry = null; resume() }) {
        entry?.let { target ->
            if (profile != null) RecordScoreSheet(profile, target, { sheet.hide() }) { play ->
                record(play)
                saved = true
                toast(appString(R.string.text_saved))
            }
        }
    }
}

// Measure the card in the camera's upright coordinates. Rotating the whole
// crossfade also rotates its slide direction and hit target, but not the shutter.
@Composable
private fun ScannerControls(rotation: Int, shutter: @Composable () -> Unit, card: @Composable () -> Unit) {
    Layout(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        content = { Box { shutter() }; Box { card() } },
    ) { children, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val margin = 16.dp.roundToPx()
        val controlsInset = 108.dp.roundToPx()
        val bottom = height - controlsInset
        val sideways = rotation == 90 || rotation == 270
        // Keep the rotated card clear of the album button and the root tab bar.
        val available = if (sideways) minOf(height - 2 * controlsInset, 460.dp.roundToPx()) else width
        val result = children[1].measure(Constraints(maxWidth = (available - 2 * margin).coerceAtLeast(0),
            maxHeight = if (sideways) width else height))
        val button = children[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(width, height) {
            val centerX = when (rotation) {
                90 -> margin + result.height / 2
                270 -> width - margin - result.height / 2
                else -> width / 2
            }
            val y = when {
                sideways -> (height - result.height) / 2
                rotation == 180 -> margin
                else -> bottom - result.height
            }
            result.placeWithLayer(centerX - result.width / 2, y) { rotationZ = rotation.toFloat() }
            button.place((width - button.width) / 2, bottom - result.height - 12.dp.roundToPx() - button.height)
        }
    }
}

private fun readSgwCode(bitmap: Bitmap): String? {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
    val value = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: ReaderException) { return null }
    return SgwcmaidDeepLink.extractCode(value)
}
