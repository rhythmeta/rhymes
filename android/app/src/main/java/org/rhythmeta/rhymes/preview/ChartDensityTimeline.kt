package org.rhythmeta.rhymes.preview

import org.rhythmeta.rhymes.preview.ongeki.OngekiInput
import org.rhythmeta.rhymes.preview.ongeki.OngekiField
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.max
import org.rhythmeta.rhymes.preview.chuni.ChartDensityData as ChuniDensity
import org.rhythmeta.rhymes.preview.mai.ChartConstants
import org.rhythmeta.rhymes.preview.mai.ChartNote
import org.rhythmeta.rhymes.preview.mai.HoldStartNote
import org.rhythmeta.rhymes.preview.mai.SlideNote
import org.rhythmeta.rhymes.preview.mai.TapNote
import org.rhythmeta.rhymes.preview.mai.TouchHoldStartNote
import org.rhythmeta.rhymes.preview.mai.TouchNote
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/** Note-type colors used by the density timeline key and stacked bars. */
internal object DensityColors {
    // Matches the stage renderer so the key reads like the notes on the stage. Holds share the
    // tap fill there, so the key keeps them apart with yellow.
    val tap = Color(ChartConstants.Colors.TAP_PINK)
    val hold = Color(0xFFFFD700)
    val slide = Color(ChartConstants.Colors.SLIDE_CYAN)
    val touch = Color(ChartConstants.Colors.TOUCH_BLUE)
    val breakNote = Color(ChartConstants.Colors.BREAK_ORANGE)
}

internal object NoteColors {
    val tap = Color(0xFFFF3030)
    val hold = Color(0xFFFF8800)
    val slide = Color(0xFF2563EB)
    val air = Color(0xFF31D62B)
    val flick = Color(0xFF00C8E8)
}

// Keep the order of the stacked segments and the English legend identical.
internal enum class DensityStyle(
    val legend: List<Pair<Color, String>>,
    val darkGridAlpha: Float,
    val consumeDown: Boolean,
) {
    Mai(listOf(
        DensityColors.tap to "Tap",
        DensityColors.hold to "Hold",
        DensityColors.slide to "Slide",
        DensityColors.touch to "Touch",
        DensityColors.breakNote to "Break",
    ), darkGridAlpha = .25f, consumeDown = false),
    Ongeki(OngekiInput.entries.map { it.tint to it.label }, darkGridAlpha = .28f, consumeDown = true),
    Chuni(listOf(
        NoteColors.tap to "Tap",
        NoteColors.hold to "Hold",
        NoteColors.slide to "Slide",
        NoteColors.air to "Air",
        NoteColors.flick to "Flick",
    ), darkGridAlpha = .28f, consumeDown = true),
}

/**
 * Bar geometry for the density timeline, rebuilt only when the canvas width changes.
 *
 * Drawing hundreds of tiny rects every frame showed up in the frame time, so the static bars are
 * accumulated into one filled path per note type.
 */
private class DensityBarPaths(size: Int) {
    val paths = Array(size) { Path() }
    var width: Float = -1f
        private set

    fun rebuild(
        data: ChartDensityData,
        width: Float,
        barsBottom: Float,
        barsHeight: Float,
        minBarHeight: Float,
        minBarWidth: Float,
    ) {
        for (path in paths) path.rewind()
        this.width = width
        val duration = data.durationMs
        if (duration <= 0) return
        val bucketWidth = max(minBarWidth, (data.bucketMs / duration * width).toFloat())
        for ((i, bucket) in data.buckets.withIndex()) {
            val total = bucket.sum()
            if (total == 0) continue
            val left = (i * data.bucketMs / duration * width).toFloat()
            val barHeight = max(minBarHeight, total / data.maxCount.toFloat() * barsHeight)
            var y = barsBottom
            for ((index, count) in bucket.withIndex()) {
                if (count == 0) continue
                val segmentHeight = barHeight * count / total
                paths[index].addRect(left, y - segmentHeight, left + bucketWidth, y, Path.Direction.CW)
                y -= segmentHeight
            }
        }
    }
}

internal class ChartDensityData private constructor(
    val style: DensityStyle,
    val durationMs: Double,
    val bucketMs: Double,
    val buckets: Array<IntArray>,
) {
    val maxCount = (buckets.maxOfOrNull { it.sum() } ?: 0).coerceAtLeast(1)

    companion object {
        fun ongeki(field: OngekiField, duration: Double, mirror: Boolean = false): ChartDensityData {
            val width = ChuniDensity.BUCKET_MS
            val buckets = Array((duration / width).toInt() + 1) { IntArray(OngekiInput.entries.size) }
            for (key in field.keys) {
                val input = OngekiInput.of(key, mirror) ?: continue
                if (key.t >= 0 && key.t <= duration) buckets[(key.t / width).toInt()][input.ordinal]++
            }
            return ChartDensityData(DensityStyle.Ongeki, duration, width, buckets)
        }

        fun from(data: ChuniDensity) = ChartDensityData(
            DensityStyle.Chuni, data.durationMs, ChuniDensity.BUCKET_MS,
            Array(data.buckets.size) { i ->
                val bucket = data.buckets[i]
                intArrayOf(bucket.tap, bucket.hold, bucket.slide, bucket.air, bucket.flick)
            },
        )

        fun from(notes: List<ChartNote>, durationMs: Double): ChartDensityData {
            val bucketMs = 500.0
            if (durationMs <= 0) return ChartDensityData(DensityStyle.Mai, durationMs, bucketMs, emptyArray())
            val bucketCount = floor(durationMs / bucketMs).toInt() + 1
            val counts = Array(bucketCount) { IntArray(5) }
            for (note in notes) {
                if (note.timingMs !in 0.0..durationMs) continue
                val index = floor(note.timingMs / bucketMs).toInt()
                if (index !in 0 until bucketCount) continue
                when (note) {
                    is TapNote -> if (note.isBreak) counts[index][4]++ else counts[index][0]++
                    is HoldStartNote -> counts[index][1]++
                    is SlideNote -> counts[index][2]++
                    is TouchNote, is TouchHoldStartNote -> counts[index][3]++
                    else -> Unit
                }
            }
            return ChartDensityData(DensityStyle.Mai, durationMs, bucketMs, counts)
        }
    }
}

