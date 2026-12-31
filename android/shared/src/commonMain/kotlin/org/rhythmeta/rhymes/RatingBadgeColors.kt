package org.rhythmeta.rhymes

import kotlin.math.roundToInt

/** Colors and gradient direction for an avatar rating badge; colors are ARGB ints. */
data class RatingBadgeGradient(
    val colors: List<Int>,
    val vertical: Boolean,
)

/**
 * Rating colors shared by both clients.
 *
 * maimaid uses DX Rating plate colors and diagonal rainbow/holo gradients;
 * CHUNITHM uses its 0–17 player Rating tiers. On a light surface the old
 * badges dim every channel to 72% so the gradient stays readable.
 */
object RatingBadgeColors {
    // maimaid — from the old RatingBrush.kt plate palette.
    private val maiHolo = listOf(
        0xFFFF4FD8.toInt(), 0xFFFFD84F.toInt(), 0xFF6BFF8F.toInt(),
        0xFF4FD8FF.toInt(), 0xFFB44FFF.toInt(), 0xFFFF6FB5.toInt(),
    )
    private val maiRainbow = listOf(
        0xFFFF8A96.toInt(), 0xFFFFC470.toInt(), 0xFFFFF27E.toInt(),
        0xFF8FF09B.toInt(), 0xFF8FCFFF.toInt(), 0xFFBE97FF.toInt(),
        0xFFFF97D8.toInt(),
    )

    private data class MaiPlate(val light: Int, val mid: Int)

    private fun maiPlate(rating: Int): MaiPlate = when {
        rating >= 14_500 -> MaiPlate(0xFFF7EBB4.toInt(), 0xFFDCC25F.toInt()) // 白金
        rating >= 14_000 -> MaiPlate(0xFFFFE79B.toInt(), 0xFFE9A81A.toInt()) // 金
        rating >= 13_000 -> MaiPlate(0xFFBFE6F7.toInt(), 0xFF6FA8C9.toInt()) // 银
        rating >= 12_000 -> MaiPlate(0xFFF5B67F.toInt(), 0xFFC9612C.toInt()) // 铜
        rating >= 10_000 -> MaiPlate(0xFFD79BF7.toInt(), 0xFF9A34E0.toInt()) // 紫
        rating >= 7_000 -> MaiPlate(0xFFF98F8E.toInt(), 0xFFD93B41.toInt()) // 赤
        rating >= 4_000 -> MaiPlate(0xFFFBCB4A.toInt(), 0xFFE07C08.toInt()) // 橙
        rating >= 2_000 -> MaiPlate(0xFFA8F27C.toInt(), 0xFF52B92C.toInt()) // 绿
        rating >= 1_000 -> MaiPlate(0xFF8FE8F7.toInt(), 0xFF2FA6D8.toInt()) // 青
        else -> MaiPlate(0xFFE6FAFF.toInt(), 0xFF6FC0DC.toInt()) // 白
    }

    fun maimai(rating: Int, dimOnLightSurface: Boolean): RatingBadgeGradient {
        val colors = when {
            rating >= 16_000 -> maiHolo
            rating >= 15_000 -> maiRainbow
            else -> maiPlate(rating).let { listOf(it.light, it.mid) }
        }
        return RatingBadgeGradient(
            colors = if (dimOnLightSurface) colors.map(Int::dimForLightSurface) else colors,
            // 虹牌/虹彩牌用对角渐变，其余档位沿牌面竖向渐变。
            vertical = rating < 15_000,
        )
    }

    // play.cha row 6 runs from warm gold through pink and violet to cyan.
    // Extend both ends past the glyphs' cap height and baseline for small badges.
    private val deepRainbowDark = listOf(
        0xFFFFBC75.toInt(), 0xFFFFBC75.toInt(), 0xFFFF729F.toInt(), 0xFFFF69B1.toInt(),
        0xFFEC54F2.toInt(), 0xFFA580FF.toInt(), 0xFF38D6F4.toInt(), 0xFF24E1DF.toInt(), 0xFF24E1DF.toInt(),
    )
    private val deepRainbowLight = listOf(
        0xFFAC510B.toInt(), 0xFFAC510B.toInt(), 0xFFCD285B.toInt(), 0xFFC91A72.toInt(),
        0xFFAD16BF.toInt(), 0xFF702AC8.toInt(), 0xFF006CAB.toInt(), 0xFF007A80.toInt(), 0xFF007A80.toInt(),
    )

    private fun deepRainbow(darkTheme: Boolean) = RatingBadgeGradient(
        colors = if (darkTheme) deepRainbowDark else deepRainbowLight,
        vertical = true,
    )

    private val chuniRainbow = listOf(
        0xFFFF5E5E.toInt(), 0xFFFFBA5E.toInt(), 0xFFFFF75E.toInt(),
        0xFF5EFF5E.toInt(), 0xFF5EBAFF.toInt(), 0xFFBA5EFF.toInt(), 0xFFFF5EBA.toInt(),
    )
    private val chuniPlatinum = listOf(
        0xFFD3D3D3.toInt(), 0xFFFFFFFF.toInt(), 0xFFD3D3D3.toInt(),
    )
    private val chuniGold = listOf(0xFFFFD700.toInt(), 0xFFFFA500.toInt())

