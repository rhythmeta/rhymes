package org.rhythmeta.rhymes.ui.song

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.localization.gameLabel
import org.rhythmeta.rhymes.ui.components.Symbol
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

internal fun ResultValue.display() = when (this) {
    is ResultValue.Mai -> "%.4f%%".format(Locale.ROOT, achievement)
    is ResultValue.Chuni -> "%,d".format(Locale.ROOT, score)
    is ResultValue.Ongeki -> "%,d".format(Locale.ROOT, score)
}

@Composable
internal fun ScoreBadge(text: String, tint: Color) {
    val style = MochiTheme.textStyles.footnote.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
    Text(
        gameLabel(text), style = style, color = tint, maxLines = 1,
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

internal fun CatalogChart.secondaryMaximum(game: Game) =
    (notes?.total ?: 0) * if (game == Game.ONGEKI) 2 else 3

@Composable
internal fun RainbowFive(tint: Color, badge: Boolean = false) {
    val fill = remember {
        Brush.linearGradient(listOf(
            Color(0xFFFF4582), Color(0xFFFF9933), Color(0xFFFFED48), Color(0xFF47EBAA),
            Color(0xFF40CBFF), Color(0xFFB456FF), Color(0xFFFF4582),
        ))
    }
    val modifier = if (badge) Modifier.height(18.dp)
        .background(tint.copy(alpha = 0.14f), MochiRoundedRectangle(5.dp))
        .padding(horizontal = 4.dp) else Modifier
    val style = MochiTheme.textStyles.footnote
    Row(modifier.semantics { contentDescription = "彩五星" }, verticalAlignment = Alignment.CenterVertically) {
        Text("5", color = tint, style = if (badge) style.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold) else style)
        Canvas(Modifier.size(if (badge) 11.dp else 13.dp)) {
            val unit = size.minDimension / 100f
            val star = Path().apply {
                moveTo(50 * unit, 7 * unit)
                lineTo(63 * unit, 36 * unit)
                lineTo(94 * unit, 39 * unit)
                lineTo(70 * unit, 60 * unit)
                lineTo(77 * unit, 91 * unit)
                lineTo(50 * unit, 75 * unit)
                lineTo(23 * unit, 91 * unit)
                lineTo(30 * unit, 60 * unit)
                lineTo(6 * unit, 39 * unit)
                lineTo(37 * unit, 36 * unit)
                close()
            }
            drawPath(star, Color(0x88292929), style = Stroke(width = 10 * unit, join = StrokeJoin.Round))
            drawPath(star, fill)
        }
    }
}

@Composable
internal fun StatusBadges(
    play: Play, secondaryMax: Int, clearTint: Color, rank: Boolean = false, alwaysShowClear: Boolean = false,
    wrap: Boolean = false,
) {
    val platinum = (play.result as? ResultValue.Ongeki)?.platinum
    val stars = if (platinum != null) OngekiRating.platinumLevel(platinum, secondaryMax) else dxStars(play.dxScore ?: 0, secondaryMax)
    val combo = play.combo ?: if ((play.result as? ResultValue.Mai)?.circleAp == true) "AP" else null
    val badges: @Composable () -> Unit = {
        if (rank) ScoreBadge(play.result.rank.name, rankTint(play.result.rank.name))
        if (stars > 0) {
            if (platinum != null && stars == 6) RainbowFive(dxStarTint(5), badge = true)
            else ScoreBadge("$stars★", dxStarTint(stars))
        }
        if (alwaysShowClear || combo == null && play.sync == null) play.clear?.let { ScoreBadge(it, clearTint) }
        combo?.let { ScoreBadge(it, if (it.startsWith("FC")) rankTint("A") else rankTint("S")) }
        play.sync?.let { ScoreBadge(it, syncTint(it)) }
        play.playCount?.let { ScoreBadge(appString(R.string.text_play_count, it), Color(0xFF168998)) }
    }
    if (wrap) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) { badges() }
    } else {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            badges()
        }
    }
}

