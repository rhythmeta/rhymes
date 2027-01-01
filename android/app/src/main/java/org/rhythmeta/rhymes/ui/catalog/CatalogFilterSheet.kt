package org.rhythmeta.rhymes.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.localization.gameLabel
import org.rhythmeta.rhymes.ui.best.SettingsSliderRow
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.profile.OptionRow
import org.rhythmeta.rhymes.ui.song.RainbowFive
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

internal val FAVORITES_ONLY_LABEL get() = appString(R.string.text_favorites_only)
internal enum class SongScope(private val resource: Int) {
    CURRENT(R.string.song_scope_current),
    ANY(R.string.song_scope_any),
    ALL(R.string.song_scope_all);

    val label get() = appString(resource)
}

internal val CatalogFilters.songScope: SongScope
    get() = when {
        playableOnly -> SongScope.CURRENT
        hideDeleted -> SongScope.ANY
        else -> SongScope.ALL
    }

internal fun CatalogFilters.withScope(scope: SongScope) =
    copy(playableOnly = scope == SongScope.CURRENT, hideDeleted = scope == SongScope.ANY)

private val commonDifficulties = listOf("basic", "advanced", "expert", "master")
private val maiDifficulties = commonDifficulties + "remaster"
private val chuniDifficulties = commonDifficulties + listOf("ultima", "world's end")
private val chartTypes = listOf("dx", "std", "utage")
private val difficultyGradients = mapOf(
    "ultima" to chartBrush("ULT", chartColor(Game.CHUNITHM, "ULT", dark = false), dot = false),
    "world's end" to Brush.horizontalGradient(worldsEnd),
)
private val chartColors = ChartPalette.filterColors.mapValues { Color(it.value) }

@Composable
internal fun CatalogFilterSheet(
    catalog: InstalledCatalog?, game: Game, filter: CatalogFilters,
    update: (CatalogFilters) -> Unit, reset: () -> Unit, includeChartFilters: Boolean = true,
    queryTypes: List<String>? = null, scoreFilters: @Composable () -> Unit = {}, done: () -> Unit,
) {
    val mai = game == Game.MAIMAI
    val colors = MochiTheme.colorScheme
    MochiSheetScaffold(
        modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
        header = {
            MochiSheetHeader(
                title = appString(R.string.text_filter),
                navigationIcon = {
                    MochiBarIconButton(onClick = reset) {
                        Symbol("rotate-ccw", colors.onSurface, label = appString(R.string.text_reset_filters))
                    }
                },
                actions = {
                    MochiBarIconButton(onClick = done, colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled)) {
                        Symbol("check", colors.onPrimary, label = appString(R.string.text_done))
                    }
                },
            )
        },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        MochiListSection(header = appString(R.string.text_quick_filters)) {
            FilterSwitch("heart", FAVORITES_ONLY_LABEL, filter.favoritesOnly) {
                update(filter.copy(favoritesOnly = it))
            }
            if (game == Game.ONGEKI) FilterSwitch("circle-play", appString(R.string.show_unplayable), !filter.playableOnly) {
                update(filter.copy(playableOnly = !it, hideDeleted = false))
            } else OptionRow(
                appString(R.string.song_scope), "circle-play",
                SongScope.entries.map { it.label }, filter.songScope.ordinal,
            ) { update(filter.withScope(SongScope.entries[it])) }
        }
        if (includeChartFilters) MochiListSection(header = appString(R.string.text_difficulty_and_constant), footer = appString(R.string.text_select_a_difficulty_to_filter_by_its)) {
            val difficulties = when (game) {
                Game.MAIMAI -> maiDifficulties
                Game.CHUNITHM -> chuniDifficulties
                Game.ONGEKI -> commonDifficulties + "lunatic"
            }
            FilterChoices(difficulties, filter.difficulties, chartColors,
                gradients = difficultyGradients,
                label = { if (it == "remaster") "Re:MASTER" else it.uppercase() }
            ) { update(filter.copy(difficulties = it)) }
            LevelRange(filter, game, catalog, change = update)
        }
        if (catalog != null && catalog.filterCategories.isNotEmpty()) {
            MochiListSection(header = appString(R.string.best50_export_filter_category)) {
                FilterChoices(catalog.filterCategories, filter.categories) {
                    update(filter.copy(categories = it))
                }
            }
        }
        if (catalog != null && catalog.filterVersions.isNotEmpty()) {
            MochiListSection(header = appString(R.string.text_version)) {
                FilterChoices(catalog.filterVersions, filter.versions,
                    label = { catalog.versions.badge(game, it) }) {
                    update(filter.copy(versions = it))
                }
            }
        }
        if (queryTypes != null && queryTypes.size > 1) MochiListSection(header = if (mai) appString(R.string.best50_export_filter_type) else appString(R.string.text_chart_type)) {
            FilterChoices(queryTypes, filter.types, chartColors,
                label = { if (it == "we") "WORLD'S END" else it.uppercase() }) {
                update(filter.copy(types = it))
            }
        } else if (queryTypes == null && mai && includeChartFilters) MochiListSection(header = appString(R.string.best50_export_filter_type)) {
            FilterChoices(chartTypes, filter.types, chartColors, label = { it.uppercase() }) {
                update(filter.copy(types = it))
            }
        }
        scoreFilters()
    }
}

