package org.rhythmeta.rhymes.ui.song

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.localization.gameLabel
import org.rhythmeta.rhymes.ui.catalog.chartBrush
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.chartHorizontalBrush
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.scanner.ScanReading
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/** 歌曲详情页「记录成绩」面板所需的快照；打开面板后不会随历史成绩刷新。 */
internal data class ScoreEntryTarget(
    val key: String,
    val title: String,
    val displayTitle: String,
    val artist: String,
    val difficulty: String,
    val difficultyLabel: String,
    val chartType: String,
    val constant: Double,
    val isNew: Boolean,
    val songId: String?,
    val chartKey: String?,
    val best: Play?,
    val secondaryMax: Int,
    val levelLabel: String?,
    val scan: ScanReading? = null,
)

private data class ScoreChoice(val label: String, val value: String?)

private val maiComboChoices = listOf(
    ScoreChoice("无", null),
    ScoreChoice("FC", "FC"),
    ScoreChoice("FC+", "FC+"),
    ScoreChoice("AP", "AP"),
    ScoreChoice("AP+", "AP+"),
)

private val maiSyncChoices = listOf(
    ScoreChoice("无", null),
    ScoreChoice("Sync", "SYNC"),
    ScoreChoice("FS", "FS"),
    ScoreChoice("FS+", "FS+"),
    ScoreChoice("FDX", "FDX"),
    ScoreChoice("FDX+", "FDX+"),
)

private val chuniClearChoices = listOf(
    ScoreChoice("CATASTROPHY", "CATASTROPHY"),
    ScoreChoice("ABSOLUTE", "ABSOLUTE"),
    ScoreChoice("BRAVE", "BRAVE"),
    ScoreChoice("HARD", "HARD"),
    ScoreChoice("CLEAR", "CLEAR"),
    ScoreChoice("FAILED", "FAILED"),
)

private val chuniComboChoices = listOf(
    ScoreChoice("无", null),
    ScoreChoice("AJC", "AJC"),
    ScoreChoice("AJ", "AJ"),
    ScoreChoice("FC", "FC"),
)

private val chuniChainChoices = listOf(
    ScoreChoice("无", null),
    ScoreChoice("彩 FC", "彩 FC"),
    ScoreChoice("铂 FC", "铂 FC"),
    ScoreChoice("金 FC", "金 FC"),
)

private val ongekiComboChoices = listOf(
    ScoreChoice("无", null), ScoreChoice("FC", "FC"), ScoreChoice("AB", "AB"),
)
private val ongekiBellChoices = listOf(ScoreChoice("无", null), ScoreChoice("FB", "FB"))

private enum class StatusKind { OngekiMark, MaiCombo, MaiSync, ChuniClear, ChuniCombo, ChuniChain }

/**
 * 歌曲详情页的记录成绩底部面板。布局与字段顺序沿用旧 maimaid / chunithmd，
 * 容器、输入框、下拉和按钮换成 Mochi 组件。
 */
