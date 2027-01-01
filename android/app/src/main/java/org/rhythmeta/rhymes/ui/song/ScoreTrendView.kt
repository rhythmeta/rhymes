package org.rhythmeta.rhymes.ui.song

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import ui.feice.mochi.chart.MochiChartDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.collections.immutable.toImmutableList
import org.rhythmeta.rhymes.Game
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.ScoreTrendPoint
import org.rhythmeta.rhymes.core.localization.appString
import ui.feice.mochi.basic.Text
import ui.feice.mochi.chart.MochiChartPoint
import ui.feice.mochi.chart.MochiLineChart
import ui.feice.mochi.theme.MochiTheme

private val tickDate = DateTimeFormatter.ofPattern("M/d")
private val detailDate = DateTimeFormatter.ofPattern("yy/MM/dd HH:mm")

@Composable
internal fun ScoreTrendView(points: List<ScoreTrendPoint>, game: Game, colors: DetailColors, secondaryMax: Int) {
    if (points.isEmpty()) return
    val mai = game == Game.MAIMAI
    val primary = if (mai) Color(0xFF0EA5E9) else Color(0xFF10B981)
    val secondary = if (game == Game.CHUNITHM) Color(0xFF8B5CF6) else Color(0xFFF59E0B)
    val mainTitle = appString(if (mai) R.string.text_achievement else R.string.text_score)
    val extraTitle = when (game) {
        Game.MAIMAI -> appString(R.string.text_dx_score_detail)
        Game.CHUNITHM -> "OP"
        Game.ONGEKI -> appString(R.string.best_platinum_score)
    }
    val zone = ZoneId.systemDefault()
    val dates = remember(points, zone) {
        points.map { point ->
            point.play.takeUnless { it.bestOnly || it.playedAt <= 0 }
                ?.let { Instant.ofEpochMilli(it.playedAt).atZone(zone) }
        }
    }
    val samples = remember(points, dates) {
        points.mapIndexed { index, point ->
            MochiChartPoint(dates[index]?.format(tickDate) ?: "—", point.value.toFloat())
        }.toImmutableList()
    }
    val extra = remember(points) { points.mapNotNull { it.secondary } }
    var selection by remember(points) { mutableStateOf<Int?>(null) }
    val index = selection?.takeIf { it in points.indices } ?: points.lastIndex
    val current = points[index]
    val mainFormat = if (mai) "%.4f%%" else "%,.0f"
    val extraFormat = if (game == Game.CHUNITHM) "%.3f" else "%,.0f"
    val style = MochiTheme.textStyles.footnote
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Metric(mainTitle, primary, mainFormat.format(Locale.ROOT, current.value),
                remember(points) { rangeLabel(points.map { it.value }, mainFormat) })
            if (extra.isNotEmpty()) {
                Metric(extraTitle, secondary, current.secondary?.let { extraFormat.format(Locale.ROOT, it) } ?: "—",
                    remember(extra) { rangeLabel(extra, extraFormat) })
            }
        }
        // Both Mochi layers use identical date bands and independent value scales.
        // Only the primary layer handles gestures, so the two readouts stay in sync.
        Box(Modifier.fillMaxWidth().height(172.dp)) {
            if (extra.isNotEmpty()) {
                val secondarySamples = remember(points, samples) {
                    var last = extra.first()
                    samples.mapIndexed { i, sample ->
                        last = points[i].secondary ?: last
                        sample.copy(value = last.toFloat())
                    }.toImmutableList()
                }
                MochiLineChart(
                    points = secondarySamples,
                    modifier = Modifier.matchParentSize().clearAndSetSemantics { }.maskMissing(points),
                    color = secondary, smooth = true, showArea = true,
                    showPoints = extra.size <= 32 || extra.size < points.size,
                    axisValueFormatter = { "" },
                    colors = MochiChartDefaults.colors(grid = Color.Transparent, axisLabel = Color.Transparent),
                    behavior = MochiChartDefaults.behavior(selectable = false),
                )
            }
            MochiLineChart(
                points = samples, modifier = Modifier.matchParentSize(),
                color = primary, smooth = true, showArea = true,
                showPoints = points.size <= 32, yTickCount = 3,
                axisValueFormatter = { if (extra.isEmpty()) mainFormat.format(Locale.ROOT, it) else "" },
                valueFormatter = { mainFormat.format(Locale.ROOT, it) },
                onSelectionChange = { selection = it },
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(dates[index]?.format(detailDate) ?: appString(R.string.text_unknown_time),
                color = MochiTheme.colorScheme.onSurfaceVariant, style = style)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                StatusBadges(current.play, secondaryMax, colors.accent, rank = true, wrap = true)
            }
        }
    }
}

// Mochi treats missing values as zero. Mask the interpolated bands instead,
// keeping every visible sample at the same X coordinate as its primary score.
private fun Modifier.maskMissing(points: List<ScoreTrendPoint>) = drawWithCache {
    val band = size.width / points.size
    val inset = minOf(4.dp.toPx(), band / 2)
    val path = Path()
    var start = 0
    for (i in points.indices) {
        if (points[i].secondary == null) {
            start = i + 1
        } else if (points.getOrNull(i + 1)?.secondary == null) {
            val left = (start + 0.5f) * band - inset
            val right = (i + 0.5f) * band + inset
            val rtl = layoutDirection == LayoutDirection.Rtl
            path.addRect(Rect(if (rtl) size.width - right else left, 0f,
                if (rtl) size.width - left else right, size.height))
        }
    }
    onDrawWithContent { clipPath(path) { this@onDrawWithContent.drawContent() } }
}

private fun rangeLabel(values: List<Double>, format: String): String {
    val low = values.min()
    val high = values.max()
    return if (low == high) "" else format.format(Locale.ROOT, low) + " – " + format.format(Locale.ROOT, high)
}

@Composable
private fun Metric(title: String, color: Color, value: String, range: String) {
    val style = MochiTheme.textStyles.footnote
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Text(title, style = style)
            Text(value, style = style.copy(fontWeight = FontWeight.Bold))
        }
        if (range.isNotEmpty()) Text(range, style = MochiTheme.textStyles.labelSmall,
            color = MochiTheme.colorScheme.onSurfaceVariant)
    }
}
