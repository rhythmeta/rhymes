package org.rhythmeta.rhymes.ui.catalog

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.BadgeContrast
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiMarqueeText
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val levels = listOf("BAS", "ADV", "EXP", "MAS", "Re:M", "ULT", "WE")
private val maiLight = listOf(0xFF36BF63, 0xFFFCA13B, 0xFFF7536A, 0xFFA34EE4, 0xFFE3BDFC)
private val maiDark = listOf(0xFF2A974E, 0xFFC8802D, 0xFFC54153, 0xFF813DB4, 0xFFBF8CFC)
private val chuni = listOf(0xFF65B94A, 0xFFE6BD31, 0xFFE34A47, 0xFF9A50C9, 0xFF5D5D66, 0xFFE32655, 0xFF4AA8C2)
internal val worldsEnd = listOf(0, 1, 2, 3, 4, 6).map { Color(chuni[it]) }

internal fun SongRow.progressCharts(game: Game): List<CatalogChart> {
    val charts = song?.charts ?: return listOfNotNull(play?.let { CatalogChart(it.chartType, it.difficulty, it.constant) })
    val standard = charts.filter { it.type.lowercase() in listOf("std", "standard") }
    val preferred = when (game) {
        Game.MAIMAI -> charts.filter { it.type.equals("dx", true) }.ifEmpty { standard }
        Game.CHUNITHM -> standard + charts.filter { it.type.equals("we", true) }
    }
    return preferred.ifEmpty { charts }.distinctBy { it.level() }.sortedByDescending { levels.indexOf(it.level()) }
}

internal fun chartColor(game: Game, level: String, dark: Boolean): Color {
    val palette = if (game == Game.CHUNITHM) chuni else if (dark) maiDark else maiLight
    return Color(palette.getOrNull(levels.indexOf(level)) ?: if (dark) 0xFFBB38B9 else 0xFFEC48E9)
}

internal fun chartBrush(level: String, color: Color, dot: Boolean, alpha: Float = 1f): Brush = when (level) {
    "WE" -> if (dot) Brush.sweepGradient(worldsEnd) else Brush.verticalGradient(
        if (alpha == 1f) worldsEnd else worldsEnd.map { it.copy(alpha = alpha) }
    )
    "ULT" -> {
        val black = Color(0xFF09090C).copy(alpha = alpha)
        val red = color.copy(alpha = alpha)
        Brush.linearGradient(0f to black, 0.2f to black, 0.43f to red, 0.55f to red,
            0.64f to black, 0.83f to black, 1f to red, start = Offset(0f, 64f),
            end = Offset(64f, 0f), tileMode = TileMode.Repeated)
    }
    else -> SolidColor(color.copy(alpha = alpha))
}

internal fun chartHorizontalBrush(level: String, accent: Color): Brush =
    if (level == "WE") Brush.horizontalGradient(worldsEnd) else chartBrush(level, accent, dot = false)

@Composable
internal fun SongCard(
    row: SongRow,
    game: Game,
    scores: Map<Triple<String, String, String>, ResultValue>,
    source: String = row.source,
    onClick: () -> Unit,
) {
    val colors = MochiTheme.colorScheme
    val surface = MochiDefaults.groupedContainer()
    val dark = surface.luminance() < 0.5f
    val charts = remember(row, game) { row.progressCharts(game) }
    val level = (row.actualChart ?: charts.firstOrNull())?.level().orEmpty()
    val accent = chartColor(game, level, dark)
    val shape = RoundedCornerShape(14.dp)
    val title = remember(row) { row.displayTitle }
    val background = surface.copy(alpha = if (dark) 0.82f else 0.88f)
    MochiSurface(
        Modifier.fillMaxWidth().height(76.dp).mochiNavSource(source, 14.dp, background)
            .border(1.dp, accent.copy(alpha = 0.12f), shape),
        shape = shape, color = background, onClick = onClick,
    ) {
        Row(Modifier.fillMaxSize().padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(4.dp, 36.dp).background(chartBrush(level, accent, false), RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(10.dp))
            Jacket(row, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                MochiMarqueeText(title, Modifier.fillMaxWidth().height(20.dp), color = colors.onSurface,
                    style = MochiTheme.textStyles.body.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold))
                MochiMarqueeText(row.song?.artist?.ifBlank { appString(R.string.text_unknown_artist) } ?: row.subtitle,
                    Modifier.fillMaxWidth().height(16.dp), color = colors.onSurfaceVariant,
                    style = MochiTheme.textStyles.footnote.copy(fontSize = 12.sp, lineHeight = 16.sp))
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                row.badge?.let { VersionBadge(it, requireNotNull(row.song), game, dark) }
                SongScoreDots(row, game, charts, scores, dark)
            }
        }
    }
}

