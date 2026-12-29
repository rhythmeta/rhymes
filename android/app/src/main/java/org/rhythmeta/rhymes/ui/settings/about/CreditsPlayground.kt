// Copyright 2026, mochi-compose contributors
// SPDX-License-Identifier: Apache-2.0

// Adapted from the Mochi Compose demo for rhymes, without the skewer.
package org.rhythmeta.rhymes.ui.settings.about

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil.imageLoader
import coil.request.ImageRequest
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.Symbol
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.content.MochiBlurVisibility
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.emphasized
import ui.feice.mochi.utils.rememberMochiHaptics

internal class Credit(val name: String, val initials: String, val detail: String,
                     val url: String? = null, val avatarId: Int? = null)

private fun credits() = listOf(
    Credit("charaDiana", "CD", appString(R.string.text_thank_you_for_supporting_rhymes)),
    Credit("Keritial", "K", appString(R.string.text_thank_you_for_supporting_rhymes), "https://github.com/Keritial", 50075277),
    Credit(appString(R.string.text_diving_fish), "DF", appString(R.string.text_diving_fish_provides_score_lookup_and_community), "https://www.diving-fish.com/", 19224513),
    Credit(appString(R.string.text_lxns), "LX", appString(R.string.text_lxns_provides_song_data_aliases_and_scores), "https://maimai.lxns.net/", 63868458),
    Credit("arcade-songs", "AS", appString(R.string.text_song_data), "https://arcade-songs.zetaraku.dev/", 9212875),
    Credit("ADX / adx-dl", "ADX", appString(R.string.text_chart_resource_index_and_metadata_under_cc), "https://github.com/AdingApkgg/adx-dl", 119665355),
    Credit("gekichumai/dxrating", "DX", appString(R.string.text_song_and_chart_constant_metadata), "https://github.com/gekichumai/dxrating", 157958907),
    Credit("OTOGE DB", "DB", appString(R.string.text_chunithm_chart_data), "https://github.com/zvuc/otoge-db", 2870726),
    Credit("Otogame", "OG", appString(R.string.text_scores_and_play_history), "https://u.otogame.net"),
    Credit("chusearchsong", "CS", appString(R.string.text_wahlap_authorization_via_wahlap_proxy_from_maiproberplus), "https://github.com/k4641321/chusearchsong_flutter", 74849935),
    Credit(appString(R.string.text_players_and_contributors), "♥", appString(R.string.text_thanks_to_everyone_who_contributed_annotations_testing)),
)

private fun letterAvatar(index: Int, text: String): ImageBitmap {
    val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
    bitmap.eraseColor(android.graphics.Color.HSVToColor(floatArrayOf(index * 137.5f % 360f, .42f, .76f)))
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = if (text.length > 2) 60f else 76f
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
    }
    android.graphics.Canvas(bitmap).drawText(text, 96f, 96f - (paint.ascent() + paint.descent()) / 2, paint)
    return bitmap.asImageBitmap()
}

/** 鸣谢互动区的状态。放在页面一级，滑出屏幕再回来时麻薯还在原处。 */
@Stable
internal class CreditsState {
    val people = credits()
    val pile = MochiPile(people.size, top = HeaderHeight)
    val avatars = mutableStateListOf<ImageBitmap>().apply {
        people.forEachIndexed { index, credit -> add(letterAvatar(index, credit.initials)) }
    }
    var frame by mutableLongStateOf(0L)
    var running by mutableStateOf(true)
    var selected by mutableStateOf<Int?>(null)
    var introduced by mutableStateOf(false)

    fun wake() {
        pile.wake()
        running = true
    }
}

