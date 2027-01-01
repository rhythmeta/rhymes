package org.rhythmeta.rhymes

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Relative tilt. A steady grip becomes the new neutral pose after a short pause. */
class CardTiltTracker {
    private var originX = 0f
    private var originY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var movedAt = Double.NaN

    var x = 0f
        private set
    var y = 0f
        private set

    private fun angleDelta(a: Float, b: Float): Float {
        val d = a - b
        return if (kotlin.math.abs(d) > PI) atan2(sin(d), cos(d)) else d
    }

    fun reset() {
        movedAt = Double.NaN
        x = 0f
        y = 0f
    }

    fun update(horizontal: Float, pitch: Float, seconds: Double) {
        val dx = horizontal - lastX
        val dy = angleDelta(pitch, lastY)
        if (movedAt.isNaN() || dx * dx + dy * dy > 0.000225f) {
            if (movedAt.isNaN()) {
                originX = horizontal
                originY = pitch
            }
            lastX = horizontal
            lastY = pitch
            movedAt = seconds
        }
        if (seconds - movedAt >= 0.25) {
            originX = lastX
            originY = lastY
            x = 0f
            y = 0f
        } else {
            x = ((lastX - originX) * 3.2f).coerceIn(-.94f, .94f)
            y = (angleDelta(lastY, originY) * 3.2f).coerceIn(-.94f, .94f)
        }
    }
}
