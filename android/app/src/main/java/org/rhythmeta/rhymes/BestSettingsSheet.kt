package org.rhythmeta.rhymes

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import kotlin.math.roundToInt

internal class BestPreferences(context: Context, profile: Profile) {
    private val store = context.getSharedPreferences("best_table", Context.MODE_PRIVATE)
    private val key = "${profile.game}:${profile.id}"
    var settings by mutableStateOf(store.getString(key, null)?.let {
        runCatching { BestSettings.decode(it) }.getOrNull()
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
    val defaults = BestSettings.defaults(game)
    var draft by remember { mutableStateOf(initial) }
    val filter = draft.filters
    val versions = catalog?.versions?.options(game).orEmpty()
    val colors = MochiTheme.colorScheme
    MochiSheetScaffold(
        modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
        header = {
            MochiSheetHeader(title = "Best 表设置",
                navigationIcon = {
                    MochiBarIconButton({ draft = defaults }) { Symbol("rotate-ccw", colors.onSurface, label = "重置") }
                }, actions = {
                    MochiBarIconButton({ done(draft) }, colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled)) {
                        Symbol("check", colors.onPrimary, label = "完成")
                    }
                })
        },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (catalog != null) MochiListSection {
            MochiListRow("理论 B50", subtitle = "显示当前版本的理论最高 Rating",
                onClick = { draft = draft.copy(theoretical = !draft.theoretical) },
                trailing = { MochiSwitch(draft.theoretical, onCheckedChange = null) })
            OptionRow("游戏版本", "layers", listOf("自动") + versions.map { catalog.versions.badge(game, it) },
                versions.indexOf(draft.version) + 1) {
                draft = draft.copy(version = versions.getOrNull(it - 1))
            }
            if (mai) OptionRow("计算定数", "calculator", listOf("默认", "使用拟合定数", "使用版本定数"),
                draft.constant.ordinal) { draft = draft.copy(constant = BestConstant.entries[it]) }
        }
        MochiListSection(header = "容量设置", footer = "当前总计 ${draft.old + draft.recent} 首") {
            CapacitySlider("旧曲", draft.old) { draft = draft.copy(old = it) }
            CapacitySlider("新曲", draft.recent) { draft = draft.copy(recent = it) }
        }
        MochiListSection(header = "难度等级", footer = if (mai)
            "必须选择至少一个参考难度。系统将筛选出包含该难度、且该难度定数在下方区间内的歌曲。" else null) {
            val names = mapOf("BAS" to "BASIC", "ADV" to "ADVANCED", "EXP" to "EXPERT",
                "MAS" to "MASTER", "Re:M" to "Re:MASTER", "ULT" to "ULTIMA")
            val levels = listOf("BAS", "ADV", "EXP", "MAS", if (mai) "Re:M" else "ULT")
            FilterChoices(levels, filter.difficulties, levels.associateWith { chartColor(game, it, colors.isDark) },
                label = { names.getValue(it) }) { draft = draft.copy(filters = filter.copy(difficulties = it)) }
            if (mai) LevelRange(filter, defaults.filters.maxLevel) { draft = draft.copy(filters = it) }
        }
        if (catalog != null && catalog.filterCategories.isNotEmpty()) MochiListSection(header = "分类") {
            FilterChoices(catalog.filterCategories, filter.categories) { draft = draft.copy(filters = filter.copy(categories = it)) }
        }
        if (mai) MochiListSection(header = "类型") {
            FilterChoices(listOf("DX", "标准"), filter.types, label = { if (it == "标准") "STD" else it }) {
                draft = draft.copy(filters = filter.copy(types = it))
            }
        }
        MochiListSection(header = if (mai) "评级" else "Rank") {
            FilterChoices(chartRanks.map { it.name }, draft.ranks) { draft = draft.copy(ranks = it) }
        }
        if (mai) MochiListSection(header = "DX 星") {
            FilterChoices((0..6).map { it.toString() }, draft.stars, label = { "$it★" }) { draft = draft.copy(stars = it) }
        } else MochiListSection(header = "CLEAR") {
            FilterChoices(listOf("CATASTROPHY", "ABSOLUTE", "BRAVE", "HARD", "CLEAR", "FAILED"), draft.clear) {
                draft = draft.copy(clear = it)
            }
        }
        MochiListSection(header = if (mai) "FC" else "FULL COMBO") {
            FilterChoices(if (mai) listOf("AP+", "AP", "FC+", "FC") else listOf("AJC", "AJ", "FC"), draft.combo) {
                draft = draft.copy(combo = it)
            }
        }
        MochiListSection(header = if (mai) "FS" else "FULL CHAIN") {
            FilterChoices(if (mai) listOf("FDX+", "FDX", "FS+", "FS") else listOf("金 FC", "铂 FC", "彩 FC"), draft.sync) {
                draft = draft.copy(sync = it)
            }
        }
    }
}

@Composable
private fun CapacitySlider(label: String, count: Int, change: (Int) -> Unit) {
    SettingsSliderRow(label, count.toFloat(), "$count 首", 1f..99f, 97) { change(it.roundToInt()) }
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
