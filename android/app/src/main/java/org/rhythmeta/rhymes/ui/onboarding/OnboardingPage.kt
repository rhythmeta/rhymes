package org.rhythmeta.rhymes.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.home.HomeProfileCard
import org.rhythmeta.rhymes.ui.home.HomeToolCard
import org.rhythmeta.rhymes.ui.home.homeToolHeight
import org.rhythmeta.rhymes.ui.home.homeTools
import org.rhythmeta.rhymes.ui.profile.ProfileEditor
import org.rhythmeta.rhymes.ui.profile.storeProfile
import org.rhythmeta.rhymes.ui.settings.BundleSection
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.scroll.MochiScrollTransitions
import ui.feice.mochi.list.MochiEditableGridDefaults
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val players = listOf(
    Profile("demo-mai", "Sora", Game.MAIMAI, Server.INTL, "maimai DX"),
    Profile("demo-chuni", "Yuki", Game.CHUNITHM, Server.JP, "CHUNITHM"),
    Profile("demo-ongeki", "Hana", Game.ONGEKI, Server.JP, "ONGEKI"),
)

private val demoBests = players.associateWith { player ->
    Best(emptyList(), emptyList(), when (player.game) {
        Game.MAIMAI -> 14852.0
        Game.CHUNITHM -> 15.62
        Game.ONGEKI -> 17.523
    })
}

@Composable
internal fun OnboardingPage(
    firstRun: Boolean, needsProfile: Boolean, updates: CatalogUpdates,
    save: suspend ((Library) -> Library) -> Unit, finish: () -> Unit,
) {
    val pager = rememberPagerState { 4 }
    val scope = rememberCoroutineScope()
    val step = pager.currentPage
    fun move(to: Int) { scope.launch { pager.animateScrollToPage(to) } }

    var selected by rememberSaveable { mutableIntStateOf(0) }
    val activity = LocalActivity.current as MainActivity
    var editing by rememberSaveable { mutableStateOf(false) }
    val sheet = rememberMochiSheetState()
    LaunchedEffect(editing) { if (editing) sheet.show() }
    // Wait for both the persisted profile and the end of the sheet's exit animation.
    LaunchedEffect(firstRun, needsProfile, editing) {
        if (firstRun && !needsProfile && !editing) finish()
    }
    BackHandler(enabled = firstRun && needsProfile && !editing) {
        if (step > 0) move(step - 1) else activity.moveTaskToBack(true)
    }
    LaunchedEffect(updates, pager.settledPage) {
        if (pager.settledPage == 3) updates.checkAll()
    }
    val type = MochiTheme.textStyles
    val colors = MochiTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(MochiDefaults.groupedBackground()).safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) MochiBackButton(onClick = { move(step - 1) })
            Spacer(Modifier.weight(1f))
            if (!firstRun || step < 3) {
                MochiButton({ if (firstRun) editing = true else finish() }, style = MochiButtonStyle.Tonal) {
                    Text(appString(if (firstRun) R.string.text_create_profile else R.string.tour_skip))
                }
            }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
            if (page == 2) {
                FeatureWall(pager.settledPage == page && !pager.isScrollInProgress)
                return@HorizontalPager
            }
            val (title, hint) = when (page) {
                0 -> R.string.app_name to R.string.tour_intro
                1 -> R.string.tour_profiles to R.string.tour_switch
                else -> R.string.text_game_data to R.string.tour_download
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (page == 0) {
                    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(112.dp).scale(1.5f))
                }
                Text(appString(title), style = type.largeTitle.copy(textAlign = TextAlign.Center))
                Spacer(Modifier.height(8.dp))
                Text(appString(hint), style = type.bodyLarge.copy(textAlign = TextAlign.Center),
                    color = colors.onSurfaceVariant)
                if (page != 0) Spacer(Modifier.height(28.dp))
                Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (page == 1) {
                        val player = players[selected]
                        CompositionLocalProvider(LocalProfileBests provides demoBests) {
                            HomeProfileCard(player, demoBests[player], players, { id ->
                                selected = players.indexOfFirst { it.id == id }
                                true
                            }, {})
                        }
                    } else if (page == 3) {
                        Game.entries.forEach { game ->
                            val status by updates.status(game).collectAsState()
                            BundleSection(game, status, updates, compact = true, download = { start ->
                                activity.requestDownloadNotifications()
                                start()
                                CatalogService.start(activity)
                            })
                        }
                    }
                }
            }
        }
        MochiPageControl(pager)
        Spacer(Modifier.height(12.dp))
        MochiButton(
            onClick = { if (step < 3) move(step + 1) else if (firstRun) editing = true else finish() },
            modifier = Modifier.widthIn(min = 160.dp), minHeight = 54.dp,
        ) {
            MochiBlurText(appString(when {
                step < 3 -> R.string.tour_next
                firstRun -> R.string.text_create_profile
                else -> R.string.text_done
            }), style = type.bodyLarge)
        }
        Spacer(Modifier.height(16.dp))
    }
    if (firstRun) {
        val avatars = remember(activity) { AvatarFiles(activity.applicationContext) }
        var busy by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        MochiSheet(sheet, onDismiss = { editing = false }) {
            ProfileEditor(null, avatars, busy, cancel = { sheet.hide() }, save = { draft, cropped ->
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            withContext(NonCancellable) { storeProfile(null, draft, cropped, avatars, save) }
                            sheet.hide()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            busy = false
                        }
                    }
                }
            })
        }
        MochiDialog(visible = failed, onDismissRequest = { failed = false },
            title = appString(R.string.text_could_not_save_profile),
            message = appString(R.string.text_check_available_storage_and_retry),
            actions = persistentListOf(MochiDialogAction(appString(R.string.text_ok)) { failed = false }))
    }
}

