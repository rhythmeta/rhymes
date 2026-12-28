package org.rhythmeta.rhymes

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.runtime.*
import kotlinx.serialization.json.Json
import org.rhythmeta.rhymes.preview.chuni.ChartMotion
import org.rhythmeta.rhymes.preview.chuni.PreviewSettings
import org.rhythmeta.rhymes.preview.mai.ChartPreviewSettings
import org.rhythmeta.rhymes.preview.mai.JudgmentLineDesign
import org.rhythmeta.rhymes.preview.mai.MirrorMode
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import kotlin.math.roundToInt

private fun Double.quarterSpeed(): Double = (coerceIn(3.0, 9.0) * 4).roundToInt() / 4.0

internal class PreviewOptions(context: Context, val mai: Boolean) {
    private val prefs = context.getSharedPreferences("preview", 0)
    var m by mutableStateOf(runCatching {
        Json.decodeFromString(ChartPreviewSettings.serializer(), prefs.getString("mai", null) ?: "{}")
    }.getOrDefault(ChartPreviewSettings()).let { it.copy(hiSpeed = it.hiSpeed.quarterSpeed()) })
    var c by mutableStateOf(PreviewSettings.decode(prefs.getString("chuni", null)))
    var muted by mutableStateOf(false)
    val speed get() = if (mai) m.playbackSpeed.toFloat() else c.rate
    val keep get() = if (mai) m.alwaysKeepHiSpeed else c.keepSpeed
    val rhythm get() = if (mai) m.rhythmSpeed else c.rhythmSpeed.toDouble()
    val lock get() = if (mai) m.disableFullscreenGestures else c.disableFullscreenGestures
    fun save() {
        val edit = prefs.edit()
        if (mai) edit.putString("mai", Json.encodeToString(ChartPreviewSettings.serializer(), m))
        else edit.putString("chuni", c.encode())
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
        SettingsGroup("速度", "gauge") {
            if (mai) SettingsSliderRow("流速", m.hiSpeed.toFloat(), "%.2f".format(m.hiSpeed), 3f..9f, 23) {
                m = m.copy(hiSpeed = it.toDouble().quarterSpeed())
            } else SettingsSliderRow("流速", c.speedRow.toFloat(), ChartMotion.speedLabel(c.speedRow), 0f..61f, 60) {
                c = c.copy(speedRow = it.roundToInt())
            }
            Adjust("播放速度", speed, .1f..2f, if (mai) 100 else 20,
                suffix = if (mai) "x" else "×", snapPoint = 1f) { rate ->
                if (mai) m = m.copy(playbackSpeed = rate.toDouble()) else c = c.copy(rate = rate)
            }
            Adjust("节奏解析速度", rhythm.toFloat(), .5f..2f, suffix = if (mai) "x" else "×") {
                if (mai) m = m.copy(rhythmSpeed = it.toDouble()) else c = c.copy(rhythmSpeed = it)
            }
            if (mai) Adjust("星星延迟", m.slideDelay.toFloat(), -1f..1f, 10, snapPoint = 0f, snapRadius = .08f) {
                m = m.copy(slideDelay = it.toDouble())
            }
            Toggle("保持谱面流速", keep) {
                if (mai) m = m.copy(alwaysKeepHiSpeed = it) else c = c.copy(keepSpeed = it)
            }
        }
        SettingsGroup("显示", "monitor") {
            if (mai) {
                OptionRow("镜像", null, listOf("无", "左右", "上下", "旋转"), m.mirrorMode.ordinal) {
                    m = m.copy(mirrorMode = MirrorMode.entries[it])
                }
                OptionRow("判定线", null, listOf("隐藏", "无线", "简约", "感应区"), m.judgmentLineDesign.ordinal) {
                    m = m.copy(judgmentLineDesign = JudgmentLineDesign.entries[it])
                }
                MochiListSectionHeader("效果")
                Toggle("Slide 箭头旋转", m.slideRotation) { m = m.copy(slideRotation = it) }
                Toggle("粉色 Slide 头", m.pinkSlideStart) { m = m.copy(pinkSlideStart = it) }
                Toggle("高亮 EX", m.highlightExNotes) { m = m.copy(highlightExNotes = it) }
                Toggle("Break Slide 常规色", m.normalColorBreakSlide) { m = m.copy(normalColorBreakSlide = it) }
                Toggle("烟花", m.showFireworks) { m = m.copy(showFireworks = it) }
                Toggle("打击特效", m.showHitEffect) { m = m.copy(showHitEffect = it) }
                MochiListSectionHeader("画面内计数")
                Toggle("画面内连击数", m.showNoteTotal) { m = m.copy(showNoteTotal = it) }
                Toggle("画面内绝赞数", m.showBreakCount) { m = m.copy(showBreakCount = it) }
            } else {
                Toggle("谱面镜像", c.mirror) { c = c.copy(mirror = it) }
                Toggle("判定显示", c.showJudge) { c = c.copy(showJudge = it) }
                Toggle("打击特效显示", c.showHitEffects) { c = c.copy(showHitEffects = it) }
                OptionRow("判定显示位置", null, listOf("下","中","上","天"), c.judgePosition) { c = c.copy(judgePosition = it) }
                OptionRow("轨道分割线", null, listOf("关闭","2","4","8","16"), c.divider) { c = c.copy(divider = it) }
                SettingsSliderRow("挡板位置", c.wall.toFloat(), c.wall.toString(), 1f..17f, 15) { c = c.copy(wall = it.roundToInt()) }
            }
        }
        SettingsGroup("音频", "volume-2") {
            Adjust("音乐音量", if (mai) m.musicVolume else c.music) {
                if (mai) m = m.copy(musicVolume = it) else c = c.copy(music = it)
            }
            if (mai) {
                Adjust("正解音音量", m.answerVolume) { m = m.copy(answerVolume = it) }
                Adjust("打击音效音量", m.judgeVolume) { m = m.copy(judgeVolume = it) }
                OffsetRow("音乐偏移 (ms)", m.musicOffsetMs) { m = m.copy(musicOffsetMs = it) }
                OffsetRow("音效偏移 (ms)", m.sfxOffsetMs) { m = m.copy(sfxOffsetMs = it) }
            } else Adjust("音效音量", c.effects) { c = c.copy(effects = it) }
        }
        SettingsGroup("杂项", "sliders-horizontal") {
            Toggle("禁用全屏模式手势操作", lock) {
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