@Composable
internal fun BestChartScore(
    best: Play?, chart: CatalogChart, constant: Double?, game: Game, colors: DetailColors,
) {
    val styles = MochiTheme.textStyles
    val muted = MochiTheme.colorScheme.onSurfaceVariant
    val secondaryMax = chart.secondaryMaximum(game)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (best != null || game != Game.MAIMAI) Text(appString(R.string.text_current_best), style = styles.footnote, color = muted)
            if (best == null) Text(appString(R.string.best50_export_no_scores), style = styles.subhead, color = muted)
            else {
                Text(best.result.display(), style = styles.navTitle.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp))
                StatusBadges(best, secondaryMax, colors.accent, rank = true, alwaysShowClear = true, wrap = game == Game.ONGEKI)
            }
        }
        if (game == Game.CHUNITHM && constant != null && chart.playable) {
            val op = overPower(constant, (best?.result as? ResultValue.Chuni)?.score ?: 0, best?.combo)
            Text("%.3f / %.3f OP".format(Locale.ROOT, op.earned, op.maximum), style = styles.subhead)
        }
        val platinum = (best?.result as? ResultValue.Ongeki)?.platinum
        (platinum ?: best?.dxScore?.takeIf { it > 0 })?.let { dx ->
            Column(horizontalAlignment = Alignment.End) {
                Text(if (secondaryMax > 0) "$dx / $secondaryMax" else "$dx", style = styles.subhead)
                if (secondaryMax > 0) {
                    val stars = if (platinum != null) OngekiRating.platinumLevel(dx, secondaryMax) else dxStars(dx, secondaryMax)
                    fun minimum(level: Int) = if (platinum != null) OngekiRating.platinumMinimum(secondaryMax, level) else dxMinimum(secondaryMax, level)
                    val next = minimum(stars + 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (platinum != null && stars == 6) RainbowFive(colors.accent)
                        else Text("$stars★", color = colors.accent, style = styles.footnote)
                        Text(" +${dx - (minimum(stars) ?: 0)}", color = colors.accent, style = styles.footnote)
                        if (next != null) {
                            Text(" · ", color = colors.accent, style = styles.footnote)
                            if (platinum != null && stars == 5) RainbowFive(colors.accent)
                            else Text("${stars + 1}★", color = colors.accent, style = styles.footnote)
                            Text(" -${next - dx}", color = colors.accent, style = styles.footnote)
                        }
                    }
                    Text(appString(R.string.text_from_perfect, maxOf(0, secondaryMax - dx)), color = muted, style = styles.footnote)
                }
            }
        }
    }
}

private val date = DateTimeFormatter.ofPattern("yy/MM/dd")
private val time = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun ScoreHistory(
    scores: List<Play>, game: Game, colors: DetailColors, secondaryMax: Int, constant: Double?, delete: (Play) -> Unit,
) {
    val records = remember(scores) { scores.chartHistory() }
    if (records.isEmpty()) return
    val mai = game == Game.MAIMAI
    val app = LocalContext.current.applicationContext as RhymesApplication
    val view = app.scoreHistoryView
    var page by rememberSaveable(view) { mutableIntStateOf(0) }
    val size = if (mai) 5 else 10
    val last = records.lastIndex / size
    val current = page.coerceIn(0, last)
    val display = remember(records, view) {
        if (view == 1) records.sortedByDescending { it.play.result.pointsValue } else records
    }
    val theme = MochiTheme.colorScheme
    val styles = MochiTheme.textStyles
    ChartSection(appString(R.string.text_play_history), colors, records.size.toString(), header = { expand ->
        ChartOptions(listOf(appString(R.string.text_time), if (mai) appString(R.string.text_achievement) else appString(R.string.text_score),
            appString(R.string.text_history_chart)), view, colors) {
            app.scoreHistoryView = it
            page = 0
            expand()
        }
    }) {
        if (view == 2) {
            val points = remember(records, constant) {
                ScoreTrend.points(records.map { it.play }, constant ?: 0.0)
            }
            ScoreTrendView(points, game, colors, secondaryMax)
            return@ChartSection
        }
        display.drop(current * size).take(size).forEachIndexed { index, entry ->
            val play = entry.play
            val highlight = when {
                entry.isBest -> Modifier.background(colors.accent.copy(alpha = 0.16f))
                index % 2 == 1 -> Modifier.background(theme.onSurface.copy(alpha = 0.03f))
                else -> Modifier
            }
            Row(Modifier.fillMaxWidth().then(highlight).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(71.dp)) {
                    val whenPlayed = if (play.bestOnly) null else Instant.ofEpochMilli(play.playedAt).atZone(ZoneId.systemDefault())
                    Text(whenPlayed?.let(date::format) ?: appString(R.string.text_score_snapshot),
                        style = styles.footnote.copy(fontWeight = FontWeight.Bold))
                    Text(whenPlayed?.let(time::format) ?: appString(R.string.text_unknown_time),
                        style = styles.footnote, color = theme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(play.result.display(), style = styles.subhead.copy(fontWeight = FontWeight.Bold))
                    StatusBadges(play, secondaryMax, colors.accent, rank = true, wrap = game == Game.ONGEKI)
                }
                Box(Modifier.size(32.dp).clickable { delete(play) }, contentAlignment = Alignment.Center) {
                    Symbol("trash-2", theme.error, 16, appString(R.string.text_delete_score))
                }
            }
        }
        if (last > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(appString(R.string.text_previous_page), color = if (current > 0) colors.accent else theme.onSurfaceVariant,
                modifier = Modifier.clickable(current > 0) { page = current - 1 }.padding(8.dp))
            Text("${current + 1} / ${last + 1}", style = styles.footnote)
            Text(appString(R.string.text_next_page), color = if (current < last) colors.accent else theme.onSurfaceVariant,
                modifier = Modifier.clickable(current < last) { page = current + 1 }.padding(8.dp))
        }
    }
}
