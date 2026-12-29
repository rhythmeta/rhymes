package org.rhythmeta.rhymes.ui.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.font.AppFonts
import org.rhythmeta.rhymes.core.font.CjkFont
import org.rhythmeta.rhymes.core.font.LocalAppFontRepository
import org.rhythmeta.rhymes.core.font.WesternFont
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.theme.ColorPreset
import org.rhythmeta.rhymes.ui.theme.ThemeSettings
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListSectionHeader
import ui.feice.mochi.list.MochiListSliderRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.picker.MochiColorWell
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiTopBarStyle
import ui.feice.mochi.theme.PaletteStyle

private val manualModes = listOf(ColorSchemeMode.System, ColorSchemeMode.Light, ColorSchemeMode.Dark)
private val wallpaperModes = listOf(ColorSchemeMode.MonetSystem, ColorSchemeMode.MonetLight, ColorSchemeMode.MonetDark)

private val topBarLabels get() = persistentListOf(appString(R.string.text_frosted_glass), appString(R.string.text_gradient_blur), appString(R.string.text_solid_fade), appString(R.string.text_translucent_fade))
private val topBarStyles = listOf(
    MochiTopBarStyle.Frosted, MochiTopBarStyle.GradientBlur,
    MochiTopBarStyle.SolidFade, MochiTopBarStyle.TranslucentFade,
)

