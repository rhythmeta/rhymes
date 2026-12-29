package org.rhythmeta.rhymes.core.ml.chuni

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import org.rhythmeta.rhymes.chuni.*

internal data class ScanOverlay(val imageWidth: Int, val imageHeight: Int, val previewRotationDegrees: Int,
    val observations: List<ScanObservation>)

@Composable
internal fun ScannerDebugOverlay(state: ScanOverlay, modifier: Modifier = Modifier) {
    val degrees = state.previewRotationDegrees
    // Draw labels and boxes together in the upright camera frame, then rotate once
    // into preview coordinates so the label stays above its box in either grip.
    val oriented = if (degrees == 0) modifier else modifier.layout { measurable, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val sideways = degrees == 90 || degrees == 270
        val layer = measurable.measure(if (sideways) Constraints.fixed(h, w) else Constraints.fixed(w, h))
        layout(w, h) {
            layer.placeWithLayer((w - layer.width) / 2, (h - layer.height) / 2) {
                rotationZ = degrees.toFloat()
            }
        }
    }
    Canvas(oriented) {
        if (state.imageWidth <= 0 || state.imageHeight <= 0) return@Canvas
        val scale = max(size.width / state.imageWidth, size.height / state.imageHeight)
        val width = state.imageWidth * scale
        val height = state.imageHeight * scale
        val offsetX = (size.width - width) / 2
        val offsetY = (size.height - height) / 2
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 11.sp.toPx()
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val fontMetrics = paint.fontMetrics
        val pad = 4.dp.toPx()
        // Qualify font bounds: the detection's `top` below is a screen coordinate.
        val labelHeight = fontMetrics.bottom - fontMetrics.top + pad * 2
        state.observations.forEach { region ->
            val box = region.box
            val left = offsetX + box.x * width
            val top = offsetY + box.y * height
            drawRect(Color(0xFFFFD60A), Offset(left, top), Size(box.width * width, box.height * height),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            val label = "${region.field} ${(region.confidence * 100).toInt()}%"
            val labelWidth = paint.measureText(label) + pad * 2
            val x = left.coerceIn(0f, (size.width - labelWidth).coerceAtLeast(0f))
            val y = (top - labelHeight).coerceIn(0f, (size.height - labelHeight).coerceAtLeast(0f))
            drawRect(Color(0xFFFFD60A), Offset(x, y), Size(labelWidth, labelHeight))
            drawContext.canvas.nativeCanvas.drawText(label, x + pad, y + pad - fontMetrics.top, paint)
        }
    }
}
