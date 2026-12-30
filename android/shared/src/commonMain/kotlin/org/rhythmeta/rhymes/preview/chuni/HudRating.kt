package org.rhythmeta.rhymes.preview.chuni

import kotlin.math.roundToInt

// play.cha atlas 5 has a 68px label followed by ten 24px digits and a narrower dot.
// Before bronze, color the neutral row while retaining its dark outline.
class HudRating(value: Double) {
    private val hundredths = if (value.isFinite()) (value.coerceIn(0.0, 99.99) * 100).roundToInt() else 0
    private val row = when {
        hundredths >= 1700 -> 6
        hundredths >= 1600 -> 5
        hundredths >= 1525 -> 0
        hundredths >= 1450 -> 1
        hundredths >= 1325 -> 2
        hundredths >= 1200 -> 3
        else -> 4
    }
    val tint = when {
        hundredths >= 1200 -> 0xFFFFFF
        hundredths >= 1000 -> 0xD084FF
        hundredths >= 700 -> 0xFF5E5E
        hundredths >= 400 -> 0xFF9500
        else -> 0x46D246
    }

    class Glyph(val left: Int, val top: Int, val width: Int, val x: Int, val y: Int)

    val glyphs = buildList {
        add(Glyph(480, row * 28, 68, 148, 144))
        val text = (hundredths / 100).toString() + "." + (hundredths % 100).toString().padStart(2, '0')
        var x = 215
        for (char in text) {
            if (char == '.') {
                add(Glyph(788, row * 28, 16, x, 141))
                x += 12
            } else {
                add(Glyph(548 + char.digitToInt() * 24, row * 28, 24, x, 141))
                x += 20
            }
        }
    }
}
