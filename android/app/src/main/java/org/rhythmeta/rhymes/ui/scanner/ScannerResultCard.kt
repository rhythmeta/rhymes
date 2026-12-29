package org.rhythmeta.rhymes.ui.scanner

import org.rhythmeta.rhymes.ui.components.sharedJacket
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.Jacket
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.chartHorizontalBrush
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.song.display
import org.rhythmeta.rhymes.ui.song.rankTint
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiMarqueeText
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun ScannerResultCard(
    hit: ScanReading, row: SongRow, game: Game, saved: Boolean, enabled: Boolean, onClick: () -> Unit,
) {
    val colors = MochiTheme.colorScheme
    val chart = hit.chart
    val mai = game == Game.MAIMAI
    // Use the same resolved chart as score entry. The matcher may correct the detector's type.
    val type = chart?.type?.uppercase()
    val levelKey = chart?.level()
    val accent = levelKey?.let { chartColor(game, it, colors.isDark) }
    val ink = if (levelKey != null && accent != null) chartHorizontalBrush(levelKey, accent) else null
    val source = if (!hit.isScore) {
        Modifier.mochiNavSource(row.source, MochiListDefaults.SectionCorner, MochiDefaults.groupedContainer())
    } else Modifier
    val body = MochiTheme.textStyles.body
    val bold = body.copy(fontWeight = FontWeight.Bold)
    val title = bold.copy(fontSize = 12.sp, lineHeight = 14.sp)
    val small = bold.copy(fontSize = 10.sp, lineHeight = 12.sp)
    MochiListSection(modifier = source) {
        Row(Modifier.fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(16.dp))
            Jacket(row, Modifier.size(40.dp).sharedJacket(row.source, 8.dp).clip(MochiRoundedRectangle(8.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (mai && accent != null && type != null) {
                        val tint = when {
                            type == "STD" || type == "STANDARD" -> if (colors.isDark) Color(0xFF64B5F6) else Color(0xFF1976D2)
                            type == "DX" -> if (colors.isDark) Color(0xFFFFB74D) else Color(0xFFE87500)
                            type == "UTAGE" -> if (colors.isDark) Color(0xFFD6549A) else Color(0xFFFF69B4)
                            else -> accent
                        }
                        Text(type, color = Color.White, style = bold.copy(fontSize = 8.sp, lineHeight = 9.sp),
                            modifier = Modifier.background(tint, MochiRoundedRectangle(4.dp))
                                .padding(horizontal = 3.dp, vertical = .5.dp))
                    }
                    MochiMarqueeText(hit.song.title, Modifier.weight(1f), color = colors.onSurface, style = title)
                }
                if (chart == null || accent == null) {
                    val subtitle = if (hit.isScore) appString(R.string.text_no_matching_charts) else hit.song.artist
                    MochiMarqueeText(subtitle, Modifier.fillMaxWidth(), color = colors.onSurfaceVariant,
                        style = body.copy(fontSize = 10.sp, lineHeight = 12.sp))
                } else {
                    val label = when (levelKey) {
                        "WE" -> "WORLD'S END"
                        "Re:M" -> "RE:MASTER"
                        else -> chart.difficulty.uppercase()
                    }
                    Text(label, style = bold.copy(brush = ink, fontSize = 11.sp, lineHeight = 13.sp))
                }
            }
            if (hit.isScore) {
                hit.result?.let { result ->
                    Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(if (mai) 1.dp else 0.dp)) {
                        Text(result.display(), style = if (mai) small else title)
                        val rank = result.rank.name
                        Text(rank, color = if (mai) rankTint(rank) else Color.Unspecified,
                            style = (if (mai) small.copy(fontSize = 9.sp, lineHeight = 10.sp) else small)
                                .copy(brush = if (mai) null else ink, fontWeight = FontWeight.Black))
                    }
                }
                val level = if (mai) chart?.internalLevel ?: chart?.levelLabel else hit.weAttribute ?: chart?.levelLabel
                if (accent != null && !level.isNullOrBlank()) Text(level, modifier = Modifier.padding(start = 8.dp),
                    style = body.copy(brush = ink, alpha = .85f, fontSize = 20.sp, lineHeight = 22.sp, fontWeight = FontWeight.Black))
            }
            Spacer(Modifier.width(4.dp))
            if (!hit.isScore || chart != null) Symbol(if (saved) "check" else "chevron-right", colors.onSurfaceVariant.copy(alpha = .4f), 24,
                label = if (saved) appString(R.string.text_saved) else null)
            Spacer(Modifier.width(16.dp))
        }
    }
}