    fun chunithmTierColor(rating: Double, darkTheme: Boolean = true): Int = when {
        rating >= 17.0 -> 0xFFEC54F2.toInt()
        rating >= 16.0 -> 0xFFFF6100.toInt()
        rating >= 15.25 -> 0xFFE5E4E2.toInt()
        rating >= 14.50 -> 0xFFFFD700.toInt()
        rating >= 13.25 -> 0xFFC0C0C0.toInt()
        rating >= 12.00 -> 0xFFCD7F32.toInt()
        rating >= 10.00 -> 0xFFD084FF.toInt()
        rating >= 7.00 -> 0xFFFF5E5E.toInt()
        rating >= 4.00 -> 0xFFFF9500.toInt()
        else -> 0xFF46D246.toInt()
    }.let { if (darkTheme) it else it.dimForLightSurface() }

    // Re:Fresh uses vertical colour bands. Repeat the outer stops so the
    // gradient still covers the digits inside a line with generous leading.
    fun ongeki(rating: Double, darkTheme: Boolean): RatingBadgeGradient {
        val stops = when {
            rating >= 21 -> listOf(0xC98BFF, 0x688FFF, 0x51E3FF, 0x7EF5B5, 0xFFE783, 0xFF9367, 0xFF60AE)
            rating >= 20 -> listOf(0xFFDC65, 0xFFAC75, 0xFF98C7, 0xFFE6FF, 0xC38CFF, 0x77BAFF, 0x65ECE0)
            rating >= 19 -> listOf(0xFFDC65, 0xFFAA78, 0xFF91BF, 0xCB8BFF, 0x77BAFF, 0x65ECE0)
            rating >= 18 -> listOf(0xC5F7FF, 0xFFF9FC, 0xCFB1FF, 0x94E4FF)
            rating >= 17 -> listOf(0xFFF28A, 0xFFDD45, 0xF29814)
            rating >= 15 -> listOf(0xF5FCFF, 0xD3DCE9, 0x9098B0)
            rating >= 13 -> listOf(0xFFCA8E, 0xE68D50, 0xBA603A)
            rating >= 11 -> listOf(0xEBA1FF, 0xA159F2)
            rating >= 9 -> listOf(0xFF878A, 0xFF3749)
            rating >= 7 -> listOf(0xFFCB54, 0xFF821C)
            rating >= 4 -> listOf(0x9BEC67, 0x35C759)
            else -> listOf(0x7EEBFF, 0x29B6F6)
        }
        val colors = (listOf(stops.first()) + stops + stops.last()).map { it or 0xFF000000.toInt() }
        return RatingBadgeGradient(if (darkTheme) colors else colors.map(Int::dimForLightSurface), vertical = true)
    }

    fun chunithm(rating: Double, darkTheme: Boolean): RatingBadgeGradient {
        if (rating >= 17.0) return deepRainbow(darkTheme)
        val colors = when {
            rating >= 16.0 -> chuniRainbow
            rating >= 15.25 -> chuniPlatinum
            rating >= 14.50 -> chuniGold
            else -> chunithmTierColor(rating).let { listOf(it, it) }
        }
        return RatingBadgeGradient(
            colors = if (darkTheme) colors else colors.map(Int::dimForLightSurface),
            vertical = rating >= 14.50 && rating < 15.25,
        )
    }

    // B50 uses muted diagonal gradients below 17.00 on both platforms.
    fun chunithmPoster(rating: Double, darkTheme: Boolean): RatingBadgeGradient {
        if (rating >= 17.0) return deepRainbow(darkTheme)
        val colors = when {
            rating >= 16.0 -> listOf(0xD4808D, 0xC5A76B, 0x91AF70, 0x71AAA0, 0x7F9DB9, 0xAB8EAE)
            rating >= 15.25 -> listOf(0x9DAFBB, 0xDFE7EC, 0x8E9DAA)
            rating >= 14.5 -> listOf(0xB7944C, 0xD2B478, 0xAE8B41)
            else -> {
                val tone = when {
                    rating >= 13.25 -> 0xA8ADB2
                    rating >= 12.0 -> 0xB08356
                    rating >= 10.0 -> 0xA98AC4
                    rating >= 7.0 -> 0xC2837F
                    rating >= 4.0 -> 0xC69552
                    else -> 0x85A878
                }
                listOf(tone, tone)
            }
        }
        return RatingBadgeGradient(colors.map { it or 0xFF000000.toInt() }, vertical = false)
    }
}

private fun Int.dimForLightSurface(): Int {
    val alpha = (this ushr 24) and 0xFF
    fun channel(shift: Int): Int = (((this ushr shift) and 0xFF) * 0.72f).roundToInt().coerceIn(0, 255)
    return (alpha shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}