/**
 * Stacked note-density timeline with a seekable playhead, mirroring the reference app's
 * `ChartDensityTimeline`.
 */
@Composable
internal fun ChartDensityTimeline(
    data: ChartDensityData,
    positionMs: () -> Double,
    onScrubStart: (Double) -> Unit,
    onScrub: (Double) -> Unit,
    onScrubEnd: () -> Unit,
    onDarkBackground: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (data.buckets.isEmpty()) return
    val density = LocalDensity.current
    val primary = MochiTheme.colorScheme.primary
    val muted = if (onDarkBackground) Color.White else MochiTheme.colorScheme.onSurfaceVariant
    val border = if (onDarkBackground) Color.White.copy(alpha = data.style.darkGridAlpha) else MochiTheme.colorScheme.onSurface.copy(alpha = .12f)
    val labelTextSize = with(density) { 9.sp.toPx() }
    val badgeTextSize = with(density) { 10.sp.toPx() }
    val labelPaint = remember(labelTextSize, muted) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = labelTextSize
            color = muted.toArgb()
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }
    val badgePaint = remember(badgeTextSize) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = badgeTextSize
            color = Color.White.toArgb()
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    val dash = remember(density) {
        PathEffect.dashPathEffect(with(density) { floatArrayOf(2.dp.toPx(), 2.dp.toPx()) })
    }
    val barPaths = remember(data) { DensityBarPaths(data.style.legend.size) }
    val barPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .pointerInput(data, enabled) {
                if (!enabled || data.durationMs <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (data.style.consumeDown) down.consume()
                    fun seek(x: Float): Double =
                        (x / size.width.toFloat()).coerceIn(0f, 1f) * data.durationMs
                    onScrubStart(seek(down.position.x))
                    try {
                        drag(down.id) { change ->
                            onScrub(seek(change.position.x))
                            change.consume()
                        }
                    } finally {
                        onScrubEnd()
                    }
                }
            },
    ) {
        val width = size.width
        val height = size.height
        val barsTop = 14.dp.toPx()
        val barsHeight = 32.dp.toPx()
        val barsBottom = barsTop + barsHeight
        val markerTop = 12.dp.toPx()
        val markerIntervalMs = 30_000.0
        val duration = data.durationMs

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            // 30 s grid lines.
            var markerMs = markerIntervalMs
            while (markerMs < duration) {
                val x = (markerMs / duration * width).toFloat()
                drawLine(
                    color = border,
                    start = Offset(x, markerTop),
                    end = Offset(x, height),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash,
                )
                markerMs += markerIntervalMs
            }

            // Stacked bars follow the legend from bottom to top. The geometry is static for a
            // given width, so it lives in one path per type instead of hundreds of per-frame rect draws.
            if (barPaths.width != width) {
                barPaths.rebuild(
                    data = data,
                    width = width,
                    barsBottom = barsBottom,
                    barsHeight = barsHeight,
                    minBarHeight = 2.dp.toPx(),
                    minBarWidth = 1.dp.toPx(),
                )
            }
            for (index in data.style.legend.indices) {
                barPaint.color = data.style.legend[index].first.toArgb()
                native.drawPath(barPaths.paths[index], barPaint)
            }

            // Time labels, edge-clamped like the reference.
            var labelMs = 0.0
            while (labelMs <= duration) {
                val text = formatDensityTime(labelMs)
                val textWidth = labelPaint.measureText(text)
                val rawX = (labelMs / duration * width).toFloat()
                val x = when {
                    labelMs == 0.0 -> 0f
                    labelMs >= duration -> width - textWidth
                    else -> rawX - textWidth / 2f
                }
                native.drawText(text, x, 10.dp.toPx(), labelPaint)
                labelMs += markerIntervalMs
            }

            // Playhead + current-time badge.
            val playhead = positionMs().coerceIn(0.0, duration)
            val x = (playhead / duration * width).toFloat()
            drawLine(
                color = primary,
                start = Offset(x, markerTop),
                end = Offset(x, height),
                strokeWidth = 2.dp.toPx(),
            )
            val badgeText = formatDensityTime(playhead)
            val badgeWidth = badgePaint.measureText(badgeText) + 8.dp.toPx()
            val badgeHeight = 16.dp.toPx()
            val badgeLeft = (x - badgeWidth / 2f).coerceIn(0f, (width - badgeWidth).coerceAtLeast(0f))
            drawRoundRect(
                color = primary,
                topLeft = Offset(badgeLeft, 0f),
                size = Size(badgeWidth, badgeHeight),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            native.drawText(
                badgeText,
                badgeLeft + badgeWidth / 2f,
                badgeHeight / 2f - (badgePaint.descent() + badgePaint.ascent()) / 2f,
                badgePaint,
            )
        }
    }
}

@Composable
internal fun ChartDensityLegend(style: DensityStyle, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        style.legend.forEach { (color, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(color),
                )
                Text(
                    text = label,
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatDensityTime(timeMs: Double): String {
    val totalSeconds = (timeMs / 1000.0).toInt().coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

private fun Color.toArgb(): Int =
    android.graphics.Color.argb(
        (alpha * 255).toInt(),
        (red * 255).toInt(),
        (green * 255).toInt(),
        (blue * 255).toInt(),
    )
