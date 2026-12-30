package org.rhythmeta.rhymes.ui.catalog

import org.rhythmeta.rhymes.ui.components.sharedJacket
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

internal const val COVER_ROW = "covers"

internal fun gridGap(columns: Int) = if (columns == 3) 8.dp else 4.dp

@Composable
internal fun SongGridRow(
    entries: List<SongRow>, start: Int, columns: Int, game: Game,
    scores: Map<Triple<String, String, String>, ResultValue>,
    zoom: SongGridZoom, showSong: (SongRow) -> Unit, remove: ((BackupCollectionItem) -> Unit)?,
) {
    val compact = columns == 5
    val radius = if (compact) 10.dp else 14.dp
    val shape = remember(radius) { MochiRoundedRectangle(radius) }
    val surface = MochiDefaults.groupedContainer()
    val dark = surface.luminance() < 0.5f
    val dotSurface = if (dark) Color(0xFFF9F7FC) else surface.copy(alpha = 0.94f)
    val outline = MochiTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    ZoomableCoverRow(entries, start, columns, zoom, shape, { it }) { row, modifier ->
        val charts = remember(row, game) { row.progressCharts(game) }
        val utage = remember(row, game) {
            game == Game.MAIMAI && (row.song?.let { song ->
                '宴' in song.category || song.category.contains("utage", true) ||
                    song.charts.any { it.level() == "宴" || it.type == "宴" }
            } ?: charts.any { it.level() == "宴" || it.type == "宴" })
        }
        SongItemMenu(row, remove, modifier) { cell ->
            MochiSurface(
                cell.mochiNavSource(row.source, radius, surface),
                shape = shape, color = Color.Transparent, onClick = { showSong(row) },
            ) {
                // The dots fade with the source image, inside the surface's stationary clip.
                Box(Modifier.fillMaxSize().sharedJacket(row.source, radius)
                    .background(surface).border(1.dp, outline, shape)) {
                    Jacket(row, Modifier.fillMaxSize())
                    if (utage || charts.isNotEmpty()) {
                        Row(Modifier.align(Alignment.BottomEnd)
                            .padding(if (compact) 4.dp else 6.dp)
                            .background(dotSurface, RoundedCornerShape(50))
                            .padding(horizontal = if (compact) 4.dp else 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (utage) {
                                Text("宴", color = Color(0xFFBC357F),
                                    style = MochiTheme.textStyles.footnote.copy(
                                        fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.Black),
                                    maxLines = 1)
                            }
                            SongScoreDots(row, game, charts, scores, dark, compact, onCover = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun <T : Any> ZoomableCoverRow(
    entries: List<T>, start: Int, columns: Int, zoom: SongGridZoom, shape: androidx.compose.ui.graphics.Shape,
    preview: @Composable (T) -> SongRow, content: @Composable (T, Modifier) -> Unit,
) {
    val extend = columns == 3 && zoom.active
    Row(zoom.rowModifier(columns).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gridGap(columns))) {
        val cell = Modifier.weight(1f).aspectRatio(1f)
        // Only real cells register navigation sources during a pinch.
        if (extend) {
            val left = entries.getOrNull(start - 1) ?: entries[minOf(start + 2, entries.lastIndex)]
            Jacket(preview(left), cell.clip(shape))
        }
        repeat(columns) { column ->
            val entry = entries.getOrNull(start + column)
            if (entry == null) Spacer(Modifier.weight(1f)) else content(entry, cell)
        }
        if (extend) Jacket(preview(entries.getOrNull(start + columns) ?: entries[start]), cell.clip(shape))
    }
}

internal class SongGridZoom(private val list: LazyListState) {
    var previewColumns by mutableStateOf<Int?>(null)
        private set
    val active get() = previewColumns != null
    private var pitch by mutableFloatStateOf(0f)
    private var rowWidth = 0
    private val measuredRow = Modifier.onSizeChanged { rowWidth = it.width }

    // Measure covers at a fixed size per density. Only the layer and the space reserved
    // by the lazy row change each frame, so newly exposed rows are loaded as we pinch.
    fun rowModifier(columns: Int): Modifier {
        if (!active) return measuredRow
        return measuredRow.clipToBounds().layout { measurable, constraints ->
            val width = constraints.maxWidth
            val gap = gridGap(columns).roundToPx()
            val basePitch = (width + gap).toFloat() / columns
            val row = measurable.measure(Constraints.fixedWidth((5 * basePitch).roundToInt() - gap))
            val scale = pitch / basePitch
            val height = (pitch - gap).roundToInt().coerceAtLeast(1)
            layout(width, height) {
                row.placeWithLayer((width - row.width) / 2, 0) {
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleX = scale
                    scaleY = scale
                }
            }
        }
    }

    fun gestures(first: Int, count: Int, preferences: SongPreferences) =
        Modifier.pointerInput(first, count, preferences) {
            try {
                coroutineScope {
                    var settle: Job? = null
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var anchor = -1
                        var centerY = 0f
                        var pinnedTop = false
                        var small = 0f
                        var large = 0f
                        val gap3 = gridGap(3).roundToPx()
                        val gap5 = gridGap(5).roundToPx()

                        fun transform(value: Float) {
                            val next = value.coerceIn(small, large)
                            if (active && next == pitch) return
                            pitch = next
                            // Like the old photo grid, change song assignments at the midpoint,
                            // while the five physical slots keep moving without a size jump.
                            val columns = if (pitch >= (small + large) / 2f) 3 else 5
                            previewColumns = columns
                            if (!pinnedTop) {
                                val gap = if (columns == 3) gap3 else gap5
                                val offset = (pitch - gap) / 2 - centerY
                                list.requestScrollToItem(first + anchor / columns, offset.roundToInt())
                            }
                        }

                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                if (anchor < 0) {
                                    val fingers = event.changes.filter { it.pressed }
                                    val focus = (fingers[0].position + fingers[1].position) / 2f
                                    val info = list.layoutInfo
                                    val y = focus.y - info.beforeContentPadding
                                    val row = info.visibleItemsInfo.filter { it.contentType == COVER_ROW }
                                        .minByOrNull { abs(it.offset + it.size / 2f - y) }
                                        ?: return@awaitEachGesture
                                    settle?.cancel()
                                    val columns = previewColumns ?: preferences.gridColumns
                                    val width = rowWidth.takeIf { it > 0 } ?: return@awaitEachGesture
                                    small = (width + gap5) / 5f
                                    large = (width + gap3) / 3f
                                    anchor = ((row.index - first) * columns + columns / 2).coerceIn(0, count - 1)
                                    centerY = row.offset + row.size / 2f
                                    pinnedTop = !list.canScrollBackward
                                    launch { list.stopScroll() }
                                    transform(if (active) pitch else if (columns == 3) large else small)
                                } else {
                                    transform(pitch * event.calculateZoom())
                                }
                            }
                            if (anchor >= 0) event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        if (anchor < 0) return@awaitEachGesture
                        val target = previewColumns ?: return@awaitEachGesture
                        preferences.selectGridColumns(target)
                        val end = if (target == 3) large else small
                        settle = launch {
                            if (pitch != end) {
                                animate(pitch, end, animationSpec = spring(dampingRatio = 1f, stiffness = 400f)) { value, _ ->
                                    transform(value)
                                }
                            }
                            previewColumns = null
                        }
                    }
                }
            } finally {
                previewColumns = null
            }
        }
}
