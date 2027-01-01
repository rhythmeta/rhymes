package org.rhythmeta.rhymes.ui.song

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.format
import org.rhythmeta.rhymes.ui.home.ratingBrush
import ui.feice.mochi.basic.MochiStat
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiStatRow
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurVisibility
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun ChartSection(
    title: String, colors: DetailColors, value: String? = null,
    header: @Composable RowScope.(expand: () -> Unit) -> Unit = { Spacer(Modifier.weight(1f)) },
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold), maxLines = 1)
            Spacer(Modifier.width(8.dp))
            header { expanded = true }
            if (value != null) Text(value, color = colors.accent, style = MochiTheme.textStyles.footnote,
                modifier = Modifier.padding(horizontal = 6.dp))
            Chevron(expanded, MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f))
        }
        MochiBlurVisibility(visible = expanded) {
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp), content = content)
        }
    }
}

@Composable
internal fun RowScope.ChartOptions(
    labels: List<String>, selected: Int, colors: DetailColors, choose: (Int) -> Unit,
) {
    Spacer(Modifier.weight(1f))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.forEachIndexed { index, label ->
            Text(label, color = if (index == selected) colors.accent else MochiTheme.colorScheme.onSurfaceVariant,
                style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.clip(CircleShape).background(if (index == selected) colors.selected else Color.Transparent)
                    .clickable { choose(index) }.padding(horizontal = 6.dp, vertical = 4.dp))
        }
    }
}