@Composable
internal fun AppearancePage(
    back: () -> Unit,
    settings: ThemeSettings,
    onChange: ((ThemeSettings) -> ThemeSettings) -> Unit,
) {
    val wallpaperSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val followWallpaper = wallpaperSupported && settings.mode in wallpaperModes
    val modes = if (followWallpaper) wallpaperModes else manualModes
    val modeIndex = modes.indexOf(settings.mode).coerceAtLeast(0)
    val paletteStyles = remember {
        listOf(
            PaletteStyle.TonalSpot,
            PaletteStyle.Expressive,
            PaletteStyle.Vibrant,
            PaletteStyle.Content,
            PaletteStyle.Fidelity,
            PaletteStyle.Neutral,
        )
    }
    val paletteLabels = remember { paletteStyles.map(PaletteStyle::name) }
    val paletteIndex = paletteStyles.indexOf(settings.paletteStyle).coerceAtLeast(0)
    var draftScale by remember(settings.pageScale) { mutableFloatStateOf(settings.pageScale) }
    val predictiveBackSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    val fonts = settings.fonts
    val repository = LocalAppFontRepository.current
    val locale = LocalConfiguration.current.locales[0]
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf(fonts) }
    var showDownload by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf<Job?>(null) }
    var failed by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    val cached = remember(fonts, locale, repository.cacheRevision) { repository.isCached(fonts, locale) }

    fun choose(next: AppFonts) {
        if (repository.isCached(next, locale)) {
            onChange { it.copy(fonts = next) }
        } else {
            target = next
            failed = false
            progress = null
            showDownload = true
        }
    }

    MochiLazyLargeTitleScaffold(
        title = appString(R.string.text_theme),
        navigationIcon = { MochiBackButton(onClick = back) },
    ) {
        item { ThemeColorPalette() }
        item {
            MochiListSection(header = appString(R.string.text_theme)) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    MochiSegmentedControl(
                        selectedIndex = modeIndex,
                        onSelect = { index -> onChange { it.copy(mode = modes[index]) } },
                        items = persistentListOf(
                            appString(R.string.text_system),
                            appString(R.string.text_light),
                            appString(R.string.text_dark),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                ThemeDropdownRow(
                    appString(R.string.text_color_preset), "layers", ColorPreset.entries.map { it.label }, settings.preset.ordinal,
                ) { index -> onChange { it.copy(preset = ColorPreset.entries[index]) } }
                if (settings.preset == ColorPreset.CUSTOM) {
                    MochiListRow(
                        title = appString(R.string.text_match_wallpaper),
                        subtitle = if (wallpaperSupported) appString(R.string.text_use_wallpaper_colors_for_the_theme) else appString(R.string.text_requires_android_12_or_later),
                        leading = { MochiIonicon("image") },
                        enabled = wallpaperSupported,
                        trailing = {
                            MochiSwitch(
                                checked = followWallpaper,
                                enabled = wallpaperSupported,
                                onCheckedChange = { enabled ->
                                    val mode = if (enabled) wallpaperModes[modeIndex] else manualModes[modeIndex]
                                    onChange { it.copy(mode = mode) }
                                },
                            )
                        },
                    )
                    if (!followWallpaper) {
                        MochiListRow(
                            title = appString(R.string.text_accent_color),
                            subtitle = appString(R.string.text_generate_a_color_scheme_for_the_app),
                            leading = { MochiIonicon("color-palette") },
                            trailing = {
                                MochiColorWell(
                                    color = settings.accentColor,
                                    onColorChange = { color -> onChange { it.copy(accentColor = color) } },
                                    title = appString(R.string.text_accent_color),
                                    supportsAlpha = false,
                                )
                            },
                        )
                    }
                    ThemeDropdownRow(appString(R.string.text_color_style), "color-filter", paletteLabels, paletteIndex) { index ->
                        onChange { it.copy(paletteStyle = paletteStyles[index]) }
                    }
                }
            }
        }
        item {
            MochiListSection(header = appString(R.string.text_fonts)) {
                ThemeDropdownRow(appString(R.string.text_latin_font), "text", WesternFont.entries.map { it.label }, fonts.western.ordinal) {
                    choose(fonts.copy(western = WesternFont.entries[it]))
                }
                ThemeDropdownRow(appString(R.string.text_cjk_font), "language", CjkFont.entries.map { it.label }, fonts.cjk.ordinal) {
                    choose(fonts.copy(cjk = CjkFont.entries[it]))
                }
                if (!cached) {
                    MochiListRow(title = appString(R.string.text_download_font), onClick = { choose(fonts) })
                }
            }
        }
        item {
            MochiListSection(header = appString(R.string.text_materials)) {
                MochiListRow(
                    title = appString(R.string.text_liquid_glass),
                    leading = { MochiIonicon("water") },
                    trailing = {
                        MochiSwitch(
                            checked = settings.glass,
                            onCheckedChange = { enabled -> onChange { it.copy(glass = enabled) } },
                        )
                    },
                )
                ThemeDropdownRow(
                    appString(R.string.text_top_bar_style), "albums", topBarLabels, topBarStyles.indexOf(settings.topBarStyle),
                ) { index -> onChange { it.copy(topBarStyle = topBarStyles[index]) } }
            }
        }
        item {
            MochiListSection(header = appString(R.string.text_interaction_display)) {
                MochiListRow(
                    title = appString(R.string.text_predictive_back_gesture),
                    subtitle = if (predictiveBackSupported) appString(R.string.text_preview_the_previous_screen_when_going_back) else appString(R.string.text_requires_android_14_or_later),
                    leading = { MochiIonicon("arrow-back-circle") },
                    enabled = predictiveBackSupported,
                    trailing = {
                        MochiSwitch(
                            checked = settings.predictiveBack && predictiveBackSupported,
                            onCheckedChange = { enabled -> onChange { it.copy(predictiveBack = enabled) } },
                            enabled = predictiveBackSupported,
                        )
                    },
                )
                MochiListRow(
                    title = appString(R.string.text_display_size),
                    subtitle = appString(R.string.text_adjust_the_size_of_interface_elements),
                    value = "${(draftScale * 100).roundToInt()}%",
                    leading = { MochiIonicon("resize") },
                )
                MochiListSliderRow(
                    value = draftScale,
                    onValueChange = { draftScale = it },
                    onValueChangeFinished = { onChange { it.copy(pageScale = (draftScale * 100).roundToInt() / 100f) } },
                    valueRange = 0.8f..1.1f,
                    detents = listOf(0.8f, 0.9f, 1f, 1.1f),
                )
            }
        }
    }

    MochiDialog(
        visible = showDownload,
        onDismissRequest = { if (downloading == null) showDownload = false },
        dismissOnBack = downloading == null,
        title = appString(R.string.text_download_font),
        message = when {
            downloading != null -> progress?.let { appString(R.string.text_download_percent, (it * 100).roundToInt()) } ?: appString(R.string.text_downloading)
            failed -> appString(R.string.text_download_failed_check_your_connection_and_available)
            else -> appString(R.string.text_download_the_font_before_first_use_wi)
        },
        actions = persistentListOf(
            MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) {
                downloading?.cancel()
                downloading = null
                showDownload = false
            },
            MochiDialogAction(if (failed) appString(R.string.text_retry) else appString(R.string.text_download), enabled = downloading == null) {
                failed = false
                progress = null
                downloading = scope.launch {
                    try {
                        repository.download(target, locale) { progress = it }
                        onChange { it.copy(fonts = target) }
                        showDownload = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        if (downloading == coroutineContext[Job]) downloading = null
                    }
                }
            },
        ),
    ) {
        if (downloading != null) {
            val fraction = progress
            if (fraction == null) MochiProgressBar(modifier = Modifier.fillMaxWidth())
            else MochiProgressBar(fraction, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ThemeDropdownRow(
    title: String,
    icon: String,
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val items = remember(labels) { persistentListOf(*labels.map(::MochiItem).toTypedArray()) }
    MochiListRow(
        title = title,
        subtitle = labels[selected],
        leading = { MochiIonicon(icon) },
        trailing = {
            MochiDropdown(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                items = items,
                selectedIndex = selected,
                onItemClick = { index ->
                    expanded = false
                    onSelect(index)
                },
                buttonMinWidth = 120.dp,
                buttonContent = {
                    Text(labels[selected], maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    MochiIonicon(
                        "chevron-down",
                        tint = MochiTheme.colorScheme.primary, size = 16.dp,
                    )
                },
            )
        },
    )
}

private data class ThemeColorSwatch(
    val name: String,
    val token: String,
    val color: Color,
    val contentColor: Color,
)

@Composable
private fun ThemeColorPalette() {
    val colors = MochiTheme.colorScheme
    val swatches = listOf(
        ThemeColorSwatch(appString(R.string.text_primary), "primary", colors.primary, colors.onPrimary),
        ThemeColorSwatch(appString(R.string.text_primary_container), "primaryContainer", colors.primaryContainer, colors.onPrimaryContainer),
        ThemeColorSwatch(appString(R.string.text_secondary), "secondary", colors.secondary, colors.onSecondary),
        ThemeColorSwatch(appString(R.string.text_secondary_container), "secondaryContainer", colors.secondaryContainer, colors.onSecondaryContainer),
        ThemeColorSwatch(appString(R.string.text_tertiary), "tertiary", colors.tertiary, colors.onTertiary),
        ThemeColorSwatch(appString(R.string.text_tertiary_container), "tertiaryContainer", colors.tertiaryContainer, colors.onTertiaryContainer),
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        MochiListSectionHeader(appString(R.string.text_theme_color))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            swatches.chunked(2).forEachIndexed { rowIndex, row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    row.forEachIndexed { columnIndex, swatch ->
                        ThemeColorSwatchView(
                            swatch = swatch,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = themeColorSwatchShape(rowIndex, columnIndex),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeColorSwatchView(
    swatch: ThemeColorSwatch,
    modifier: Modifier = Modifier,
    shape: Shape,
) {
    Box(
        modifier = modifier
            .background(swatch.color, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = swatch.name,
                style = MochiTheme.textStyles.labelLarge,
                color = swatch.contentColor,
            )
            Text(
                text = swatch.token,
                style = MochiTheme.textStyles.bodySmall,
                color = swatch.contentColor.copy(alpha = 0.78f),
            )
        }
    }
}

private fun themeColorSwatchShape(row: Int, column: Int): Shape {
    val shape = MochiRoundedRectangle(MochiListDefaults.SectionCorner)
    val corners = shape as CornerBasedShape
    return corners.copy(
        topStart = if (row == 0 && column == 0) corners.topStart else ZeroCornerSize,
        topEnd = if (row == 0 && column == 1) corners.topEnd else ZeroCornerSize,
        bottomEnd = if (row == 2 && column == 1) corners.bottomEnd else ZeroCornerSize,
        bottomStart = if (row == 2 && column == 0) corners.bottomStart else ZeroCornerSize,
    )
}
