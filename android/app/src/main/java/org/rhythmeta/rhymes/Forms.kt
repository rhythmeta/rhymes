package org.rhythmeta.rhymes

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.*
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.list.MochiListSection

internal val games = listOf("maimai DX", "CHUNITHM")
internal val Server.displayName: String
    get() = when (this) {
        Server.JP -> "日服"
        Server.INTL -> "国际服"
        Server.CN -> "国服"
    }

internal val Profile.description get() = games[game.ordinal] + "  ·  " + server.displayName

@Composable
internal fun Action(title: String, enabled: Boolean = true, click: () -> Unit) {
    MochiButton(onClick = click, modifier = Modifier.fillMaxWidth(), enabled = enabled) { Text(title) }
}

@Composable
private fun Choice(items: List<String>, selected: Int, update: (Int) -> Unit) {
    MochiSegmentedControl(selected, update, items.toImmutableList(), Modifier.fillMaxWidth())
}

@Composable
internal fun PlayForm(profile: Profile, enabled: Boolean, preset: Play? = null, maxDx: Int = 0, save: (Play) -> Unit) {
    val mai = profile.game == Game.MAIMAI
    val levels = listOf("BAS", "ADV", "EXP", "MAS", if (mai) "Re:M" else "ULT")
    val types = listOf("DX", "标准")
    var title by rememberSaveable { mutableStateOf(preset?.title.orEmpty()) }
    var difficulty by rememberSaveable { mutableIntStateOf(3) }
    var type by rememberSaveable { mutableIntStateOf(0) }
    var group by rememberSaveable { mutableIntStateOf(if (preset?.isNew == true) 1 else 0) }
    var ap by rememberSaveable { mutableIntStateOf(0) }
    var level by rememberSaveable { mutableStateOf(preset?.constant?.toString().orEmpty()) }
    var score by rememberSaveable { mutableStateOf("") }
    val special = preset?.chartKey != null && preset.difficulty in listOf("WE", "宴")
    val constant = if (special) 0.0 else level.toDoubleOrNull()?.takeIf { it in 1.0..20.0 }
    val combos = if (mai) listOf("无", "FC", "FC+", "AP", "AP+") else listOf("无", "FC", "AJ", "AJC")
    val syncs = if (mai) listOf("无", "SYNC", "FS", "FS+", "FDX", "FDX+") else listOf("无", "金 FC", "铂 FC", "彩 FC")
    val clears = listOf("无", "FAILED", "CLEAR", "HARD", "BRAVE", "ABSOLUTE", "CATASTROPHY")
    var combo by rememberSaveable { mutableIntStateOf(0) }
    var sync by rememberSaveable { mutableIntStateOf(0) }
    var clear by rememberSaveable { mutableIntStateOf(0) }
    var dx by rememberSaveable { mutableStateOf("") }
    val dxScore = dx.toIntOrNull()?.takeIf { it >= 0 && (maxDx <= 0 || it <= maxDx) }
    val result = if (mai) {
        score.toDoubleOrNull()?.takeIf { it in 0.0..101.0 }?.let { ResultValue.Mai(it, ap == 1) }
    } else {
        score.toIntOrNull()?.takeIf { it in 0..1_010_000 }?.let { ResultValue.Chuni(it) }
    }
    val savedTitle = if (preset?.songId != null) title else title.trim()
    val draft = if (constant != null && result != null && savedTitle.isNotEmpty() && (dx.isBlank() || dxScore != null)) {
        Play(profile.id, savedTitle, preset?.difficulty ?: levels[difficulty],
            preset?.chartType ?: if (mai) types[type] else "",
            constant, group == 1, result, 0, preset?.songId, dxScore,
            combos[combo].takeIf { combo > 0 } ?: "AP".takeIf { ap == 1 },
            syncs[sync].takeIf { sync > 0 }, clears[clear].takeIf { clear > 0 },
            chartKey = preset?.chartKey)
    } else null
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(profile.name + "  ·  " + profile.description, color = MochiTheme.colorScheme.onSurfaceVariant)
        if (preset == null) {
            MochiTextField(title, { title = it }, Modifier.fillMaxWidth(), placeholder = "曲名", maxLength = 120)
            Choice(levels, difficulty) { difficulty = it }
            if (mai) Choice(types, type) { type = it }
        } else {
            Text(listOf(title, preset.chartType, preset.difficulty).filter { it.isNotBlank() }.joinToString(" · "),
                style = MochiTheme.textStyles.navTitle)
        }
        if (!special) {
            Choice(listOf("旧曲 B${profile.game.oldSlots}", "新曲 ${if (mai) "B15" else "N20"}"), group) { group = it }
            Text("谱面定数")
            MochiTextField(level, { level = it.replace(',', '.') }, Modifier.fillMaxWidth(),
                placeholder = "例如 14.5", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                error = if (level.isNotEmpty() && constant == null) "请输入 1–20 之间的定数" else null)
        }
        val hint = if (mai) "达成率 (%)  0–101" else "分数  0–1010000"
        Text(hint)
        MochiTextField(score, { score = it.replace(',', '.') }, Modifier.fillMaxWidth(),
            placeholder = if (mai) "100.5000" else "1007500",
            keyboardOptions = KeyboardOptions(keyboardType = if (mai) KeyboardType.Decimal else KeyboardType.Number),
            error = if (score.isNotEmpty() && result == null) "请检查成绩范围和格式" else null)
        if (mai) {
            MochiTextField(dx, { dx = it }, Modifier.fillMaxWidth(),
                placeholder = if (maxDx > 0) "DX 分数（0–$maxDx，可选）" else "DX 分数（可选）",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                error = if (dx.isNotBlank() && dxScore == null) "请检查 DX 分数" else null)
            if (!special) Choice(listOf("无加分", "CiRCLE AP +1"), ap) { ap = it; if (ap == 1 && combo < 3) combo = 3 }
        }
        MochiListSection {
            if (!mai) OptionRow("CLEAR", "flag", clears, clear) { clear = it }
            OptionRow("COMBO", "sparkles", combos, combo) { combo = it; if (it < 3) ap = 0 }
            OptionRow(if (mai) "SYNC" else "CHAIN", "link", syncs, sync) { sync = it }
        }
        Action(draft?.takeUnless { special }?.let { "保存成绩    ·    Rating ${profile.game.format(it.rating)}" } ?: "保存成绩",
            enabled && draft != null) {
            draft?.let { save(it.copy(playedAt = System.currentTimeMillis())) }
        }
    }
}