@Composable
private fun VersionBadge(text: String, song: CatalogSong, game: Game, dark: Boolean) {
    val (backgrounds, foreground) = remember(song, game, dark) {
        if (game == Game.CHUNITHM) {
            val palette = ChuniVersionPalette.forVersion(song.version)
            if (dark) listOf(Color(palette.darkBackground)) to Color(palette.darkForeground)
            else listOf(Color(palette.lightBackground)) to Color(palette.lightForeground)
        } else {
            val types = song.charts.map { it.type.lowercase() }
            val std = if (dark) Color(0xFF64B5F6) else Color(0xFF1976D2)
            val dx = if (dark) Color(0xFFFFB74D) else Color(0xFFE87500)
            val fills = when {
                "dx" in types && ("std" in types || "standard" in types) -> listOf(std, dx)
                types.any { "utage" in it } -> listOf(if (dark) Color(0xFFD6549A) else Color(0xFFFF69B4))
                "dx" in types -> listOf(dx)
                else -> listOf(std)
            }
            fills to if (dark) Color.White else BadgeContrast.foreground(fills)
        }
    }
    val mai = game == Game.MAIMAI
    Text(text, color = foreground, maxLines = 1,
        style = MochiTheme.textStyles.footnote.copy(fontSize = 9.sp, lineHeight = 12.sp, fontWeight = FontWeight.Black),
        modifier = Modifier.widthIn(max = 104.dp).clip(RoundedCornerShape(if (mai) 4.dp else 5.dp))
            .drawBehind {
                drawRect(backgrounds.first())
                if (backgrounds.size > 1) drawPath(Path().apply {
                    moveTo(size.width * 0.44f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, size.height)
                    lineTo(size.width * 0.56f, size.height)
                    close()
                }, backgrounds[1])
            }.padding(horizontal = if (mai) 5.dp else 6.dp, vertical = 2.dp))
}

@Composable
internal fun SongScoreDots(
    row: SongRow, game: Game, charts: List<CatalogChart>,
    scores: Map<Triple<String, String, String>, ResultValue>, dark: Boolean,
    compact: Boolean = false, onCover: Boolean = false,
) {
    val dots = remember(row, game, charts, scores, dark) {
        charts.map { chart ->
            val level = chart.level()
            val key = row.play?.chart ?: Triple("id:${row.song?.id}", level, chart.scoreType(game))
            chartBrush(level, chartColor(game, level, dark), true) to scores[key]
        }
    }
    if (dots.isEmpty()) return
    val diameter = if (compact) 7.dp else 8.dp
    val gap = if (compact) 2.dp else 3.dp
    Canvas(Modifier.size((diameter + gap) * dots.size - gap, diameter)) {
        val step = (diameter + gap).toPx()
        dots.forEachIndexed { index, (brush, score) ->
            val x = index * step
            inset(x, 0f, size.width - x - size.height, 0f) { drawScoreDot(brush, score, onCover) }
        }
    }
}

private fun DrawScope.drawScoreDot(brush: Brush, score: ResultValue?, onCover: Boolean) {
    val progress = when (score) {
        is ResultValue.Mai -> (score.achievement - 100).toFloat()
        is ResultValue.Chuni -> (score.score - 1_000_000) / 10_000f
        null -> -3f
    }
    val ring = (1f + progress / if (score is ResultValue.Chuni) 2.5f else 3f).coerceIn(0f, 1f)
    val stroke = if (onCover) 1.4.dp.toPx() else 1.2.dp.toPx()
    val diameter = size.minDimension - stroke
    drawCircle(brush, diameter / 2, alpha = if (onCover) 0.5f else 0.3f, style = Stroke(stroke))
    if (ring > 0f) drawArc(brush, -90f, 360f * ring, false, Offset(stroke / 2, stroke / 2),
        Size(diameter, diameter), style = Stroke(stroke))
    if (progress > 0f) drawArc(brush, -90f, 360f * progress.coerceAtMost(1f), true)
}

internal val SongRow.displayTitle: String
    get() {
        val markers = song?.charts.orEmpty().filter { it.type.equals("we", true) }
            .map { it.difficulty.trim().removeSurrounding("【", "】") }.filter { it.isNotBlank() }.distinct()
        val prefix = markers.joinToString("") { "[$it]" }
        return if (title.startsWith(prefix)) title else "$prefix ${title}"
    }
