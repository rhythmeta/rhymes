package org.rhythmeta.rhymes.ui.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.font.AppFonts
import org.rhythmeta.rhymes.core.font.CjkFont
import org.rhythmeta.rhymes.core.font.WesternFont
import org.rhythmeta.rhymes.core.localization.appString
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.DefaultKeyColor
import ui.feice.mochi.theme.MochiTopBarStyle
import ui.feice.mochi.theme.PaletteStyle

internal enum class ColorPreset(private val resource: Int) {
    CUSTOM(R.string.text_custom), IOS(R.string.preset_ios), NOTHING(R.string.preset_nothing);

    val label: String get() = appString(resource)
}

internal data class ThemeSettings(
    val fonts: AppFonts = AppFonts(WesternFont.Default, CjkFont.Default),
    val preset: ColorPreset = ColorPreset.CUSTOM,
    val mode: ColorSchemeMode = ColorSchemeMode.System,
    val accentColor: Color = DefaultKeyColor,
    val paletteStyle: PaletteStyle = PaletteStyle.TonalSpot,
    val predictiveBack: Boolean = true,
    val pageScale: Float = 1f,
    val glass: Boolean = true,
    val topBarStyle: MochiTopBarStyle = MochiTopBarStyle.Frosted,
)

internal class ThemePreferences(context: Context) {
    private val preferences = context.getSharedPreferences("theme_preferences", Context.MODE_PRIVATE)

    fun load(): ThemeSettings = ThemeSettings(
        fonts = AppFonts(
            WesternFont.entries.firstOrNull { it.name == preferences.getString(KEY_WESTERN, null) } ?: WesternFont.Default,
            CjkFont.entries.firstOrNull { it.name == preferences.getString(KEY_CJK, null) } ?: CjkFont.Default,
        ),
        preset = ColorPreset.entries.firstOrNull { it.name == preferences.getString(KEY_PRESET, null) }
            ?: ColorPreset.CUSTOM,
        mode = runCatching {
            ColorSchemeMode.valueOf(preferences.getString(KEY_MODE, null) ?: ColorSchemeMode.System.name)
        }.getOrDefault(ColorSchemeMode.System),
        accentColor = Color(preferences.getInt(KEY_ACCENT, DefaultKeyColor.toArgb())),
        paletteStyle = runCatching {
            PaletteStyle.valueOf(preferences.getString(KEY_STYLE, null) ?: PaletteStyle.TonalSpot.name)
        }.getOrDefault(PaletteStyle.TonalSpot),
        predictiveBack = preferences.getBoolean(KEY_PREDICTIVE_BACK, true),
        pageScale = preferences.getInt(KEY_PAGE_SCALE, 100).div(100f).coerceIn(0.8f, 1.1f),
        glass = preferences.getBoolean(KEY_GLASS, true),
        topBarStyle = MochiTopBarStyle.entries.firstOrNull {
            it.name == preferences.getString(KEY_TOP_BAR, null)
        } ?: MochiTopBarStyle.Frosted,
    )

    fun backup(order: Map<Game, String>, spans: Map<Game, String>) = with(load()) {
        AndroidOptions(mode.name.startsWith("Monet"), fonts.western.name, fonts.cjk.name, preset.name,
            accentColor.toArgb(), paletteStyle.name, predictiveBack, (pageScale * 100).roundToInt(),
            glass, topBarStyle.name, order, spans)
    }

    fun restore(appearance: String, android: AndroidOptions?) {
        val monet = android?.monet ?: load().mode.name.startsWith("Monet")
        val mode = (if (monet) "Monet" else "") + appearance.replaceFirstChar { it.uppercase() }
        val editor = preferences.edit().putString(KEY_MODE, mode)
        if (android != null) with(android) {
            editor.putString(KEY_WESTERN, western).putString(KEY_CJK, cjk).putString(KEY_PRESET, preset)
                .putInt(KEY_ACCENT, accent).putString(KEY_STYLE, style).putBoolean(KEY_PREDICTIVE_BACK, predictiveBack)
                .putInt(KEY_PAGE_SCALE, scale.coerceIn(80, 110)).putBoolean(KEY_GLASS, glass).putString(KEY_TOP_BAR, topBar)
        }
        editor.apply()
    }

    fun save(settings: ThemeSettings) {
        preferences.edit()
            .putString(KEY_WESTERN, settings.fonts.western.name)
            .putString(KEY_CJK, settings.fonts.cjk.name)
            .putString(KEY_PRESET, settings.preset.name)
            .putString(KEY_MODE, settings.mode.name)
            .putInt(KEY_ACCENT, settings.accentColor.toArgb())
            .putString(KEY_STYLE, settings.paletteStyle.name)
            .putBoolean(KEY_PREDICTIVE_BACK, settings.predictiveBack)
            .putInt(KEY_PAGE_SCALE, (settings.pageScale.coerceIn(0.8f, 1.1f) * 100f).roundToInt())
            .putBoolean(KEY_GLASS, settings.glass)
            .putString(KEY_TOP_BAR, settings.topBarStyle.name)
            .apply()
    }

    private companion object {
        const val KEY_WESTERN = "western_font"
        const val KEY_CJK = "cjk_font"
        const val KEY_PRESET = "preset"
        const val KEY_MODE = "mode"
        const val KEY_ACCENT = "accent"
        const val KEY_STYLE = "style"
        const val KEY_PREDICTIVE_BACK = "predictive_back"
        const val KEY_PAGE_SCALE = "page_scale"
        const val KEY_GLASS = "glass"
        const val KEY_TOP_BAR = "top_bar"
    }
}
