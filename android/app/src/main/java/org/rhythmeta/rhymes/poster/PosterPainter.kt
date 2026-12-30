package org.rhythmeta.rhymes.poster

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import androidx.annotation.ColorInt
import androidx.core.graphics.withClip
import kotlin.math.max
import kotlin.math.min
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.rhythmeta.rhymes.*

private const val SORA_ASSET = "fonts/Sora.ttf"

internal enum class PosterStyle { MAI_BEST, MAI_CONSTANT, CHUNI }

internal abstract class PosterPainter(
    private val assets: AssetManager,
    dark: Boolean,
    private val style: PosterStyle = PosterStyle.CHUNI,
    isUtage: Boolean = false,
) {
    private val maiFont = if (style == PosterStyle.CHUNI) null else Typeface.createFromAsset(assets, SORA_ASSET)
    private val measurementColor get() = if (maiFont == null) Color.WHITE else palette.primary
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val typefaces = HashMap<Int, Typeface>()
    protected val palette = Palette(dark, isUtage)

    /**
     * Draws [value] and returns the width it occupied, including tracking.
     *
     * Canvas 2D's `letterSpacing` adds the tracking after every character (so it counts
     * toward `measureText`), which is what the right-aligned numbers below rely on.
     */
    protected fun drawText(
        canvas: Canvas,
        value: String,
        x: Float,
        baseline: Float,
        size: Float,
        @ColorInt color: Int,
        weight: Int = if (style == PosterStyle.MAI_CONSTANT) 500 else 400,
        align: Paint.Align = Paint.Align.LEFT,
        tracking: Float = 0f,
        maxWidth: Float? = null,
    ): Float {
        val text = if (maiFont != null) {
            applyText(size, color, weight)
            if (maxWidth != null && paint.measureText(value) > maxWidth) ellipsized(value, maxWidth) else value
        } else {
            if (value.isEmpty()) return 0f
            val clipped = if (maxWidth == null) value else truncateToWidth(value, maxWidth, size, weight, tracking)
            if (clipped.isEmpty()) return 0f
            applyText(size, color, weight)
            clipped
        }
        val width = measureApplied(text, tracking)
        val left = when (align) {
            Paint.Align.RIGHT -> x - width
            Paint.Align.CENTER -> x - width / 2f
            else -> x
        }
        drawWithTracking(canvas, text, left, baseline, tracking)
        return width
    }

    protected fun drawWithTracking(canvas: Canvas, text: String, left: Float, baseline: Float, tracking: Float) {
        if (tracking == 0f) {
            canvas.drawText(text, left, baseline, paint)
            return
        }
        val advances = if (maiFont == null) runAdvances(text) else null
        var cursor = left
        var index = 0
        while (index < text.length) {
            val next = if (style == PosterStyle.MAI_CONSTANT) {
                index + Character.charCount(text.codePointAt(index))
            } else index + 1
            canvas.drawText(text, index, next, cursor, baseline, paint)
            cursor += (advances?.get(index) ?: paint.measureText(text, index, next)) + tracking
            index = next
        }
    }

    // CHUNITHM includes the trailing advance. maimai tracks only between characters.
    protected fun measureApplied(text: String, tracking: Float): Float = when {
        tracking == 0f -> paint.measureText(text)
        maiFont != null -> paint.measureText(text) + tracking * (text.length - 1).coerceAtLeast(0)
        else -> runAdvances(text).sum() + tracking * text.length
    }

    protected fun ellipsized(value: String, maxWidth: Float): String {
        val ellipsisWidth = paint.measureText("…")
        if (maxWidth < ellipsisWidth) return ""
        var count = paint.breakText(value, true, maxWidth - ellipsisWidth, null)
        if (count > 0 && count < value.length && Character.isHighSurrogate(value[count - 1])) count--
        return value.take(count) + "…"
    }

    protected fun measure(value: String, size: Float, weight: Int = 400, tracking: Float = 0f): Float {
        if (value.isEmpty()) return 0f
        applyText(size, measurementColor, weight)
        return measureApplied(value, tracking)
    }

    private fun runAdvances(text: String): FloatArray {
        val advances = FloatArray(text.length)
        paint.getTextRunAdvances(text.toCharArray(), 0, text.length, 0, text.length, false, advances, 0)
        return advances
    }

    private fun truncateToWidth(text: String, maxWidth: Float, size: Float, weight: Int, tracking: Float): String {
        if (maxWidth <= 0f) return ""
        if (measure(text, size, weight, tracking) <= maxWidth) return text
        var low = 0
        var high = text.length
        while (low < high) {
            val middle = ceil((low + high) / 2.0).toInt()
            if (measure(text.take(middle) + "…", size, weight, tracking) <= maxWidth) low = middle else high = middle - 1
        }
        return text.take(low) + "…"
    }

    protected fun inkBounds(text: String, size: Float, weight: Int): Rect {
        applyText(size, measurementColor, weight)
        return Rect().also { paint.getTextBounds(text, 0, text.length, it) }
    }

    /** Glyph ink above the baseline, like Canvas 2D's `actualBoundingBoxAscent`. */
    protected fun inkAscent(text: String, size: Float, weight: Int): Float = -inkBounds(text, size, weight).top.toFloat()

    /** Glyph ink below the baseline, like Canvas 2D's `actualBoundingBoxDescent`. */
    protected fun inkDescent(text: String, size: Float, weight: Int): Float = inkBounds(text, size, weight).bottom.toFloat()

    /** Vertical centre of the glyph ink relative to the baseline. */
    protected fun inkMid(text: String, size: Float, weight: Int): Float {
        val bounds = inkBounds(text, size, weight)
        return (-bounds.top - bounds.bottom) / 2f
    }

    protected fun applyText(size: Float, color: Int, weight: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
        paint.textSize = size
        paint.textAlign = Paint.Align.LEFT
        paint.typeface = typefaceFor(weight)
    }

    /**
     * Sora carries the Latin and numeric rhythm; Japanese/Chinese titles have no glyphs in
     * it, so the typeface is explicitly paired with the system fallback chain, weighted the
     * same as the run so CJK labels keep their design weight.
     */
    private fun typefaceFor(weight: Int): Typeface = typefaces.getOrPut(weight) {
        if (maiFont != null) return@getOrPut Typeface.create(maiFont, weight, false)
        runCatching {
            val font = Font.Builder(assets, SORA_ASSET).setFontVariationSettings("'wght' $weight").build()
            Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
                .setStyle(FontStyle(weight.coerceIn(1, 1000), FontStyle.FONT_SLANT_UPRIGHT))
                .setSystemFallback("sans-serif")
                .build()
        }.getOrNull() ?: Typeface.create("sans-serif", if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }

    protected fun fillRoundRect(canvas: Canvas, rect: RectF, @ColorInt color: Int, radius: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    protected fun fillCircle(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
        canvas.drawCircle(x, y, radius, paint)
    }

    protected fun strokeLine(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int = palette.line, strokeWidth: Float = 1f) {
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.color = color
        paint.strokeWidth = strokeWidth
        canvas.drawLine(x1, y1, x2, y2, paint)
        paint.style = Paint.Style.FILL
    }

    protected class Palette(dark: Boolean, isUtage: Boolean) {
        val background = if (dark) 0xFF111316.toInt() else 0xFFF6F6F6.toInt()
        val header = if (dark) 0xFF181B20.toInt() else 0xFFF1F1F1.toInt()
        val headerGlow = if (dark) 0xFF252B33.toInt() else 0xFFE8E8E8.toInt()
        val card = if (dark) 0xFF1D2026.toInt() else 0xFFFFFFFF.toInt()
        val primary = if (dark) 0xFFEEF0F2.toInt() else 0xFF292929.toInt()
        val secondary = if (dark) 0xFF9A9FA9.toInt() else 0xFF898989.toInt()
        val subtle = if (dark) 0xFF5D646F.toInt() else 0xFFB6B6B6.toInt()
        val line = if (dark) 0xFF2C3139.toInt() else 0xFFE0E0E0.toInt()
        val accent = if (isUtage) color(if (dark) "#dba9bf" else "#ab6c87")
            else if (dark) 0xFFB0BBC6.toInt() else 0xFF777777.toInt()
        val ghost = accent
        val wash = if (dark) 0xFF242931.toInt() else 0xFFE9E9E9.toInt()
        val green = if (dark) 0xFF91B39F.toInt() else 0xFF75A18E.toInt()
        val utage = if (dark) 0xFFE295BA.toInt() else 0xFFBE658F.toInt()
        val sectionAccent = if (isUtage) utage else green
        val jacketOverlay = if (dark) 0xDB121214.toInt() else 0xD4222222.toInt()
        val rankOnJacket = 0xFFF3DDB0.toInt()
        val rankOnJacketSoft = 0xFFF3E8CF.toInt()
    }

    protected fun formatGrouped(value: Int): String = String.format(Locale.ROOT, "%,d", value)

    protected fun withAlpha(color: Int, alpha: Float): Int {
        val opacity = if (style == PosterStyle.MAI_BEST) (alpha * 255).toInt() else (alpha * 255).roundToInt()
        return Color.argb(opacity, Color.red(color), Color.green(color), Color.blue(color))
    }

    protected fun drawBestRings(canvas: Canvas, width: Float) =
        drawRings(canvas, width - 165f, 105f, listOf(259f to .25f, 298f to .16f, 344f to .1f))

    protected fun drawConstantRings(canvas: Canvas) =
        drawRings(canvas, 1288f, 80f, listOf(230f to .15f, 271f to .1f, 315f to .06f))

    private fun drawRings(canvas: Canvas, x: Float, y: Float, rings: List<Pair<Float, Float>>) {
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .8f
        for ((radius, alpha) in rings) {
            paint.color = withAlpha(palette.accent, alpha)
            canvas.drawCircle(x, y, radius, paint)
        }
        paint.style = Paint.Style.FILL
    }

    protected fun fillRoundRect(
        canvas: Canvas, x: Float, y: Float, width: Float, height: Float, color: Int, radius: Float = 0f,
    ) = fillRoundRect(canvas, RectF(x, y, x + width, y + height), color, radius)

    protected fun rect(canvas: Canvas, x: Float, y: Float, width: Float, height: Float, @ColorInt color: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
        canvas.drawRect(x, y, x + width, y + height, paint)
    }

    protected data class Bucket(val label: String, @ColorInt val color: Int, val count: Int)

    protected fun drawDistribution(canvas: Canvas, total: Int, title: String, x: Float, width: Float, buckets: List<Bucket>) {
        drawText(canvas, title, x, 188f, 9f, palette.secondary, 600, maxWidth = width)
        val track = RectF(x, 199f, x + width, 206f)
        fillRoundRect(canvas, track, palette.line, 3.5f)
        var offset = 0f
        canvas.withClip(Path().apply { addRoundRect(track, 3.5f, 3.5f, Path.Direction.CW) }) {
            buckets.forEach { bucket ->
                val part = if (total == 0) 0f else bucket.count.toFloat() / total * width
                if (part > 0f) {
                    rect(this, x + offset, 199f, part, 7f, bucket.color)
                    strokeLine(this, x + offset, 199f, x + offset, 206f, palette.header, .7f)
                }
                offset += part
            }
        }
        var cursor = x
        var baseline = 222f
        buckets.forEach { bucket ->
            val label = "${bucket.label} · ${bucket.count}"
            val advance = measure(label, 8f, 500) + 19f
            if (cursor > x && cursor + advance > x + width) {
                cursor = x
                baseline += 13f
            }
            fillCircle(canvas, cursor + 2f, baseline - 3f, 2.2f, bucket.color)
            drawText(canvas, label, cursor + 9f, baseline, 8f, palette.secondary, 500)
            cursor += advance
        }
    }

    protected fun drawRankBars(canvas: Canvas, buckets: List<Bucket>, total: Int, top: Float, height: Float) {
        val barY = top + 100f
        val barHeight = height - 112f
        val lineHeight = barHeight / max(1, buckets.size)
        val alignToSegments = buckets.all { it.count.toFloat() / max(1, total) * barHeight >= 10f }
        drawText(canvas, "RANK", 58f, top + 92f, 6.5f, palette.secondary, 600, tracking = 1f)
        val track = RectF(58f, barY, 64f, barY + barHeight)
        fillRoundRect(canvas, track, palette.line, 3f)
        var offset = 0f
        buckets.forEachIndexed { index, bucket ->
            val part = if (total == 0) 0f else bucket.count.toFloat() / total * barHeight
            canvas.withClip(Path().apply { addRoundRect(track, 3f, 3f, Path.Direction.CW) }) {
                rect(this, 58f, barY + offset, 6f, part, bucket.color)
                strokeLine(this, 58f, barY + offset, 64f, barY + offset, palette.background, .6f)
            }
            val fontSize = min(8f, lineHeight * .78f)
            val baseline = if (alignToSegments) {
                val labelAscent = inkAscent(bucket.label, fontSize, 500)
                val countAscent = inkAscent(bucket.count.toString(), fontSize, 650)
                barY + offset + max(labelAscent, countAscent)
            } else {
                barY + (index + .5f) * lineHeight + 2.7f
            }
            drawText(canvas, bucket.label, 74f, baseline, fontSize, palette.secondary, 500, maxWidth = 59f)
            drawText(canvas, bucket.count.toString(), 146f, baseline, fontSize, palette.primary, 650, Paint.Align.RIGHT)
            offset += part
        }
    }
}

internal fun color(value: String): Int = Color.parseColor(value)
internal fun posterDecimal(value: Double, decimals: Int): String = String.format(Locale.ROOT, "%.${decimals}f", value)

internal fun centerCropSource(width: Int, height: Int): Rect {
    val size = minOf(width, height)
    val left = (width - size) / 2
    val top = (height - size) / 2
    return Rect(left, top, left + size, top + size)
}

internal fun decodePosterCover(path: String, target: Float): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (
        bounds.outWidth / (sampleSize * 2) >= target &&
        bounds.outHeight / (sampleSize * 2) >= target
    ) sampleSize *= 2
    return BitmapFactory.decodeFile(
        path,
        BitmapFactory.Options().apply { inSampleSize = sampleSize }
    )
}