@Composable
private fun FeatureWall(active: Boolean) {
    val tools = remember {
        (homeTools(true) + homeTools(false)).distinctBy { it.id }
            .filterNot { it.id == "scores" || it.id == "random" }
    }
    val gap = MochiEditableGridDefaults.Spacing
    val height = homeToolHeight()
    val width = 176.dp
    val shape = MochiRoundedRectangle(MochiListDefaults.SectionCorner)
    val carousel = remember { MochiScrollTransitions.carousel(minScale = 0.78f, minAlpha = 0.5f) }
    var touching by remember { mutableStateOf(false) }
    var elapsed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active, touching) {
        if (!active || touching) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                elapsed += (now - previous).coerceAtMost(50_000_000L) / 1_000_000_000f
                previous = now
            }
        }
    }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(appString(R.string.tour_features), style = MochiTheme.textStyles.largeTitle,
            modifier = Modifier.padding(vertical = 12.dp))
        BoxWithConstraints(
            Modifier.weight(1f).widthIn(max = 800.dp).fillMaxWidth().clipToBounds()
                .pointerInput(Unit) {
                    try {
                        awaitPointerEventScope {
                            while (true) {
                                touching = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                            }
                        }
                    } finally {
                        touching = false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val wallHeight = height * 4 + gap * 3
            val scale = (maxHeight / wallHeight).coerceIn(0.68f, 1f)
            val halfWidth = maxWidth / (2f * scale)
            Column(
                Modifier.verticalScroll(rememberScrollState()).height(wallHeight * scale)
                    .requiredHeight(wallHeight).scale(scale),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                repeat(4) { row ->
                    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                        // Wrap each card only once it has fully cleared the visible edge.
                        tools.forEachIndexed { index, tool ->
                            val direction = if (row % 2 == 0) -1 else 1
                            HomeToolCard(tool, null, Modifier.width(width).fillMaxHeight().graphicsLayer {
                                val period = tools.size.toFloat()
                                val position = index + row * 2.35f + direction * elapsed * (0.15f + row * 0.014f)
                                val centered = ((position + period / 2) % period + period) % period - period / 2
                                // Feed the continuous row offset into Mochi's carousel transition.
                                val x = centered * (width + gap).toPx()
                                val phase = (x / halfWidth.toPx()).coerceIn(-1f, 1f)
                                val depth = phase * phase
                                carousel(phase * abs(phase))
                                // Rotate around the center so crossing the midpoint never swaps pivots.
                                transformOrigin = TransformOrigin.Center
                                cameraDistance = size.width * 4f
                                rotationY = 34f * phase
                                translationX = x * (1f - 0.14f * depth)
                                // Fade the outermost slot before it wraps on wide displays.
                                alpha *= (period / 2 - abs(centered)).coerceIn(0f, 1f)
                            }.background(MochiDefaults.groupedContainer(), shape))
                        }
                    }
                }
            }
        }
    }
}
