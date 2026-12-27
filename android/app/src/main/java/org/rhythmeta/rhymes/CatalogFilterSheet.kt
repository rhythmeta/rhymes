package org.rhythmeta.rhymes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.util.Locale
import kotlin.math.roundToInt

private val commonDifficulties = listOf("basic", "advanced", "expert", "master")
private val maiDifficulties = commonDifficulties + "remaster"
private val chuniDifficulties = commonDifficulties + listOf("ultima", "world's end")
private val chartTypes = listOf("dx", "std", "utage")
private val difficultyGradients = mapOf(
    "ultima" to chartBrush("ULT", chartColor(Game.CHUNITHM, "ULT", dark = false), dot = false),
    "world's end" to Brush.horizontalGradient(worldsEnd),
)
private val chartColors = mapOf(
    "basic" to Color(0xFF238449), "advanced" to Color(0xFFAF6400),
    "expert" to Color(0xFFCB3552), "master" to Color(0xFF813FC1),
    "remaster" to Color(0xFF9B55B3), "dx" to Color(0xFFC05900),
    "std" to Color(0xFF236FC0), "utage" to Color(0xFFBC357F),
)

@Composable
internal fun CatalogFilterSheet(catalog: InstalledCatalog?, preferences: SongPreferences, done: () -> Unit) {
    val mai = preferences.game == Game.MAIMAI
    val filter = preferences.filter
    val colors = MochiTheme.colorScheme
    MochiSheetScaffold(
        modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
        header = {
            MochiSheetHeader(
                title = "筛选",
                navigationIcon = {
                    MochiBarIconButton(onClick = preferences::reset) {
                        Symbol("rotate-ccw", colors.onSurface, label = "重置筛选")
                    }
                },
                actions = {
                    MochiBarIconButton(onClick = done, colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled)) {
                        Symbol("check", colors.onPrimary, label = "完成")
                    }
                },
            )
        },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        MochiListSection(header = "快速筛选") {
            FilterSwitch("heart", "仅显示喜爱歌曲", filter.favoritesOnly) {
                preferences.update(filter.copy(favoritesOnly = it))
            }
            FilterSwitch("eye-off", "隐藏删除曲", filter.hideDeleted) {
                preferences.update(filter.copy(hideDeleted = it))
            }
            FilterSwitch("circle-play", "仅显示可玩歌曲", filter.playableOnly) {
                preferences.update(filter.copy(playableOnly = it))
            }
        }
        MochiListSection(header = "难度", footer = "选择难度后，按该难度的定数范围筛选。") {
            FilterChoices(if (mai) maiDifficulties else chuniDifficulties, filter.difficulties, chartColors,
                gradients = difficultyGradients,
                label = { if (!mai) it.uppercase() else if (it == "remaster") "Re:Master" else it.replaceFirstChar(Char::uppercase) }
            ) { preferences.update(filter.copy(difficulties = it)) }
            LevelRange(filter, CatalogFilters.defaults(preferences.game).maxLevel, preferences::update)
        }
        if (catalog != null && catalog.filterCategories.isNotEmpty()) {
            MochiListSection(header = "分类") {
                FilterChoices(catalog.filterCategories, filter.categories) {
                    preferences.update(filter.copy(categories = it))
                }
            }
        }
        if (catalog != null && catalog.filterVersions.isNotEmpty()) {
            MochiListSection(header = "版本") {
                FilterChoices(catalog.filterVersions, filter.versions) {
                    preferences.update(filter.copy(versions = it))
                }
            }
        }
        if (mai) MochiListSection(header = "类型") {
            FilterChoices(chartTypes, filter.types, chartColors, label = { it.uppercase() }) {
                preferences.update(filter.copy(types = it))
            }
        }
    }
}