@Composable
internal fun RecordScoreSheet(
    profile: Profile,
    target: ScoreEntryTarget,
    close: () -> Unit,
    clearTint: Color = MochiTheme.colorScheme.primary,
    record: suspend (Play) -> Unit,
) {
    val mai = profile.game == Game.MAIMAI
    val ongeki = profile.game == Game.ONGEKI
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val key = profile.id + ":" + target.key
    val best = target.best

    val scan = target.scan
    val previous = best.takeIf { scan == null && it?.profileId == profile.id }
    val previousOngeki = previous?.result as? ResultValue.Ongeki
    val initialAchievement = (scan?.achievement ?: (previous?.result as? ResultValue.Mai)?.achievement)?.let(::formatAchievement).orEmpty()
    val initialScore = (scan?.score ?: previousOngeki?.score ?: (previous?.result as? ResultValue.Chuni)?.score)?.toString().orEmpty()
    val initialDx = (scan?.dx ?: previous?.dxScore?.takeIf { it > 0 })?.toString().orEmpty()
    val initialCombo = if (ongeki) previous?.combo?.removeSuffix("+").orEmpty()
        else normalizeCombo(profile.game, scan?.combo ?: previous?.combo).orEmpty()
    val initialSync = when (profile.game) {
        Game.MAIMAI -> normalizeMaiSync(scan?.sync ?: previous?.sync)
        Game.CHUNITHM -> normalizeChuniChain(previous?.sync)
        Game.ONGEKI -> previous?.sync
    }.orEmpty()
    val initialClear = normalizeClear(scan?.clear ?: previous?.clear) ?: "CLEAR"

    var achievementText by rememberSaveable(key) { mutableStateOf(initialAchievement) }
    var scoreText by rememberSaveable(key) { mutableStateOf(initialScore) }
    var platinumText by rememberSaveable(key) { mutableStateOf(previousOngeki?.platinum?.toString().orEmpty()) }

    var dxText by rememberSaveable(key) { mutableStateOf(initialDx) }
    var combo by rememberSaveable(key) { mutableStateOf(initialCombo) }
    var sync by rememberSaveable(key) { mutableStateOf(initialSync) }
    var clear by rememberSaveable(key) { mutableStateOf(initialClear) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    val achievementValue = achievementText.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
    val achievementError = when {
        achievementText.isBlank() -> null
        achievementValue == null || !achievementValue.isFinite() -> appString(R.string.text_enter_a_valid_achievement_rate)
        achievementValue !in 0.0..101.0 -> appString(R.string.text_achievement_must_be_between_0_and_101)
        else -> null
    }
    val parsedAchievement = achievementValue?.takeIf { it.isFinite() && it in 0.0..101.0 }
    val dxValue = dxText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
    val dxError = when {
        dxText.isBlank() -> null
        dxValue == null -> appString(R.string.text_enter_a_valid_dx_score)
        dxValue < 0 -> appString(R.string.text_dx_score_cannot_be_negative)
        target.secondaryMax > 0 && dxValue > target.secondaryMax -> appString(R.string.text_dx_score_cannot_exceed, target.secondaryMax)
        else -> null
    }
    val scoreValue = scoreText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
    val scoreError = when {
        scoreText.isBlank() -> null
        scoreValue == null -> appString(R.string.text_enter_a_valid_score)
        scoreValue !in 0..1_010_000 -> appString(R.string.text_score_must_be_between_0_and_1)
        else -> null
    }
    val parsedScore = scoreValue?.takeIf { it in 0..1_010_000 }
    val maximum = ongeki && parsedScore == OngekiRating.MAX
    val selectedCombo = if (maximum) "AB+" else combo.ifEmpty { null }
    val selectedSync = if (maximum) "FB" else sync.ifEmpty { null }
    val platinum = platinumText.toIntOrNull()

    val platinumMax = target.secondaryMax.takeIf { it > 0 }
    val platinumError = if (platinumText.isNotEmpty() &&
        (platinum == null || platinumMax != null && platinum > platinumMax))
        appString(R.string.text_score_out_of_range, "PLATINUM") else null
    val valid = if (mai) parsedAchievement != null && dxError == null
        else parsedScore != null && platinumError == null
    val rank = if (mai) parsedAchievement?.let { ResultValue.Mai(it).rank.name }
        else if (ongeki) parsedScore?.let { ResultValue.Ongeki(it).rank.name }
        else parsedScore?.let { ResultValue.Chuni(it).rank.name }

    fun edited() {
        failed = false
    }

    val submit: () -> Unit = submit@{
        if (busy || !valid) return@submit
        focusManager.clearFocus()
        busy = true
        failed = false
        scope.launch {
            try {
                val play = if (mai) {
                    Play(
                        profileId = profile.id,
                        title = target.title,
                        difficulty = target.difficulty,
                        chartType = target.chartType,
                        constant = target.constant,
                        isNew = target.isNew,
                        result = ResultValue.Mai(parsedAchievement!!,
                            // 旧客户端按版本自动判断 CiRCLE AP 加成；rhymes 把加成记在成绩上。
                            circleAp = selectedCombo == "AP" || selectedCombo == "AP+"),
                        playedAt = System.currentTimeMillis(),
                        songId = target.songId,
                        dxScore = dxValue?.takeIf { it > 0 },
                        combo = selectedCombo,
                        sync = sync.ifEmpty { null },
                        clear = null,
                        chartKey = target.chartKey,
                    )
                } else {
                    Play(
                        profileId = profile.id,
                        title = target.title,
                        difficulty = target.difficulty,
                        chartType = target.chartType,
                        constant = target.constant,
                        isNew = target.isNew,
                        result = if (ongeki) ResultValue.Ongeki(parsedScore!!, platinum)
                            else ResultValue.Chuni(parsedScore!!),
                        playedAt = System.currentTimeMillis(),
                        songId = target.songId,
                        combo = selectedCombo,
                        sync = selectedSync,
                        clear = if (ongeki) null else clear.ifEmpty { null },
                        chartKey = target.chartKey,
                    )
                }
                record(play)
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
                busy = false
            }
        }
    }

    MochiSheetScaffold(
        modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
        header = {
            MochiSheetHeader(
                title = appString(R.string.text_record_score),
                navigationIcon = {
                    MochiBarIconButton(onClick = close, enabled = !busy) {
                        Symbol("x", tint = MochiTheme.colorScheme.onSurface, label = appString(R.string.text_cancel))
                    }
                },
                actions = {
                    if (valid && !busy) {
                        MochiBarIconButton(
                            onClick = submit,
                            colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled),
                        ) {
                            Symbol("check", tint = MochiTheme.colorScheme.onPrimary, label = appString(R.string.text_save))
                        }
                    }
                },
            )
        },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScoreEntrySongCard(profile.game, target)

        MochiListSection(header = appString(R.string.text_scores_detail)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = rank ?: "—",
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    style = MochiTheme.textStyles.headlineLarge.copy(
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    ),
                    color = rank?.let { rankTint(it) } ?: MochiTheme.colorScheme.onSurfaceVariant,
                )
                if (mai) {
                    MochiTextField(
                        value = achievementText,
                        onValueChange = { raw ->
                            acceptedAchievementInput(raw)?.let {
                                if (it != achievementText) {
                                    achievementText = it
                                    edited()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = appString(R.string.text_achievement_detail),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        error = achievementError,
                    )
                } else {
                    MochiTextField(
                        value = scoreText,
                        onValueChange = { raw ->
                            acceptedScoreInput(raw)?.let {
                                if (it != scoreText) {
                                    scoreText = it
                                    edited()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = if (ongeki) "TECHNICAL SCORE" else appString(R.string.text_score),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = if (ongeki) ImeAction.Next else ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                        error = scoreError,
                    )
                }
                if (mai || ongeki) {
                    MochiTextField(
                        value = if (ongeki) platinumText else dxText,
                        onValueChange = { raw ->
                            acceptedPointsInput(raw, target.secondaryMax)?.let {
                                if (it != (if (ongeki) platinumText else dxText)) {
                                    if (ongeki) platinumText = it else dxText = it
                                    edited()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = if (ongeki) "PLATINUM SCORE" + platinumMax?.let { " / $it" }.orEmpty()
                            else if (target.secondaryMax > 0) appString(R.string.text_dx_score, target.secondaryMax) else appString(R.string.text_dx_score_detail),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                        error = if (ongeki) platinumError else dxError,
                    )
                }
            }
        }

        MochiListSection(header = appString(R.string.text_status)) {
            if (mai) {
                ScoreOptionRow("COMBO", "sparkles", maiComboChoices, combo, StatusKind.MaiCombo, !busy) {
                    combo = it.orEmpty()
                    edited()
                }
                ScoreOptionRow("SYNC", "link", maiSyncChoices, sync, StatusKind.MaiSync, !busy) {
                    sync = it.orEmpty()
                    edited()
                }
            } else if (ongeki) {
                val choices = if (maximum) listOf(ScoreChoice("AB+", "AB+")) else ongekiComboChoices
                ScoreOptionRow("COMBO", "sparkles", choices, selectedCombo, StatusKind.OngekiMark, !busy && !maximum) {
                    combo = it.orEmpty()
                    edited()
                }
                ScoreOptionRow("FULL BELL", "bell", ongekiBellChoices, selectedSync, StatusKind.OngekiMark, !busy && !maximum) {
                    sync = it.orEmpty()
                    edited()
                }
            } else {
                ScoreOptionRow(appString(R.string.text_clear_status), "flag", chuniClearChoices, clear, StatusKind.ChuniClear, !busy) {
                    clear = it.orEmpty()
                    edited()
                }
                ScoreOptionRow(appString(R.string.text_combo_status), "sparkles", chuniComboChoices, combo, StatusKind.ChuniCombo, !busy) {
                    combo = it.orEmpty()
                    edited()
                }
                ScoreOptionRow(appString(R.string.text_chain_status), "link", chuniChainChoices, sync, StatusKind.ChuniChain, !busy) {
                    sync = it.orEmpty()
                    edited()
                }
            }
        }

        if (failed) {
            Text(
                text = appString(R.string.text_could_not_save_try_again_detail),
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        if (best != null) ScoreEntryBestCard(best, target.secondaryMax, clearTint)
    }
}

@Composable
private fun ScoreEntrySongCard(game: Game, target: ScoreEntryTarget) {
    val dark = MochiTheme.colorScheme.isDark
    val accent = chartColor(game, target.difficulty, dark)
    val brush = chartBrush(target.difficulty, accent, false)
    val ink = chartHorizontalBrush(target.difficulty, accent)
    val shape = MochiTheme.shapes.extraLarge
    val background = chartBrush(target.difficulty, accent, false, if (dark) .20f else .10f)
    val levelValue = if (target.constant > 0.0) {
        "%.1f".format(Locale.ROOT, target.constant)
    } else {
        target.levelLabel?.takeIf { it.isNotBlank() } ?: "—"
    }
    MochiSurface(
        modifier = Modifier.fillMaxWidth().border(1.dp, chartBrush(target.difficulty, accent, false, .18f), shape),
        shape = shape,
        color = MochiDefaults.groupedContainer(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().background(background, shape).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(4.dp).height(44.dp).background(brush, CircleShape))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = target.displayTitle,
                    style = MochiTheme.textStyles.navTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = target.artist,
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = target.difficultyLabel,
                    style = MochiTheme.textStyles.subhead.copy(brush = ink, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (game == Game.MAIMAI && target.chartType.isNotBlank()) {
                        Text(
                            text = target.chartType,
                            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Bold),
                            color = accent.copy(alpha = 0.82f),
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = levelValue,
                        style = MochiTheme.textStyles.navTitle.copy(brush = ink, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreOptionRow(
    label: String,
    icon: String,
    choices: List<ScoreChoice>,
    selectedValue: String?,
    kind: StatusKind,
    enabled: Boolean,
    select: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val items = remember(choices) { choices.map { MochiItem(gameLabel(it.label)) }.toImmutableList() }
    val current = selectedValue?.takeIf { it.isNotEmpty() }
    val selectedIndex = choices.indexOfFirst { it.value == current }.coerceAtLeast(0)
    val tint = statusTint(kind, current)
    MochiListRow(
        title = label,
        leading = { Symbol(icon) },
        enabled = enabled,
        onClick = if (enabled) ({ expanded = true }) else null,
        trailing = {
            MochiDropdown(
                expanded = expanded,
                onExpandedChange = { if (enabled) expanded = it },
                items = items,
                onItemClick = { index ->
                    expanded = false
                    select(choices.getOrNull(index)?.value)
                },
                enabled = enabled,
                selectedIndex = selectedIndex,
            ) {
                Text(
                    text = gameLabel(choices.getOrNull(selectedIndex)?.label.orEmpty()),
                    style = MochiTheme.textStyles.body,
                    color = tint ?: MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 136.dp),
                )
                Spacer(Modifier.width(6.dp))
                Symbol("chevrons-up-down", tint ?: MochiTheme.colorScheme.onSurfaceVariant, 15)
            }
        },
    )
}

@Composable
private fun ScoreEntryBestCard(best: Play, secondaryMax: Int, clearTint: Color) {
    MochiListSection(header = appString(R.string.text_current_best)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = best.result.display(),
                style = MochiTheme.textStyles.navTitle.copy(fontWeight = FontWeight.Bold),
            )
            StatusBadges(best, secondaryMax, clearTint, rank = true, alwaysShowClear = true, wrap = best.result is ResultValue.Ongeki)
        }
    }
}

@Composable
private fun statusTint(kind: StatusKind, value: String?): Color? {
    if (value == null) return null
    val dark = MochiTheme.colorScheme.isDark
    fun tone(darkColor: Long, lightColor: Long) = if (dark) Color(darkColor) else Color(lightColor)
    return when (kind) {
        StatusKind.OngekiMark -> if (value == "FC") rankTint("A") else rankTint("S")
        StatusKind.MaiCombo -> when (value) {
            "FC", "FC+" -> tone(0xFF33BF33, 0xFF196839)
            "AP", "AP+" -> rankTint("S")
            else -> null
        }
        StatusKind.MaiSync -> when (value) {
            "SYNC", "FS", "FS+" -> tone(0xFF4D80FF, 0xFF205D9F)
            "FDX", "FDX+" -> rankTint("S")
            else -> null
        }
        StatusKind.ChuniClear -> when (value) {
            "CATASTROPHY" -> tone(0xFFAF52DE, 0xFF7133AD)
            "ABSOLUTE" -> tone(0xFF4D80FF, 0xFF205D9F)
            "BRAVE" -> tone(0xFF34C759, 0xFF196839)
            "HARD" -> tone(0xFFFF9500, 0xFFA14600)
            "CLEAR" -> tone(0xFF5AC8FA, 0xFF168998)
            "FAILED" -> tone(0xFFFF3B30, 0xFFC62828)
            else -> null
        }
        StatusKind.ChuniCombo -> when (value) {
            "AJC", "AJ" -> tone(0xFFFF9500, 0xFFA14600)
            "FC" -> tone(0xFF34C759, 0xFF196839)
            else -> null
        }
        StatusKind.ChuniChain -> when (value) {
            "彩 FC" -> tone(0xFFB47BE1, 0xFF7133AD)
            "铂 FC" -> tone(0xFFB7C4D6, 0xFF61646B)
            "金 FC" -> tone(0xFFD4A72C, 0xFF715900)
            else -> null
        }
    }
}

private fun formatAchievement(value: Double): String = "%.4f".format(Locale.ROOT, value)

private fun normalizeCombo(game: Game, value: String?): String? {
    val normalized = value?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
    return if (game == Game.MAIMAI) {
        when (normalized) {
            "FC" -> "FC"
            "FC+", "FCP" -> "FC+"
            "AP" -> "AP"
            "AP+", "APP" -> "AP+"
            else -> null
        }
    } else {
        normalizeChuniCombo(normalized)
    }
}

private fun normalizeChuniCombo(value: String?): String? = when (value?.trim()?.uppercase(Locale.ROOT)) {
    "FC", "FC+", "FULLCOMBO" -> "FC"
    "AJ", "AP", "ALLJUSTICE" -> "AJ"
    "AJC", "AP+", "ALLJUSTICECRITICAL" -> "AJC"
    else -> null
}

private fun normalizeMaiSync(value: String?): String? = when (value?.trim()?.uppercase(Locale.ROOT)) {
    "SYNC", "S" -> "SYNC"
    "FS" -> "FS"
    "FS+", "FSP" -> "FS+"
    "FDX", "FSD" -> "FDX"
    "FDX+", "FSDP" -> "FDX+"
    else -> null
}

private fun normalizeChuniChain(value: String?): String? = when (value?.trim()?.uppercase(Locale.ROOT)) {
    "彩 FC", "彩FC", "FULLCHAIN3", "彩虹 FC", "虹 FC" -> "彩 FC"
    "铂 FC", "铂FC", "FULLCHAIN", "FS", "FS+" -> "铂 FC"
    "金 FC", "金FC", "FULLCHAIN2", "FDX", "FDX+" -> "金 FC"
    else -> null
}

private fun normalizeClear(value: String?): String? = when (value?.trim()?.uppercase(Locale.ROOT)) {
    "CATASTROPHY", "ABSOLUTE", "BRAVE", "HARD", "CLEAR", "FAILED" -> value.trim().uppercase(Locale.ROOT)
    else -> null
}

private val AchievementInputPattern = Regex("^[0-9]{0,3}(?:\\.[0-9]{0,4})?$")
private const val MaximumAchievement = 101.0

private fun acceptedAchievementInput(value: String): String? {
    val normalized = value.replace(',', '.')
    if (!AchievementInputPattern.matches(normalized)) return null
    val parsed = normalized.toDoubleOrNull()
    if (parsed != null && parsed > MaximumAchievement) return null
    return normalized
}

private fun acceptedPointsInput(value: String, maximum: Int): String? {
    if (value.isEmpty()) return value
    if (value.any { it !in '0'..'9' }) return null
    val parsed = value.toIntOrNull() ?: return null
    if (maximum in 1..<parsed) return null
    return value
}

private fun acceptedScoreInput(value: String): String? {
    if (value.length > 7) return null
    if (value.any { it !in '0'..'9' }) return null
    val parsed = value.toIntOrNull() ?: 0
    if (parsed > 1_010_000) return null
    return value
}
