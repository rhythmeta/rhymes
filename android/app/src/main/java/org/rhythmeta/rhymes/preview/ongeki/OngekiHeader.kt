package org.rhythmeta.rhymes.preview.ongeki

import android.graphics.*
import org.rhythmeta.rhymes.PreviewData
import java.util.Locale
import kotlin.math.roundToInt

/** Foreground of ANM_CMN_UserData_01 and ANM_PLY_PlayMusic_00, in the 1080-wide plate space. */
internal class OngekiHeader(private val data: PreviewData.Ongeki, private val art: OngekiArt) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val black = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val shine = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        alpha = 150
    }
    private val src = Rect()
    private val dst = RectF()
    private val difficulty = art["hud_" + data.sheet.difficulty.lowercase()] ?: art["hud_lunatic"]

    private fun Canvas.sprite(image: Bitmap?, x: Float, y: Float, w: Float, h: Float, brush: Paint = paint) {
        if (image == null) return
        dst.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
        drawBitmap(image, null, dst, brush)
    }

    private fun Canvas.label(value: String, x: Float, y: Float, width: Float, size: Float,
                             color: Int = Color.BLACK, centered: Boolean = true) {
        text.color = color
        text.textSize = size
        text.textAlign = if (centered) Paint.Align.CENTER else Paint.Align.LEFT
        text.textScaleX = 1f
        text.textScaleX = minOf(1f, width / text.measureText(value).coerceAtLeast(1f))
        drawText(value, x, y - (text.ascent() + text.descent()) / 2, text)
    }

    // MU3Text.HorizontalOverflowEx.Scroll on TXT_music_name and TXT_artist_name.
    private class SongLine(private val value: String, y: Float, size: Float, color: Int) {
        private val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color
            textSize = size
        }
        private val baseline = y - (brush.ascent() + brush.descent()) / 2
        private val width = brush.measureText(value)
        val scrolls = width > 180f
        private val period = width + 3 * size

        fun draw(c: Canvas, elapsedSeconds: Float) {
            val offset = if (scrolls) (elapsedSeconds - 1f).coerceAtLeast(0f) * 30f % period else 0f
            c.drawText(value, 899.4f - offset, baseline, brush)
            if (scrolls && period - offset < 180f) {
                c.drawText(value, 899.4f + period - offset, baseline, brush)
            }
        }
    }

    private val song = SongLine(data.chart.title, 98.2f, 18f, Color.WHITE)
    private val artist = SongLine(data.chart.artist, 116.9f, 11f, 0xff969696.toInt())
    val scrolls = song.scrolls || artist.scrolls

    fun drawSongText(c: Canvas, elapsedSeconds: Float) {
        c.save()
        c.clipRect(899.4f, 85f, 1079.4f, 125f)
        song.draw(c, elapsedSeconds)
        artist.draw(c, elapsedSeconds)
        c.restore()
    }

    // MU3UICounter uses a 4x4 atlas with punctuation following the ten digits.
    private fun Canvas.digit(atlas: Bitmap, index: Int, x: Float, y: Float, scale: Float, brush: Paint) {
        val w = atlas.width / 4f
        val h = atlas.height / 4f
        val left = index % 4 * w
        val top = index / 4 * h
        src.set(left.roundToInt(), top.roundToInt(), (left + w).roundToInt(), (top + h).roundToInt())
        val dx = w * scale / 2
        val dy = h * scale / 2
        dst.set(x - dx, y - dy, x + dx, y + dy)
        drawBitmap(atlas, src, dst, brush)
    }

    fun draw(c: Canvas, name: String, title: String, rarity: String?, avatar: Bitmap?,
             battlePoint: Int, cover: Bitmap?, speed: Float, mirror: Boolean) = with(c) {
        sprite(art["hud_frame"], 164.2f, 82.6f, 122.4f, 122.4f)
        val icon = avatar ?: art["hud_avatar"]
        if (icon != null) {
            val side = minOf(icon.width, icon.height)
            val left = (icon.width - side) / 2
            val top = (icon.height - side) / 2
            src.set(left, top, left + side, top + side)
            dst.set(110.056f, 28.456f, 218.344f, 136.744f)
            drawBitmap(icon, src, dst, paint)
        }
        val ribbon = rarity?.let { art["hud_title_" + it.lowercase()] } ?: art["hud_title_normal"]
        sprite(ribbon, 377.2f, 46.7f, 327.128f, 49.44f)
        label(title.ifBlank { "ONGEKI" }, 376.4f, 46.7f, 311f, 13.2f)
        // Profiles don't store the arcade level or reincarnation count.
        sprite(art["hud_level"], 259.2f, 90.4f, 89.6f, 48.72f)
        sprite(art["hud_name"], 416.2f, 88.53f, 240.35f, 41.8f)
        label(name, 416.2f, 90.4f, 234f, 28.6f)
        sprite(art["hud_ribbon"], 55.3f, 165f, 130f, 333f)
        sprite(art["hud_soka"], 55.3f, 106f, 85f, 50f)
        val bp = requireNotNull(art["hud_bp"])
        battlePoint.toString().forEachIndexed { i, ch ->
            digit(bp, ch - '0', 31.5f + i * 10.5f + (if (i >= 2) 6f else 0f), 149.5f, .7f, black)
        }
        digit(bp, 13, 50.25f, 149.5f, .7f, black)

        sprite(difficulty, 925.1f, 81f, 310f, 162f)
        sprite(cover, 841.6f, 95.2f, 99.33f, 99.33f)
        val level = data.sheet.levelLabel.orEmpty()
        val plus = level.endsWith('+')
        val digits = level.removeSuffix("+")
        if (digits.length in 1..2 && digits.all { it in '0'..'9' }) {
            val atlas = requireNotNull(art["hud_music_level"])
            val start = 919.9f - (digits.length - 1) * 7f - (if (plus) 4f else 0f)
            digits.forEachIndexed { i, ch -> digit(atlas, ch - '0', start + 14f * i, 71.7f, .5f, black) }
            if (plus) sprite(art["hud_plus"], 933.9f, 63.5f, 20f, 20f)
        } else {
            label(level.ifBlank { "–" }, 919.9f, 71.7f, 46f, 21f)
        }
        val speedText = if (speed == 20f) "SONIC" else String.format(Locale.ROOT, "%.2f", speed)
        label(speedText, 947.7f, 137.1f, 40f, 12f, 0xfff0f0f0.toInt(), false)
        sprite(art[if (mirror) "hud_mirror_on" else "hud_mirror_off"], 1044.6f, 137.1f, 25f, 12f)
    }

    // RatingColorTableRecord: 19 and 20 share the first rainbow atlas. From
    // 20 onward the game applies UI_ANM_NUM_Rating_Rainbow to the digits only.
    private val ratingBands = intArrayOf(0, 4, 7, 9, 11, 13, 15, 17, 18, 19, 21, 22)

    fun drawRating(c: Canvas, rating: Double, positionMs: Double) = with(c) {
        val value = (rating * 1000).roundToInt().coerceIn(0, 99_999)
        val band = ratingBands.indexOfLast { value >= it * 1000 }
        val atlas = requireNotNull(art["hud_rating_$band"])
        sprite(art["hud_rating_label_$band"], 258.6f, 129.1f, 80f, 22f)
        val phase = (positionMs % 3000.0).toFloat() / 2000f
        val highlight = value >= 20_000 && phase in 0f..1f
        if (highlight) saveLayer(306f, 106f, 430f, 146f, null)
        if (value >= 10_000) digit(atlas, value / 10_000, 324.6f, 125.4f, 1f, paint)
        digit(atlas, value / 1000 % 10, if (value >= 10_000) 349.6f else 324.6f, 125.4f, 1f, paint)
        val dot = if (value >= 10_000) 366.6f else 341.6f
        digit(atlas, 12, dot, 129.05f, .8f, paint)
        digit(atlas, value / 100 % 10, dot + 13f, 129.05f, .8f, paint)
        digit(atlas, value / 10 % 10, dot + 30.54f, 129.05f, .8f, paint)
        digit(atlas, value % 10, dot + 48.08f, 129.05f, .8f, paint)
        if (highlight) {
            sprite(art["hud_shine"], 263f + phase * 205f, 126f, 152f, 152f, shine)
            restore()
        }
    }
}
