package org.rhythmeta.rhymes.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import ui.feice.mochi.basic.Text

private enum class Finish(val top: Int, val middle: Int, val bottom: Int) {
    Plain(0xDBDBDB, 0xF8F8F8, 0xC8C5C3),
    Copper(0xE9945B, 0xFFC38E, 0xDD7E42),
    Silver(0xE4F5FF, 0xFFFFFF, 0xDCF9FF),
    Gold(0xFFFFDF, 0xFFF857, 0xFFB92D),
    Platinum(0xFFF9AE, 0xFFFFFF, 0xFFF69B),
    Rainbow(0, 0, 0),
}

private fun finish(type: Int) = when (type) {
    1 -> Finish.Copper
    2 -> Finish.Silver
    3, 4, 15 -> Finish.Gold
    5, 6, 8, 13, 16 -> Finish.Platinum
    7, 14, 17 -> Finish.Rainbow
    else -> Finish.Plain
}

private fun opaque(rgb: Int) = rgb or 0xFF000000.toInt()

// CHUNITHM-NET uses a 400 × 42 strip with a 378-unit scrolling text window.
@Composable
internal fun ChuniTitleRibbon(label: String, rarity: String?, modifier: Modifier = Modifier) {
    val type = rarity?.toIntOrNull() ?: 0
    BoxWithConstraints(
        modifier.fillMaxWidth().aspectRatio(400f / 42f).drawWithCache {
            val ribbon = ChuniRibbonPaint(type)
            onDrawBehind { ribbon.draw(drawContext.canvas.nativeCanvas, size.width, size.height) }
        },
        contentAlignment = Alignment.Center,
    ) {
        val unit = maxWidth / 400
        val font = with(LocalDensity.current) { (unit * 16).toSp() }
        Text(label, modifier = Modifier.padding(horizontal = unit * 11).basicMarquee(),
            style = TextStyle(fontSize = font, fontWeight = FontWeight.Bold), color = Color.Black, maxLines = 1)
    }
}

// The preview atlas predates the separate EXPERT and MASTER frames.
internal fun chuniAjRibbon(type: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(608, 72, Bitmap.Config.ARGB_8888)
    ChuniRibbonPaint(type).draw(Canvas(bitmap), 608f, 72f)
    return bitmap
}

private class ChuniRibbonPaint(private val type: Int) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = RectF(8f, 7f, 392f, 35f)
    private val clip = Path().apply { addRoundRect(face, 4f, 4f, Path.Direction.CW) }
    private val rim = when (type) {
        4 -> 0xDA1A16
        6 -> 0xA225E9
        8 -> 0x45454E
        15 -> 0xECC23F
        16 -> 0xFFF6A7
        17 -> 0xED4188
        else -> 0xFFFFFF
    }
    private val finish = finish(type)
    private val gradient = if (finish == Finish.Rainbow) {
        LinearGradient(58f, 0f, 347f, 65f, intArrayOf(0x8EFFFF, 0xFFA5FD, 0xFF93B3, 0xFFFE56, 0x70F7B0)
            .map(::opaque).toIntArray(), null, Shader.TileMode.CLAMP)
    } else {
        val edge = when (finish) {
            Finish.Silver -> 0xACEAFF
            Finish.Gold -> 0xFFD22B
            Finish.Platinum -> 0xFFF3A2
            Finish.Copper -> 0xCB6935
            else -> 0xD6D4D3
        }
        LinearGradient(0f, 7f, 0f, 35f,
            intArrayOf(opaque(finish.top), opaque(finish.middle), opaque(edge), opaque(finish.bottom)),
            floatArrayOf(0f, .49f, .51f, 1f), Shader.TileMode.CLAMP)
    }

    fun draw(canvas: Canvas, width: Float, height: Float) = with(canvas) {
        val saved = save()
        scale(width / 400, height / 42)
        paint.color = 0x33000000
        drawRoundRect(3f, 3f, 397f, 40f, 7f, 7f, paint)
        paint.color = opaque(0xFFFFFF)
        drawRoundRect(4f, 4f, 396f, 38f, 6f, 6f, paint)
        paint.color = opaque(rim)
        drawRoundRect(6f, 5f, 394f, 37f, 5f, 5f, paint)
        clipPath(clip)
        paint.shader = gradient
        drawRect(face, paint)
        paint.shader = null
        paint.color = 0x29FFFFFF
        paint.strokeWidth = 1f
        for (x in 0..420 step 5) drawLine(x.toFloat(), 7f, x - 28f, 35f, paint)
        if (type != 0) {
            stripe(164f, 4f, 0x75FFFFFF, 27f)
            stripe(180f, 2f, 0x65FFFFFF, 27f)
            stripe(222f, 7f, 0x80FFFFFF, 27f)
        }
        when (type) {
            4, 6, 8 -> {
                val accent = when (type) { 4 -> 0xFFFF7750; 6 -> 0xFFC377FD; else -> 0xFFE92851 }
                ends(50f, accent)
                stripe(69f, 4f, accent)
                stripe(358f, 4f, accent)
            }
            9 -> ends(42f, 0xFF087ECC)
            10 -> {
                ends(60f, 0xFFFF99E8)
                stripe(75f, 14f, 0xFF66EDE8)
                stripe(350f, 14f, 0xFF66EDE8)
            }
            11 -> {
                ends(64f, 0xFFFF8854)
                stripe(47f, 15f, 0xFFFFEA40)
                stripe(62f, 15f, 0xFF98ED77)
                stripe(357f, 15f, 0xFFFFEA40)
                stripe(342f, 15f, 0xFF98ED77)
            }
            15, 16, 17 -> {
                ends(90f, 0xFFFF669D)
                stripe(101f, 7f, 0xFFFFADCB)
                stripe(325f, 7f, 0xFFFFADCB)
            }
        }
        paint.color = 0x56FFFFFF
        drawRect(8f, 7f, 392f, 21f, paint)
        restoreToCount(saved)
    }

    private fun Canvas.ends(width: Float, color: Long) {
        stripe(width / 2 + 10, width, color)
        stripe(418 - width / 2, width, color)
    }

    private fun Canvas.stripe(x: Float, width: Float, color: Long, slope: Float = -28f) {
        paint.color = color.toInt()
        paint.strokeWidth = width / 1.4142f
        drawLine(x - slope, -21f, x + 2 * slope, 63f, paint)
    }
}
