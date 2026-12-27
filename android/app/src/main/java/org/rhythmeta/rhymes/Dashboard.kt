package org.rhythmeta.rhymes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.MochiListRow
import java.util.Locale
import kotlin.math.sin

internal fun Game.format(value: Double) =
    if (this == Game.MAIMAI) value.toInt().toString() else "%.2f".format(Locale.ROOT, value)

@Composable
internal fun IdentityCard(profile: Profile, best: Best?, switch: (() -> Unit)? = null) {
    val colors = if (profile.game == Game.MAIMAI) listOf(Color(0xFF11469E), Color(0xFF00868A))
        else listOf(Color(0xFF51268F), Color(0xFFA73468))
    val shape = RoundedCornerShape(26.dp)
    Box(Modifier.fillMaxWidth().background(Brush.linearGradient(colors), shape)
        .then(if (switch != null) Modifier.clickable(onClickLabel = "切换档案", onClick = switch) else Modifier)) {
        Canvas(Modifier.matchParentSize()) {
            repeat(26) { i ->
                val height = size.height * (0.07f + 0.16f * (1f + sin(i * .55f)) + .07f * sin(i * 1.6f))
                val x = size.width * (0.46f + i * .020f)
                drawLine(Color.White.copy(alpha = .16f), Offset(x, size.height * .55f - height / 2),
                    Offset(x, size.height * .55f + height / 2), size.width * .010f, StrokeCap.Round)
            }
        }
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(profile.description, Modifier.weight(1f), Color.White,
                    TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold))
                if (switch != null) Text("切换档案  ›", color = Color.White)
            }
            Text(profile.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold))
            Text(if (best == null) "RATING    —" else "RATING    ${profile.game.format(best.rating)}",
                color = Color.White, style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Medium))
        }
    }
}

internal fun LazyListScope.dashboard(
    profile: Profile, best: Best, history: List<Play>, tab: Int, select: (Int) -> Unit,
    switch: () -> Unit, record: () -> Unit,
) {
    val game = profile.game
    item { IdentityCard(profile, best, switch) }
    item { Action("＋  录入成绩", click = record) }
    item {
        MochiSegmentedControl(tab, select, persistentListOf("Best 50", "游玩记录  ${history.size}"), Modifier.fillMaxWidth())
    }
    fun rows(plays: List<Play>) {
        items(plays) { play ->
            val score = when (val result = play.result) {
                is ResultValue.Mai -> "%.4f%%".format(Locale.ROOT, result.achievement)
                is ResultValue.Chuni -> result.score.toString()
            }
            MochiListRow(title = play.title, subtitle = listOf(play.chartType, play.difficulty,
                play.constant.toString(), score).filter { it.isNotEmpty() }.joinToString("  ·  "),
                value = game.format(play.rating))
        }
    }
    if (tab == 0) {
        item { Text("B${game.oldSlots}    旧曲    ${best.old.size} / ${game.oldSlots}") }
        rows(best.old)
        item { Text("${if (game == Game.MAIMAI) "B15" else "N20"}    新曲    ${best.recent.size} / ${game.newSlots}") }
        rows(best.recent)
    } else rows(history)
    if (history.isEmpty()) item { Text("还没有成绩。录入一首曲目后，Rating 会自动更新。") }
}
