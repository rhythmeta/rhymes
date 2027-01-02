package org.rhythmeta.rhymes.ui.chart

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.preview.chuni.ChartMotion
import org.rhythmeta.rhymes.preview.chuni.PreviewSettings
import org.rhythmeta.rhymes.preview.mai.ChartPreviewSettings
import org.rhythmeta.rhymes.preview.mai.JudgmentLineDesign
import org.rhythmeta.rhymes.preview.mai.MirrorMode
import org.rhythmeta.rhymes.ui.best.SettingsSliderRow
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.profile.OptionRow
import org.rhythmeta.rhymes.ui.song.Chevron
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private fun Double.quarterSpeed(): Double = (coerceIn(3.0, 9.0) * 4).roundToInt() / 4.0

internal class PreviewOptions(context: Context, game: Game) {
    val mai = game == Game.MAIMAI
    val ongeki = game == Game.ONGEKI
    private val settingsKey = if (ongeki) "ongeki" else "chuni"
    private val prefs = context.getSharedPreferences("preview", 0)
    var m by mutableStateOf(runCatching {
        Json.decodeFromString(ChartPreviewSettings.serializer(), prefs.getString("mai", null) ?: "{}")
    }.getOrDefault(ChartPreviewSettings()).let { it.copy(hiSpeed = it.hiSpeed.quarterSpeed()) })
    var c by mutableStateOf(prefs.getString(settingsKey, null)?.let { PreviewSettings.decode(it) } ?: PreviewSettings(judgePosition = if (ongeki) 2 else 0))
    var ongekiSpeed by mutableFloatStateOf(prefs.getFloat("ongekiSpeed", 10f).coerceIn(1f, 20f))
    var stealthField by mutableStateOf(ongeki && prefs.getBoolean("ongekiStealthField", false))
    var muted by mutableStateOf(false)
    val speed get() = if (mai) m.playbackSpeed.toFloat() else c.rate
    val keep get() = if (mai) m.alwaysKeepHiSpeed else c.keepSpeed
    val rhythm get() = if (mai) m.rhythmSpeed else c.rhythmSpeed.toDouble()
    val lock get() = if (mai) m.disableFullscreenGestures else c.disableFullscreenGestures
    fun save() {
        val edit = prefs.edit()
        if (mai) edit.putString("mai", Json.encodeToString(ChartPreviewSettings.serializer(), m))
        else edit.putString(settingsKey, c.encode())
        if (ongeki) {
            edit.putFloat("ongekiSpeed", ongekiSpeed)
            edit.putBoolean("ongekiStealthField", stealthField)
        }
        edit.apply()
    }
}

@Composable
private fun SettingsGroup(title: String, icon: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth()
            .clip(MochiRoundedRectangle(MochiListDefaults.SectionCorner))
            .background(MochiDefaults.groupedContainer()),
    ) {
        MochiListRow(title, leading = { Symbol(icon) }, onClick = { expanded = !expanded },
            trailing = { Chevron(expanded, MochiTheme.colorScheme.onSurfaceVariant) })
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), content = content)
        }
    }
}

