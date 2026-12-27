package org.rhythmeta.rhymes

import kotlin.math.abs
import kotlin.math.roundToInt

/** Opaque sRGB colors packed as 0xAARRGGBB for the native detail views. */
data class JacketPalette(val background: Int, val surface: Int, val selectedSurface: Int, val accent: Int)

/** The old clients sample a filtered thumbnail with a longest edge of 96 pixels. */
object JacketColors {
    /** Input is row-major, unpremultiplied sRGB ARGB with no row padding. */
    fun average(pixels: IntArray, width: Int, height: Int): Int {
        require(width > 0 && height > 0 && width.toLong() * height == pixels.size.toLong())
        val scale = minOf(1f, 96f / maxOf(width, height))
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceAtLeast(1)
        val sums = IntArray(4)
        for (y in 0 until h) {
            val sy = ((y + 0.5f) * height / h - 0.5f).coerceIn(0f, height - 1f)
            val top = sy.toInt()
            val bottom = minOf(top + 1, height - 1)
            val fy = sy - top
            for (x in 0 until w) {
                val sx = ((x + 0.5f) * width / w - 0.5f).coerceIn(0f, width - 1f)
                val left = sx.toInt()
                val right = minOf(left + 1, width - 1)
                val fx = sx - left
                for (channel in sums.indices) {
                    fun sample(row: Int): Float {
                        val a = pixels[row * width + left] ushr (channel * 8) and 255
                        val b = pixels[row * width + right] ushr (channel * 8) and 255
                        return a + (b - a) * fx
                    }
                    sums[channel] += (sample(top) * (1 - fy) + sample(bottom) * fy).roundToInt()
                }
            }
        }
        return sums.indices.fold(0) { color, i ->
            color or ((sums[i].toFloat() / (w * h)).roundToInt() shl (i * 8))
        }
    }

    fun palette(average: Int, dark: Boolean): JacketPalette {
        val r = (average ushr 16 and 255) / 255f
        val g = (average ushr 8 and 255) / 255f
        val b = (average and 255) / 255f
        val v = maxOf(r, g, b)
        val delta = v - minOf(r, g, b)
        val s = if (v == 0f) 0f else delta / v
        // Hue measured in sextants, shared by all four tones.
        val hue = when {
            delta == 0f -> 0f
            v == r -> ((g - b) / delta + 6f) % 6f
            v == g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        fun tone(saturation: Float, value: Float): Int {
            fun channel(offset: Float): Int {
                val k = (offset + hue) % 6f
                val weight = (2f - abs(k - 3f)).coerceIn(0f, 1f)
                return (255f * value * (1f - saturation * weight)).roundToInt()
            }
            return (255 shl 24) or (channel(0f) shl 16) or (channel(4f) shl 8) or channel(2f)
        }
        return JacketPalette(
            background = if (dark) tone((s * 0.75f).coerceIn(0.20f, 0.45f), (v * 0.35f).coerceIn(0.12f, 0.28f))
                else tone((s * 0.45f).coerceIn(0.08f, 0.30f), (0.88f + (v - 0.5f) * 0.08f).coerceIn(0.84f, 0.94f)),
            surface = if (dark) tone((s * 0.34f).coerceIn(0.08f, 0.22f), 0.20f)
                else tone((s * 0.16f).coerceIn(0.03f, 0.11f), 0.98f),
            selectedSurface = if (dark) tone((s * 0.48f).coerceIn(0.08f, 0.30f), 0.30f)
                else tone((s * 0.28f).coerceIn(0.03f, 0.18f), 0.94f),
            accent = tone((s * 0.85f).coerceIn(0.25f, 0.75f), if (dark) 0.82f else 0.62f),
        )
    }
}