@Composable
internal fun ChartFitStats(stat: ChartFit) {
    val values = listOf(appString(R.string.text_fitted_diff) to stat.fitDifficulty?.let { "%.2f".format(Locale.ROOT, it) },
        appString(R.string.text_avg_rate) to stat.avg?.let { "%.4f%%".format(Locale.ROOT, it) },
        appString(R.string.text_samples) to (stat.cnt?.toInt() ?: 0).toString())
    MochiStatRow(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        values.forEach { (label, value) ->
            MochiStat(
                value = value ?: appString(R.string.text_n_a),
                label = label,
                horizontalAlignment = Alignment.CenterHorizontally,
                valueStyle = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
internal fun ConstantHistory(changes: List<ConstantChange>, colors: DetailColors, accent: Color) {
    ChartSection(appString(R.string.text_constant_history), colors) {
        val theme = MochiTheme.colorScheme
        val styles = MochiTheme.textStyles
        val increase = if (theme.isDark) Color(0xFFFF8989) else Color(0xFFBF4141)
        val decrease = if (theme.isDark) Color(0xFF65D991) else Color(0xFF208247)
        val values = remember(changes) {
            changes.map { entry ->
                val decimal = entry.value.toBigDecimal().stripTrailingZeros()
                decimal.setScale(maxOf(1, decimal.scale())).toPlainString()
            }
        }
        Column(Modifier.fillMaxWidth().clip(MochiRoundedRectangle(10.dp))) {
            changes.forEachIndexed { index, entry ->
                val background = if (index % 2 == 0) theme.onSurface.copy(alpha = 0.035f) else Color.Transparent
                Row(Modifier.fillMaxWidth().background(background).padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.version, modifier = Modifier.weight(1f).padding(end = 8.dp),
                        style = styles.footnote, color = theme.onSurfaceVariant)
                    entry.change?.takeIf { it != 0.0 }?.let { delta ->
                        val up = delta > 0
                        val tint = if (up) increase else decrease
                        Text("%+.1f".format(Locale.ROOT, delta), color = tint,
                            style = styles.footnote.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"))
                        Spacer(Modifier.width(2.dp))
                        Symbol(if (up) "arrow-up" else "arrow-down", tint, 16)
                        Spacer(Modifier.width(4.dp))
                    }
                    Box(Modifier.widthIn(min = 38.dp), contentAlignment = Alignment.CenterEnd) {
                        Text(values[index], color = accent,
                            style = styles.subhead.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"))
                    }
                }
            }
        }
    }
}

@Composable
internal fun NoteStatistics(notes: NoteCounts, game: Game, colors: DetailColors) {
    val entries = remember(notes, game) { notes.breakdown(game) }
    if (entries.isEmpty()) return
    val mai = game == Game.MAIMAI
    val ongeki = game == Game.ONGEKI
    val weight = entries.sumOf { it.weighted }
    fun tint(name: String) = if (ongeki) Color(ChartPalette.ongekiNoteColors.getValue(name)) else when (name) {
        "TAP" -> if (mai) Color(0xFFFF69B4) else Color(0xFFFF3030)
        "HOLD" -> if (mai) Color(0xFFFFD700) else Color(0xFFFF8800)
        "SLIDE" -> if (mai) Color(0xFF0080FF) else Color(0xFF2563EB)
        "TOUCH" -> Color(0xFF01FBFD)
        "BREAK" -> Color(0xFFFF8C00)
        "AIR" -> Color(0xFF31D62B)
        else -> Color(0xFF00C8E8)
    }
    val summary = if (ongeki) notes.total?.let { "%,d".format(it) } ?: "—"
        else (notes.total?.takeIf { it > 0 } ?: entries.sumOf { it.count }).toString()
    ChartSection(appString(R.string.text_notes), colors, summary, header = {
        Row(Modifier.weight(1f).height(8.dp).clip(CircleShape),
            horizontalArrangement = Arrangement.spacedBy(if (ongeki) 2.dp else 0.dp)) {
            entries.forEach {
                if (it.weighted > 0) Spacer(Modifier.weight(it.weighted.toFloat()).fillMaxHeight().background(tint(it.name)))
            }
        }
    }) {
        val percent = remember { NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 } }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            val columns = if (ongeki) minOf(3, entries.size) else entries.size
            val width = ((maxWidth - 10.dp * (columns - 1)) / columns).coerceAtLeast(0.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.chunked(columns).forEach { row ->
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { entry ->
                            val style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Bold)
                            Column(Modifier.widthIn(min = width), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Spacer(Modifier.size(if (ongeki) 10.dp else 6.dp).background(tint(entry.name), CircleShape))
                                    Text(entry.name, style = style, color = MochiTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("%,d".format(entry.count), style = style)
                                if (!ongeki) {
                                    Text(percent.format(entry.weighted.toDouble() / weight), style = MochiTheme.textStyles.footnote,
                                        color = MochiTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun syncTint(status: String): Color = rankTint(if (status.startsWith("FDX")) "S" else "AA")

@Composable
internal fun rankTint(rank: String): Color {
    val dark = MochiTheme.colorScheme.isDark
    return when (rank.removeSuffix("+")) {
        "SSS" -> if (dark) Color(0xFFFFD900) else Color(0xFF8C5400)
        "SS" -> if (dark) Color(0xFFFFBF00) else Color(0xFF975000)
        "S" -> if (dark) Color(0xFFFF9900) else Color(0xFFA14600)
        "AAA" -> if (dark) Color(0xFFCC99FF) else Color(0xFF7133AD)
        "AA" -> if (dark) Color(0xFF99CCFF) else Color(0xFF205D9F)
        "A" -> if (dark) Color(0xFF80E680) else Color(0xFF196839)
        else -> MochiTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
internal fun dxStarTint(stars: Int): Color {
    val dark = MochiTheme.colorScheme.isDark
    return when (stars) {
        in 1..2 -> if (dark) Color(0xFF33BF33) else Color(0xFF196839)
        in 3..4 -> if (dark) Color(0xFFFF9900) else Color(0xFFA14600)
        in 5..6 -> if (dark) Color(0xFFFFD700) else Color(0xFF715900)
        else -> if (dark) Color(0xFFB0B3BA) else Color(0xFF61646B)
    }
}

@Composable
internal fun RatingTable(game: Game, constant: Double, best: Play?, colors: DetailColors) {
    var all by rememberSaveable { mutableStateOf(false) }
    val mai = game == Game.MAIMAI
    val ongeki = game == Game.ONGEKI
    val ranks = if (ongeki) OngekiRating.table else chartRanks
    val current = best?.result?.takeUnless { mai && it.pointsValue == 0.0 }?.let { result ->
        if (ongeki) ranks.indexOfFirst { result.pointsValue >= it.score } else ranks.indexOf(result.rank)
    }?.takeIf { it >= 0 }
    var combo by rememberSaveable(best) { mutableStateOf(best?.combo?.removeSuffix("+")) }
    var fullBell by rememberSaveable(best) { mutableStateOf(best?.sync == "FB") }
    val ratings = remember(game, constant, combo, fullBell) {
        ranks.map { rank ->
            if (ongeki) OngekiRating.technical(constant, rank.score, combo, fullBell)
            else rank.rating(game, constant)
        }
    }
    val currentRating = best?.let {
        if (ongeki) OngekiRating.technical(constant, it.result.pointsValue.toInt(), it.combo, it.sync == "FB")
        else it.rating
    }
    val score = if (mai) appString(R.string.text_achievement) else appString(R.string.text_score)
    val title = when (game) {
        Game.MAIMAI -> R.string.text_rating_table
        Game.CHUNITHM -> R.string.text_score_rating
        Game.ONGEKI -> R.string.ongeki_score_rating
    }
    ChartSection(appString(title), colors, currentRating?.let { game.format(it) },
        header = { expand ->
            if (current == null) Spacer(Modifier.weight(1f))
            else ChartOptions(listOf(appString(R.string.text_nearby), appString(R.string.text_all)), if (all) 1 else 0, colors) { all = it == 1; expand() }
        }) {
        val style = MochiTheme.textStyles.footnote.copy(fontFeatureSettings = "tnum")
        val bold = style.copy(fontWeight = FontWeight.Bold)
        val muted = MochiTheme.colorScheme.onSurfaceVariant
        val range = if (current != null && !all) maxOf(0, current - 2)..minOf(ranks.lastIndex, current + 2)
            else ranks.indices
        if (ongeki) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("FC", "AB").forEach { mark ->
                    MochiChip(label = mark, selected = combo == mark, onClick = {
                        combo = if (combo == mark) null else mark
                    })
                }
                MochiChip(label = "FULL BELL", selected = fullBell, onClick = { fullBell = !fullBell })
            }
            Text("MAX · AB+ · FULL BELL", style = style, color = muted, modifier = Modifier.padding(4.dp))
        }
        Row(Modifier.fillMaxWidth().padding(4.dp)) {
            Text(appString(R.string.text_level), style = bold, color = muted, modifier = Modifier.width(48.dp))
            Text(score, style = bold, color = muted, modifier = Modifier.weight(1f))
            Text("Rating", style = bold, color = muted)
            Box(Modifier.width(58.dp), contentAlignment = Alignment.CenterEnd) { Text(appString(R.string.text_difference), style = bold, color = muted) }
        }
        range.forEach { i ->
            val rank = ranks[i]
            val delta = ratings[i] - (ratings.getOrNull(i + 1) ?: 0.0)
            val bg = when {
                current == i -> colors.accent.copy(alpha = 0.16f)
                i % 2 == 0 -> MochiTheme.colorScheme.onSurface.copy(alpha = 0.035f)
                else -> Color.Transparent
            }
            Row(Modifier.fillMaxWidth().background(bg, MochiRoundedRectangle(7.dp)).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(48.dp)) { ScoreBadge(rank.name, rankTint(rank.name)) }
                Text(if (mai) "%.4f%%".format(Locale.ROOT, rank.achievement) else "%,d".format(Locale.ROOT, rank.score),
                    style = style, modifier = Modifier.weight(1f))
                val colorRating = if (mai) ratings[i] * 50 else ratings[i]
                Text(game.format(ratings[i]), style = bold.copy(brush = ratingBrush(game, colorRating)))
                Box(Modifier.width(58.dp), contentAlignment = Alignment.CenterEnd) {
                    if (delta > 0 && (!ongeki || i < ranks.lastIndex)) Text("↑${game.format(delta)}", style = style, color = muted)
                }
            }
        }
    }
}

@Composable
internal fun Tolerance(notes: NoteCounts, game: Game, colors: DetailColors) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val ongeki = game == Game.ONGEKI
    val ranks = if (ongeki) OngekiRating.ranks else chartRanks
    val target = ranks[index]
    val mai = game == Game.MAIMAI
    val limits = notes.tolerance(game, target)
    if (limits.isEmpty() || mai && notes.breakdown(game).isEmpty()) return
    val muted = MochiTheme.colorScheme.onSurfaceVariant
    val labels = if (mai) listOf("GREAT", "GOOD", "MISS") else if (ongeki) listOf("BREAK", "HIT", "MISS", "BELL MISS", "DAMAGE")
        else listOf("JUSTICE", "ATTACK", "MISS")
    val tints = if (mai) listOf(Color(0xFFEF598A), Color(0xFF36AC6E), muted)
        else if (ongeki) listOf(Color(0xFFE69A24), Color(0xFF34C759), muted, Color(0xFFDC9A17), Color(0xFFEF598A))
        else listOf(Color(0xFFE69A24), Color(0xFF34C759), muted)
    val small = MochiTheme.textStyles.footnote
    Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(appString(R.string.text_tolerance_calc), style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                Text(if (mai) appString(R.string.text_tap_based_break_as_cp) else "≥ %,d".format(Locale.ROOT, target.score),
                    style = small.copy(fontSize = if (mai) 11.sp else 13.sp), color = colors.accent)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ranks.forEachIndexed { i, rank ->
                Text(rank.name, style = small.copy(fontWeight = FontWeight.Bold),
                    color = if (i == index) colors.accent else rankTint(rank.name),
                    modifier = Modifier.clip(CircleShape).background(colors.accent.copy(alpha = if (index == i) 0.18f else 0.07f))
                        .clickable { index = i }.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
        labels.indices.chunked(3).forEach { indices ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                indices.forEach { i ->
                    val name = labels[i]
                    val shape = MochiRoundedRectangle(12.dp)
                    Column(Modifier.weight(1f).background(tints[i].copy(alpha = 0.08f), shape)
                        .border(1.dp, tints[i].copy(alpha = 0.15f), shape).padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(name, style = small.copy(fontWeight = FontWeight.Bold), color = tints[i])
                        Text(if (limits[i] < 0) "—" else limits[i].toString(), style = MochiTheme.textStyles.navTitle, color = tints[i])
                    }
                }
            }
        }
        if (!mai) Text(appString(if (ongeki) R.string.ongeki_tolerance else R.string.text_each_value_assumes_all_other_notes_are), style = small, color = muted)
    }
}