@Composable
internal fun CreditsPlayground(state: CreditsState, active: Boolean, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val people = state.people
    val pile = state.pile
    val haptics = rememberMochiHaptics()
    val calm = mochiReduceMotion()
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val path = remember { Path() }
    val layerPaint = remember { Paint() }

    var resumed by remember { mutableStateOf(false) }
    var inView by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    val visible = active && resumed && inView
    SideEffect {
        pile.calm = calm
        pile.onBump = { if (visible) haptics.tick() }
        pile.onIntroduce = {
            if (visible) haptics.longPress()
            state.introduced = true
        }
    }
    val tilts = tiltEffect(enabled = visible && !calm) { x, y ->
        pile.tilt(x, y)
        if (pile.awake && !state.running) state.running = true
    }
    LaunchedEffect(state) {
        people.forEachIndexed { index, credit ->
            val id = credit.avatarId ?: return@forEachIndexed
            launch {
                val request = ImageRequest.Builder(context)
                    .data("https://avatars.githubusercontent.com/u/$id?s=192")
                    .size(192).allowHardware(false).build()
                val drawable = context.imageLoader.execute(request).drawable ?: return@launch
                state.avatars[index] = drawable.toBitmap().asImageBitmap()
            }
        }
    }
    LaunchedEffect(state, state.running, visible) {
        if (!visible || !state.running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (pile.awake) {
            withFrameNanos { now ->
                pile.step((now - last) / 1e9f)
                last = now
                state.frame = now
            }
        }
        state.running = false
    }

    val person = state.selected?.let { people[it] }
    val title = person?.name ?: appString(R.string.text_pick_one_up)
    val detail = when {
        person != null && state.introduced -> person.detail
        person != null -> appString(R.string.text_hold_an_avatar_for_details)
        tilts -> appString(R.string.text_tilt_your_phone_to_make_them_roll)
        else -> appString(R.string.text_drag_an_avatar_or_hold_for_details)
    }
    val dough = cs.secondaryContainer
    val names = people.joinToString(". ") { it.name + ", " + it.detail }
    val actions = people.mapNotNull { credit ->
        val url = credit.url ?: return@mapNotNull null
        CustomAccessibilityAction(appString(R.string.text_open) + credit.name) {
            onOpen(url)
            true
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(StageHeight)
            .onGloballyPositioned { layout ->
                // The header can be on screen while the entire interactive area is still below it.
                val bounds = layout.boundsInWindow()
                inView = !bounds.isEmpty && bounds.bottom > layout.positionInWindow().y + HeaderHeight * density
            }
            .clip(MochiRoundedRectangle(26.dp))
            .background(MochiDefaults.groupedContainer()),
    ) {
        // 右边留出 链接按钮的位置
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 68.dp)) {
            MochiBlurText(title, style = ts.titleLarge.emphasized(), color = cs.onSurface, maxLines = 1)
            MochiBlurText(
                detail,
                style = ts.subhead,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .onSizeChanged {
                    pile.resize(it.width / density, it.height / density)
                    state.wake()
                }
                .semantics {
                    contentDescription = names
                    customActions = actions
                }
                .pointerInput(state, density, visible) {
                    if (!visible) return@pointerInput
                    val held = mutableMapOf<PointerId, MochiBall>()
                    awaitPointerEventScope {
                        try {
                            while (true) {
                                for (change in awaitPointerEvent().changes) {
                                    val x = change.position.x / density
                                    val y = change.position.y / density
                                    if (change.changedToDown()) {
                                        // 没碰到麻薯就不接，页面照常滚动
                                        val ball = pile.ballAt(x, y) ?: continue
                                        held[change.id] = ball
                                        pile.grab(ball, x, y)
                                        haptics.tapOpen()
                                        state.selected = ball.index
                                        state.introduced = false
                                        state.wake()
                                        change.consume()
                                    }
                                    val ball = held[change.id] ?: continue
                                    if (change.pressed) {
                                        pile.moveTo(ball, x, y)
                                    } else {
                                        held.remove(change.id)
                                        pile.release(ball)
                                    }
                                    change.consume()
                                    state.wake()
                                }
                            }
                        } finally {
                            held.values.forEach(pile::release)
                        }
                    }
                },
        ) {
            state.frame
            // 拎着的画在最上面
            for (ball in pile.balls) if (!ball.held) drawBall(ball, path, layerPaint, state.avatars.getOrNull(ball.index), dough)
            for (ball in pile.balls) if (ball.held) drawBall(ball, path, layerPaint, state.avatars.getOrNull(ball.index), dough)
        }
        MochiBlurVisibility(
            visible = person?.url != null,
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
        ) {
            val url = person?.url ?: return@MochiBlurVisibility
            MochiIconButton(onClick = { onOpen(url) }, size = 44.dp) {
                Symbol("external-link", size = 20, label = appString(R.string.text_open_related_page))
            }
        }
    }
}

private val StageHeight = 372.dp

/** 顶部留给文字的高度，麻薯不会飞到字上 */
private const val HeaderHeight = 108f

/** 头像离麻薯边缘的距离，露出一圈面皮 */
private const val DoughRim = 4f

private fun DrawScope.drawBall(ball: MochiBall, path: Path, paint: Paint, avatar: ImageBitmap?, dough: Color) {
    val k = density
    val center = Offset(ball.x * k, ball.y * k)
    withTransform({ translate(center.x, center.y) }) {
        path.outline(ball, inset = 0f, scale = k)
        drawPath(path, dough)
        if (avatar == null) return@withTransform
        path.outline(ball, inset = DoughRim * ball.radius / MochiPile.Radius, scale = k)
        // 头像跟着麻薯一起压扁、拉长，不是只裁掉边
        val bounds = path.getBounds()
        if (bounds.isEmpty) return@withTransform
        val canvas = drawContext.canvas
        canvas.saveLayer(bounds.inflate(1f), paint)
        drawPath(path, dough)
        withTransform({
            translate(bounds.center.x, bounds.center.y)
            scale(bounds.width / 2f, bounds.height / 2f, Offset.Zero)
            rotate(ball.tilt * 180f / PI.toFloat(), Offset.Zero)
            // 压扁后的轮廓比椭圆方一点，头像略放大才盖得满角
            scale(2.26f / avatar.width, 2.26f / avatar.height, Offset.Zero)
            translate(-avatar.width / 2f, -avatar.height / 2f)
        }) {
            drawImage(
                avatar,
                srcSize = IntSize(avatar.width, avatar.height),
                dstSize = IntSize(avatar.width, avatar.height),
                blendMode = BlendMode.SrcIn,
                filterQuality = FilterQuality.High,
            )
        }
        canvas.restore()
    }
}

private val Directions = Array(MochiBall.Samples) {
    val angle = 2.0 * PI * it / MochiBall.Samples
    Offset(cos(angle).toFloat(), sin(angle).toFloat())
}

/**
 * 采样点先和左右邻居取平均，去掉压平处的硬角，再用中点二次曲线连成一圈。
 * [inset] 沿轮廓的法线往里收，面皮在哪里都一样厚。
 */
private fun Path.outline(ball: MochiBall, inset: Float, scale: Float) {
    rewind()
    val n = MochiBall.Samples
    val shape = ball.shape
    fun edge(i: Int): Offset {
        val at = (i + n) % n
        val even = (shape[(at + n - 1) % n] + shape[(at + 1) % n]) / 4f + shape[at] / 2f
        return Directions[at] * minOf(even, shape[at])
    }
    fun point(i: Int): Offset {
        val at = edge(i)
        if (inset == 0f) return at * scale
        val along = edge(i + 1) - edge(i - 1)
        val length = along.getDistance()
        if (length < 0.01f) return Offset.Zero
        return Offset(at.x - along.y / length * inset, at.y + along.x / length * inset) * scale
    }
    var from = point(0)
    val start = (point(n - 1) + from) / 2f
    moveTo(start.x, start.y)
    for (i in 1..n) {
        val to = point(i)
        val middle = (from + to) / 2f
        quadraticTo(from.x, from.y, middle.x, middle.y)
        from = to
    }
    close()
}