@Composable
internal fun PreviewOptions.InlineSettings() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsGroup(appString(R.string.text_speed), "gauge") {
            if (mai) SettingsSliderRow(appString(R.string.text_hi_speed), m.hiSpeed.toFloat(), "%.2f".format(m.hiSpeed), 3f..9f, 23) {
                m = m.copy(hiSpeed = it.toDouble().quarterSpeed())
            } else if (ongeki) SettingsSliderRow(appString(R.string.text_hi_speed), ongekiSpeed, ongekiSpeed.toString(), 1f..20f, 75) {
                ongekiSpeed = (it * 4).roundToInt() / 4f
            } else SettingsSliderRow(appString(R.string.text_hi_speed), c.speedRow.toFloat(), ChartMotion.speedLabel(c.speedRow), 0f..61f, 60) {
                c = c.copy(speedRow = it.roundToInt())
            }
            Adjust(appString(R.string.text_playback_speed), speed, .1f..2f, if (mai) 100 else 20,
                suffix = if (mai) "x" else "×", snapPoint = 1f) { rate ->
                if (mai) m = m.copy(playbackSpeed = rate.toDouble()) else c = c.copy(rate = rate)
            }
            Adjust(appString(R.string.text_rhythm_lane_speed), rhythm.toFloat(), .5f..2f, suffix = if (mai) "x" else "×") {
                if (mai) m = m.copy(rhythmSpeed = it.toDouble()) else c = c.copy(rhythmSpeed = it)
            }
            if (mai) Adjust(appString(R.string.text_slide_delay), m.slideDelay.toFloat(), -1f..1f, 10, snapPoint = 0f, snapRadius = .08f) {
                m = m.copy(slideDelay = it.toDouble())
            }
            Toggle(appString(R.string.text_keep_chart_speed), keep) {
                if (mai) m = m.copy(alwaysKeepHiSpeed = it) else c = c.copy(keepSpeed = it)
            }
        }
        SettingsGroup(appString(R.string.text_display), "monitor") {
            if (mai) {
                OptionRow(appString(R.string.text_mirror), null, listOf(appString(R.string.text_none), appString(R.string.text_horizontal), appString(R.string.text_vertical), appString(R.string.text_rotate)), m.mirrorMode.ordinal) {
                    m = m.copy(mirrorMode = MirrorMode.entries[it])
                }
                OptionRow(appString(R.string.text_judgment_line), null, listOf(appString(R.string.text_hidden), appString(R.string.text_no_line), appString(R.string.text_simple), appString(R.string.text_sensor)), m.judgmentLineDesign.ordinal) {
                    m = m.copy(judgmentLineDesign = JudgmentLineDesign.entries[it])
                }
                MochiListSectionHeader(appString(R.string.text_effects))
                Toggle(appString(R.string.text_slide_arrow_rotation), m.slideRotation) { m = m.copy(slideRotation = it) }
                Toggle(appString(R.string.text_pink_slide_head), m.pinkSlideStart) { m = m.copy(pinkSlideStart = it) }
                Toggle(appString(R.string.text_highlight_ex), m.highlightExNotes) { m = m.copy(highlightExNotes = it) }
                Toggle(appString(R.string.text_normal_break_slide_color), m.normalColorBreakSlide) { m = m.copy(normalColorBreakSlide = it) }
                Toggle(appString(R.string.text_fireworks), m.showFireworks) { m = m.copy(showFireworks = it) }
                Toggle(appString(R.string.text_hit_effects), m.showHitEffect) { m = m.copy(showHitEffect = it) }
                MochiListSectionHeader(appString(R.string.text_in_canvas_counters))
                Toggle(appString(R.string.text_combo_counter), m.showNoteTotal) { m = m.copy(showNoteTotal = it) }
                Toggle(appString(R.string.text_break_counter), m.showBreakCount) { m = m.copy(showBreakCount = it) }
            } else {
                Toggle(appString(R.string.text_mirror_detail), c.mirror) { c = c.copy(mirror = it) }
                if (ongeki) Toggle(appString(R.string.text_stealth_field), stealthField) { stealthField = it }
                Toggle(appString(R.string.text_judgments), c.showJudge) { c = c.copy(showJudge = it) }
                Toggle(appString(R.string.text_hit_effects_detail), c.showHitEffects) { c = c.copy(showHitEffects = it) }
                OptionRow(appString(R.string.text_judgment_position), null, listOf(appString(R.string.text_low),appString(R.string.text_middle),appString(R.string.text_high),appString(R.string.text_top)), c.judgePosition) { c = c.copy(judgePosition = it) }
                if (!ongeki) OptionRow(appString(R.string.text_lane_dividers), null, listOf(appString(R.string.text_close),"2","4","8","16"), c.divider) { c = c.copy(divider = it) }
                if (!ongeki) SettingsSliderRow(appString(R.string.text_lane_cover_position), c.wall.toFloat(), c.wall.toString(), 1f..17f, 15) { c = c.copy(wall = it.roundToInt()) }
            }
        }
        SettingsGroup(appString(R.string.text_audio), "volume-2") {
            Adjust(appString(R.string.text_music_volume), if (mai) m.musicVolume else c.music) {
                if (mai) m = m.copy(musicVolume = it) else c = c.copy(music = it)
            }
            if (mai) {
                Adjust(appString(R.string.text_answer_volume), m.answerVolume) { m = m.copy(answerVolume = it) }
                Adjust(appString(R.string.text_judge_sfx_volume), m.judgeVolume) { m = m.copy(judgeVolume = it) }
                OffsetRow(appString(R.string.text_music_offset_ms), m.musicOffsetMs) { m = m.copy(musicOffsetMs = it) }
                OffsetRow(appString(R.string.text_sfx_offset_ms), m.sfxOffsetMs) { m = m.copy(sfxOffsetMs = it) }
            } else Adjust(appString(R.string.text_effect_volume), c.effects) { c = c.copy(effects = it) }
        }
        SettingsGroup(appString(R.string.text_miscellaneous), "sliders-horizontal") {
            Toggle(appString(R.string.text_disable_fullscreen_gestures), lock) {
                if (mai) m = m.copy(disableFullscreenGestures = it) else c = c.copy(disableFullscreenGestures = it)
            }
        }
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, update: (Boolean) -> Unit) {
    MochiListRow(label, onClick = { update(!value) }, trailing = { MochiSwitch(value, onCheckedChange = null) })
}

@Composable
private fun Adjust(label: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f,
                   scale: Int = 100, suffix: String = "", snapPoint: Float? = null, snapRadius: Float = .04f,
                   change: (Float) -> Unit) {
    val haptics = LocalHapticFeedback.current
    var snapped by remember(snapPoint) { mutableStateOf(value == snapPoint) }
    val display = when {
        range == 0f..1f -> "${(value * 100).roundToInt()}%"
        scale == 10 -> "%.1f".format(value)
        else -> "%.2f".format(value) + suffix
    }
    SettingsSliderRow(label, value, display, range, 0) { raw ->
        // Snap before rounding so the capture zone can extend beyond half a step.
        val target = snapPoint?.takeIf { abs(raw - it) <= snapRadius }
        if (target != null && !snapped) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        snapped = target != null
        change(target ?: (raw * scale).roundToInt().toFloat() / scale)
    }
}

@Composable
private fun OffsetRow(label: String, value: Int, update: (Int) -> Unit) {
    MochiListRow(label, trailing = {
        MochiStepper(value = value, onValueChange = update, range = -500..500, step = 10, showValue = true)
    })
}