@Composable
internal fun FilterSwitch(icon: String, title: String, checked: Boolean, change: (Boolean) -> Unit) {
    MochiListRow(title, onClick = { change(!checked) },
        leading = { Symbol(icon) }, trailing = { MochiSwitch(checked, onCheckedChange = null) })
}

@Composable
internal fun FilterChoices(
    options: List<String>, selected: Set<String>, accents: Map<String, Color> = emptyMap(),
    gradients: Map<String, Brush> = emptyMap(),
    rainbowFiveKey: String? = null,
    label: (String) -> String = { it.ifBlank { appString(R.string.text_uncategorized) } }, change: (Set<String>) -> Unit,
) {
    val defaults = MochiChipDefaults.colors()
    MochiChipGroup(modifier = Modifier.fillMaxWidth(), wrap = true, contentPadding = PaddingValues(14.dp)) {
        options.forEach { key ->
            val active = key in selected
            val accent = accents[key]
            val gradient = gradients[key]
            val toggle = { change(if (active) selected - key else selected + key) }
            if (key == rainbowFiveKey && accent != null) {
                Box(contentAlignment = Alignment.Center) {
                    MochiChip(label = "5★", selected = active, onClick = toggle, showCheck = false,
                        colors = defaults.copy(container = accent.copy(alpha = 0.14f), selectedContainer = accent,
                            content = Color.Transparent, selectedContent = Color.Transparent))
                    RainbowFive(if (active) Color.White else defaults.content)
                }
                return@forEach
            }
            MochiChip(
                label = gameLabel(label(key)), selected = active,
                onClick = toggle,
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
internal fun LevelRange(saved: CatalogFilters, game: Game, catalog: InstalledCatalog?, change: (CatalogFilters) -> Unit) {
    val full = CatalogFilters.defaults(game).maxLevel
    val upper = if (game == Game.ONGEKI) catalog?.highestConstant?.takeIf { it > 1 } ?: return else full
    val filter = saved.copy(minLevel = minOf(saved.minLevel, upper), maxLevel = minOf(saved.maxLevel, upper))
    val enabled = filter.difficulties.any { it != "world's end" }
    val theme = MochiTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(appString(R.string.text_level_range), modifier = Modifier.weight(1f), style = MochiTheme.textStyles.footnote,
                color = theme.onSurfaceVariant)
            Text("${formatLevel(filter.minLevel)} – ${formatLevel(filter.maxLevel)}",
                color = if (enabled) theme.primary else theme.onSurfaceVariant,
                style = MochiTheme.textStyles.footnote.copy(fontFeatureSettings = "tnum"))
        }
        LevelSliders(filter, upper, enabled, { selected ->
            change(if (selected.maxLevel == upper) selected.copy(maxLevel = full) else selected)
        })
    }
}

@Composable
internal fun LevelSliders(
    filter: CatalogFilters, upper: Double, enabled: Boolean, change: (CatalogFilters) -> Unit,
    settingsLayout: Boolean = false,
) {
    val steps = ((upper - 1) * 10).roundToInt() - 1
    val range = 1f..upper.toFloat()
    @Composable
    fun slider(label: String, level: Double, modifier: Modifier, update: (Double) -> Unit) {
        val onChange: (Float) -> Unit = { update((it * 10).roundToInt() / 10.0) }
        if (settingsLayout) {
            SettingsSliderRow(label, level.toFloat(), formatLevel(level), range, steps, enabled, modifier, onChange)
        } else {
            LevelSliderRow(label, level, enabled, range, steps, MochiSliderDefaults.colors(tick = Color.Transparent), onChange)
        }
    }
    slider(appString(R.string.text_min), filter.minLevel, Modifier.padding(top = 6.dp)) {
        change(filter.copy(minLevel = it, maxLevel = maxOf(filter.maxLevel, it)))
    }
    slider(appString(R.string.text_max), filter.maxLevel, Modifier.padding(bottom = 6.dp)) {
        change(filter.copy(maxLevel = it, minLevel = minOf(filter.minLevel, it)))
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
            modifier = Modifier.widthIn(min = 32.dp),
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
