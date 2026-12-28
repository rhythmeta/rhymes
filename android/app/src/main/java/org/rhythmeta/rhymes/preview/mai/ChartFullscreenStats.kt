package org.rhythmeta.rhymes.preview.mai

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.rhythmeta.rhymes.preview.mai.Chart
import org.rhythmeta.rhymes.preview.mai.ChartProgress
import org.rhythmeta.rhymes.preview.mai.PreparedChart
import androidx.compose.foundation.text.BasicText as Text
import androidx.compose.ui.text.TextStyle

@Composable
internal fun ChartFullscreenStats(
    chart: Chart,
    prepared: PreparedChart,
    noExLabel: String?,
    positionMs: () -> Double,
) {
    val noExTimes = prepared.breakNoExCompletionTimes
    val noExCount by remember(prepared, positionMs) {
        derivedStateOf { prepared.countCompleted(noExTimes, positionMs()) }
    }
    val progress = remember(chart) { ChartProgress(chart.notes) }
    val current by remember(progress, positionMs) { derivedStateOf { progress.at(positionMs()) } }
    val total = progress.total
    BoxWithConstraints(Modifier.fillMaxSize().displayCutoutPadding().padding(12.dp)) {
        val font = with(LocalDensity.current) { minOf(maxWidth / 50, maxHeight / 22, 18.dp).toSp() }
        Text(
            text = "FiNALE Rate\n${rate(current.finale(total), 2)}\n\nDELUXE Rate\n${rate(current.deluxe(total), 4)}",
            modifier = Modifier.align(Alignment.CenterStart),
            style = TextStyle(color = Color.White,
            fontSize = font,
            fontWeight = FontWeight.Bold,
            lineHeight = font * 1.3f),
        )
        val labels = remember(noExLabel) {
            buildAnnotatedString {
                withStyle(SpanStyle(color = DensityColors.tap)) { append("TAP\n") }
                withStyle(SpanStyle(color = DensityColors.hold)) { append("HOLD\n") }
                withStyle(SpanStyle(color = DensityColors.slide)) { append("SLIDE\n") }
                withStyle(SpanStyle(color = DensityColors.touch)) { append("TOUCH\n") }
                withStyle(SpanStyle(color = DensityColors.breakNote)) {
                    append("BREAK\n")
                    if (noExLabel != null) append("$noExLabel\n")
                }
                append("TOTAL")
            }
        }
        // Reserve enough space for four-digit counts so the labels stay put during playback.
        val panelWidth = minOf(maxWidth * .19f, 200.dp)
        val countFont = with(LocalDensity.current) { minOf(panelWidth / 11, maxHeight / 22).toSp() }
        Row(Modifier.align(Alignment.CenterEnd).width(panelWidth)) {
            Text(
                text = labels,
                modifier = Modifier.width(panelWidth * .4f),
                style = TextStyle(color = Color.White,
                fontSize = countFont,
                fontWeight = FontWeight.Bold,
                lineHeight = countFont * 1.3f),
            )
            Text(
                text = "${current.tap} / ${total.tap}\n${current.hold} / ${total.hold}\n" +
                    "${current.slide} / ${total.slide}\n${current.touch} / ${total.touch}\n" +
                    "${current.breaks} / ${total.breaks}\n" +
                    (if (noExLabel != null) "$noExCount / ${noExTimes.size}\n" else "") +
                    "${current.all} / ${total.all}",
                style = TextStyle(color = Color.White,
                fontSize = countFont,
                fontWeight = FontWeight.Bold,
                lineHeight = countFont * 1.3f),
            )
        }
    }
}

internal fun rate(value: Long, precision: Int): String {
    if (value == 0L) return "0%"
    val digits = value.toString().padStart(precision + 1, '0')
    return "${digits.dropLast(precision)}.${digits.takeLast(precision)}%"
}
