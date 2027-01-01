package org.rhythmeta.rhymes.preview.ongeki

import androidx.compose.ui.graphics.Color

/** Input heads only. Holds keep their button color and carry their own end time. */
internal enum class OngekiInput(val tint: Color, val label: String) {
    Red(Color(0xFFFF3045), "R"),
    Green(Color(0xFF19D95A), "G"),
    Blue(Color(0xFF249FFF), "B"),
    Left(Color(0xFF9945FF), "Side L"),
    Right(Color(0xFFFF35C9), "Side R"),
    Flick(Color(0xFFFFA621), "Flick");

    companion object {
        fun of(key: Key, mirror: Boolean): OngekiInput? = when (key.type) {
            "FLK", "CFK" -> Flick
            "TAP", "CTP", "HLD", "CHD" -> when (key.lane.color(mirror)) {
                "vio" -> Left
                "pur" -> Right
                "grn" -> Green
                "blu" -> Blue
                else -> Red
            }
            else -> null
        }
    }
}
