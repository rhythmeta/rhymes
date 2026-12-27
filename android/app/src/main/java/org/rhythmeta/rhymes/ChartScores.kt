package org.rhythmeta.rhymes

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun ResultValue.display() = when (this) {
    is ResultValue.Mai -> "%.4f%%".format(Locale.ROOT, achievement)
    is ResultValue.Chuni -> "%,d".format(Locale.ROOT, score)
}

@Composable
internal fun ScoreBadge(text: String, tint: Color) {
    val style = MochiTheme.textStyles.footnote.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
    Text(
        text, style = style, color = tint, maxLines = 1,
        modifier = Modifier.background(tint.copy(alpha = 0.14f), MochiRoundedRectangle(5.dp))
            .padding(horizontal = 4.dp)
            .layout { measurable, constraints ->
                val label = measurable.measure(constraints)
                val height = (style.lineHeight.toDp() + 4.dp).roundToPx()
                // 字体回退（如 ★）会改变行内基线，统一按徽标中心定位。
                val baseline = height / 2 + 4.sp.roundToPx()
                layout(label.width, height) {
                    label.placeRelative(0, baseline - label[FirstBaseline])
                }
            },
    )
}

@Composable
internal fun StatusBadges(play: Play, maxDx: Int, colors: DetailColors, rank: Boolean = false) {
    val stars = dxStars(play.dxScore ?: 0, maxDx)
    val combo = play.combo ?: if ((play.result as? ResultValue.Mai)?.circleAp == true) "AP" else null
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (rank) ScoreBadge(play.result.rank.name, rankTint(play.result.rank.name))
        if (stars > 0) ScoreBadge("$stars★", dxStarTint(stars))
        if (rank || combo == null && play.sync == null) play.clear?.let { ScoreBadge(it, colors.accent) }
        combo?.let { ScoreBadge(it, if (it.startsWith("FC")) rankTint("A") else rankTint("S")) }
        play.sync?.let { ScoreBadge(it, rankTint("AA")) }
        play.playCount?.let { ScoreBadge("${it}次", Color(0xFF168998)) }
    }
}

@Composable
internal fun BestChartScore(
    best: Play?, chart: CatalogChart, constant: Double?, game: Game, colors: DetailColors,
) {
    val styles = MochiTheme.textStyles
    val muted = MochiTheme.colorScheme.onSurfaceVariant
    val maxDx = (chart.notes?.total ?: 0) * 3
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (best != null || game == Game.CHUNITHM) Text("当前最佳", style = styles.footnote, color = muted)
            if (best == null) Text("暂无成绩", style = styles.subhead, color = muted)
            else {
                Text(best.result.display(), style = styles.navTitle.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp))
                StatusBadges(best, maxDx, colors, rank = true)
            }
        }
        if (game == Game.CHUNITHM && constant != null && chart.playable) {
            val op = overPower(constant, (best?.result as? ResultValue.Chuni)?.score ?: 0, best?.combo)
            Text("%.3f / %.3f OP".format(Locale.ROOT, op.earned, op.maximum), style = styles.subhead)
        }
        best?.dxScore?.takeIf { it > 0 }?.let { dx ->
            Column(horizontalAlignment = Alignment.End) {
                Text(if (maxDx > 0) "$dx / $maxDx" else "$dx", style = styles.subhead)
                if (maxDx > 0) {
                    val stars = dxStars(dx, maxDx)
                    val next = dxMinimum(maxDx, stars + 1)?.let { " · ${stars + 1}★ -${it - dx}" }.orEmpty()
                    Text("$stars★ +${dx - (dxMinimum(maxDx, stars) ?: 0)}$next", color = colors.accent, style = styles.footnote)
                    Text("距满分 ${maxOf(0, maxDx - dx)}", color = muted, style = styles.footnote)
                }
            }
        }
    }
}

private val date = DateTimeFormatter.ofPattern("yy/MM/dd")
private val time = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun ScoreHistory(scores: List<Play>, game: Game, colors: DetailColors, maxDx: Int, delete: (Play) -> Unit) {
    val records = remember(scores) { scores.filterNot { it.bestOnly } }
    if (records.isEmpty()) return
    val mai = game == Game.MAIMAI
    var byScore by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val size = if (mai) 5 else 10
    val last = records.lastIndex / size
    val current = page.coerceIn(0, last)
    val sorted = remember(records) { records.sortedByDescending { it.result.pointsValue } }
    val display = if (byScore) sorted else records
    val theme = MochiTheme.colorScheme
    val styles = MochiTheme.textStyles
    ChartSection("历史成绩", colors, records.size.toString(), header = { expand ->
        ChartOptions(listOf("时间", if (mai) "达成率" else "分数"), if (byScore) 1 else 0, colors) {
            byScore = it == 1
            page = 0
            expand()
        }
    }) {
        display.drop(current * size).take(size).forEachIndexed { index, play ->
            val whenPlayed = Instant.ofEpochMilli(play.playedAt).atZone(ZoneId.systemDefault())
            val shape = MochiRoundedRectangle(8.dp)
            val highlight = when {
                sorted.first() == play -> Modifier.background(colors.accent.copy(alpha = 0.1f), shape)
                index % 2 == 1 -> Modifier.background(theme.onSurface.copy(alpha = 0.03f))
                else -> Modifier
            }
            Row(Modifier.fillMaxWidth().then(highlight).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(71.dp)) {
                    Text(date.format(whenPlayed), style = styles.footnote.copy(fontWeight = FontWeight.Bold))
                    Text(time.format(whenPlayed), style = styles.footnote, color = theme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(play.result.rank.name, style = styles.footnote.copy(fontWeight = FontWeight.Bold),
                            color = rankTint(play.result.rank.name))
                        Text(play.result.display(), style = styles.subhead.copy(fontWeight = FontWeight.Bold))
                    }
                    StatusBadges(play, maxDx, colors)
                }
                Box(Modifier.size(32.dp).clickable { delete(play) }, contentAlignment = Alignment.Center) {
                    Symbol("trash-2", theme.error, 16, "删除成绩记录")
                }
            }
        }
        if (last > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("上一页", color = if (current > 0) colors.accent else theme.onSurfaceVariant,
                modifier = Modifier.clickable(current > 0) { page = current - 1 }.padding(8.dp))
            Text("${current + 1} / ${last + 1}", style = styles.footnote)
            Text("下一页", color = if (current < last) colors.accent else theme.onSurfaceVariant,
                modifier = Modifier.clickable(current < last) { page = current + 1 }.padding(8.dp))
        }
    }
}
