package org.rhythmeta.rhymes.ui.best

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.FilterChoices
import org.rhythmeta.rhymes.ui.catalog.LevelRange
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.profile.OptionRow
import org.rhythmeta.rhymes.ui.song.rankTint
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

internal class BestPreferences(context: Context, profile: Profile) {
    private val store = context.getSharedPreferences("best_table", Context.MODE_PRIVATE)
    private val key = "${profile.game}:${profile.id}"
    var settings by mutableStateOf(store.getString(key, null)?.let {
        runCatching { BestSettings.decode(profile.game, it) }.getOrNull()
    } ?: BestSettings.defaults(profile.game))
        private set

    fun update(value: BestSettings) {
        settings = value
        store.edit().putString(key, value.encode()).apply()
    }
}

internal val LocalBestPreferences = compositionLocalOf<BestPreferences?> { null }

@Composable
internal fun BestSettingsSheet(
    profile: Profile, catalog: InstalledCatalog?, initial: BestSettings, done: (BestSettings) -> Unit,
) {
    val game = profile.game
    val mai = game == Game.MAIMAI
    val ongeki = game == Game.ONGEKI
    val defaults = BestSettings.defaults(game)
    var draft by remember { mutableStateOf(initial) }
    val filter = draft.filters
    val versions = catalog?.versions?.serverOptions(game, profile.server).orEmpty()
    val colors = MochiTheme.colorScheme
    MochiSheetScaffold(
        modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
        header = {
            MochiSheetHeader(title = appString(R.string.text_best_settings),
                navigationIcon = {
                    MochiBarIconButton({ draft = defaults }) { Symbol("rotate-ccw", colors.onSurface, label = appString(R.string.text_reset)) }
                }, actions = {
                    MochiBarIconButton({ done(draft) }, colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled)) {
                        Symbol("check", colors.onPrimary, label = appString(R.string.text_done))
                    }
                })
        },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (catalog != null) MochiListSection {
            MochiListRow(appString(if (ongeki) R.string.best110_theoretical else R.string.best50_theoretical),
                subtitle = appString(R.string.text_show_the_maximum_rating_for_this_version),
                onClick = { draft = draft.copy(theoretical = !draft.theoretical) },
                trailing = { MochiSwitch(draft.theoretical, onCheckedChange = null) })
            OptionRow(appString(R.string.text_game_version), "layers", listOf(appString(R.string.text_auto)) + versions.map { catalog.versions.serverBadge(game, profile.server, it) },
                versions.indexOf(draft.version) + 1) {
                draft = draft.copy(version = versions.getOrNull(it - 1))
            }
            if (mai) OptionRow(appString(R.string.text_calculation_constants), "calculator", listOf(appString(R.string.text_default), appString(R.string.text_use_fitted_constants), appString(R.string.text_use_version_constants)),
                draft.constant.ordinal) { draft = draft.copy(constant = BestConstant.entries[it]) }
        }
        if (!ongeki) MochiListSection(header = appString(R.string.text_capacity), footer = appString(R.string.text_total_songs, draft.old + draft.recent)) {
            CapacitySlider(appString(R.string.best50_export_old_title), draft.old) { draft = draft.copy(old = it) }
            CapacitySlider(appString(R.string.best50_export_new_title), draft.recent) { draft = draft.copy(recent = it) }
        }
        MochiListSection(header = appString(R.string.text_difficulty), footer =
            appString(R.string.text_select_a_difficulty_to_filter_by_its)) {
            val names = mapOf("BAS" to "BASIC", "ADV" to "ADVANCED", "EXP" to "EXPERT",
                "MAS" to "MASTER", "Re:M" to "Re:MASTER", "ULT" to "ULTIMA", "LUN" to "LUNATIC")
            val levels = BestSettings.difficultyOptions(game)
            FilterChoices(levels, filter.difficulties, levels.associateWith { chartColor(game, it, colors.isDark) },
                label = { names.getValue(it) }) { draft = draft.copy(filters = filter.copy(difficulties = it)) }
            LevelRange(filter, game, catalog) { draft = draft.copy(filters = it) }
        }
        if (catalog != null && catalog.filterCategories.isNotEmpty()) MochiListSection(header = appString(R.string.best50_export_filter_category)) {
            FilterChoices(catalog.filterCategories, filter.categories) { draft = draft.copy(filters = filter.copy(categories = it)) }
        }
        if (mai) MochiListSection(header = appString(R.string.best50_export_filter_type)) {
            FilterChoices(listOf("DX", "标准"), filter.types, label = { if (it == "标准") "STD" else it }) {
                draft = draft.copy(filters = filter.copy(types = it))
            }
        }
        MochiListSection(header = if (mai) appString(R.string.best50_export_filter_rank) else "Rank") {
            FilterChoices((if (ongeki) OngekiRating.ranks else chartRanks).map { it.name }, draft.ranks) { draft = draft.copy(ranks = it) }
        }
        if (mai) MochiListSection(header = appString(R.string.best50_export_filter_dx_stars)) {
            FilterChoices((0..6).map { it.toString() }, draft.stars, label = { "$it★" }) { draft = draft.copy(stars = it) }
        } else if (ongeki) MochiListSection(header = appString(R.string.best_platinum_stars)) {
            FilterChoices((0..5).map { it.toString() }, draft.stars, label = { "$it★" }) { draft = draft.copy(stars = it) }
        } else MochiListSection(header = "CLEAR") {
            FilterChoices(listOf("CATASTROPHY", "ABSOLUTE", "BRAVE", "HARD", "CLEAR", "FAILED"), draft.clear) {
                draft = draft.copy(clear = it)
            }
        }
        val gold = rankTint("S")
        val goldAccents = if (mai) mapOf("AP" to gold, "AP+" to gold, "FDX" to gold, "FDX+" to gold) else emptyMap()
        MochiListSection(header = if (mai) "FC" else if (ongeki) "COMBO" else "FULL COMBO") {
            FilterChoices(if (mai) listOf("AP+", "AP", "FC+", "FC") else if (ongeki) listOf("AB+", "AB", "FC") else listOf("AJC", "AJ", "FC"), draft.combo, goldAccents) {
                draft = draft.copy(combo = it)
            }
        }
        MochiListSection(header = if (mai) "FS" else if (ongeki) "FULL BELL" else "FULL CHAIN") {
            FilterChoices(if (mai) listOf("FDX+", "FDX", "FS+", "FS") else if (ongeki) listOf("FB") else listOf("金 FC", "铂 FC", "彩 FC"), draft.sync, goldAccents) {
                draft = draft.copy(sync = it)
            }
        }
    }
}

@Composable
private fun CapacitySlider(label: String, count: Int, change: (Int) -> Unit) {
    SettingsSliderRow(label, count.toFloat(), appString(R.string.text_songs, count), 1f..99f, 97) { change(it.roundToInt()) }
}

@Composable
internal fun SettingsSliderRow(
    label: String, value: Float, display: String, range: ClosedFloatingPointRange<Float>,
    steps: Int, enabled: Boolean = true, modifier: Modifier = Modifier, change: (Float) -> Unit,
) {
    val style = MochiTheme.textStyles.subhead
    val textStyle = if (enabled) style else style.copy(color = MochiTheme.colorScheme.onSurfaceVariant)
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = textStyle)
        MochiSlider(value = value, onValueChange = change, modifier = Modifier.weight(1f),
            valueRange = range, steps = steps, enabled = enabled,
            colors = MochiSliderDefaults.colors(tick = androidx.compose.ui.graphics.Color.Transparent))
        Text(display, modifier = Modifier.widthIn(min = 48.dp), style = textStyle, maxLines = 1)
    }
}