@Composable
private fun FilterSwitch(icon: String, title: String, checked: Boolean, change: (Boolean) -> Unit) {
    MochiListRow(title, onClick = { change(!checked) },
        leading = { Symbol(icon) }, trailing = { MochiSwitch(checked, onCheckedChange = null) })
}

@Composable
internal fun FilterChoices(
    options: List<String>, selected: Set<String>, accents: Map<String, Color> = emptyMap(),
    gradients: Map<String, Brush> = emptyMap(),
    label: (String) -> String = { it.ifBlank { "未分类" } }, change: (Set<String>) -> Unit,
) {
    val defaults = MochiChipDefaults.colors()
    MochiChipGroup(modifier = Modifier.fillMaxWidth(), wrap = true, contentPadding = PaddingValues(14.dp)) {
        options.forEach { key ->
            val active = key in selected
            val accent = accents[key]
            val gradient = gradients[key]
            MochiChip(
                label = label(key), selected = active,
                onClick = { change(if (active) selected - key else selected + key) },
                modifier = if (active && gradient != null) Modifier
                    .background(gradient, CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.72f), CircleShape)
                else Modifier,
                colors = when {
                    gradient != null -> defaults.copy(selectedContainer = Color.Transparent, selectedContent = Color.White)
                    accent != null -> defaults.copy(
                        container = accent.copy(alpha = 0.14f), selectedContainer = accent, selectedContent = Color.White,
                    )
                    else -> defaults
                },
            )
        }
    }
}

@Composable
internal fun LevelRange(filter: CatalogFilters, upper: Double, change: (CatalogFilters) -> Unit) {
    val enabled = filter.difficulties.any { it != "world's end" }
    val theme = MochiTheme.colorScheme
    val sliderColors = MochiSliderDefaults.colors(tick = Color.Transparent)
    val steps = ((upper - 1) * 10).toInt() - 1
    val range = 1f..upper.toFloat()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("定数区间", modifier = Modifier.weight(1f), style = MochiTheme.textStyles.footnote,
                color = theme.onSurfaceVariant)
            Text("${formatLevel(filter.minLevel)} – ${formatLevel(filter.maxLevel)}",
                color = if (enabled) theme.primary else theme.onSurfaceVariant,
                style = MochiTheme.textStyles.footnote.copy(fontFeatureSettings = "tnum"))
        }
        LevelSliderRow(
            label = "最低", value = filter.minLevel, enabled = enabled,
            valueRange = range, steps = steps, colors = sliderColors,
        ) { value ->
            val rounded = (value * 10).roundToInt() / 10.0
            change(filter.copy(minLevel = rounded, maxLevel = maxOf(filter.maxLevel, rounded)))
        }
        LevelSliderRow(
            label = "最高", value = filter.maxLevel, enabled = enabled,
            valueRange = range, steps = steps, colors = sliderColors,
        ) { value ->
            val rounded = (value * 10).roundToInt() / 10.0
            change(filter.copy(maxLevel = rounded, minLevel = minOf(filter.minLevel, rounded)))
        }
    }
}

@Composable
private fun LevelSliderRow(
    label: String, value: Double, enabled: Boolean,
    valueRange: ClosedFloatingPointRange<Float>, steps: Int, colors: MochiSliderColors,
    change: (Float) -> Unit,
) {
    val theme = MochiTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label,
            style = MochiTheme.textStyles.footnote,
            color = if (enabled) theme.onSurfaceVariant else theme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.width(28.dp),
        )
        MochiSlider(
            value = value.toFloat(),
            onValueChange = change,
            modifier = Modifier.weight(1f),
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            colors = colors,
        )
        Text(
            formatLevel(value),
            style = MochiTheme.textStyles.footnote.copy(fontFeatureSettings = "tnum", textAlign = TextAlign.End),
            color = if (enabled) theme.primary else theme.onSurfaceVariant,
            modifier = Modifier.width(34.dp),
        )
    }
}

private fun formatLevel(value: Double) = String.format(Locale.ROOT, "%.1f", value)
