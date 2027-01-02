package org.rhythmeta.rhymes.preview.ongeki

import kotlin.math.*

internal object Math { fun nextDown(value: Float) = value.nextDown() }
internal class Bitmap(val index: Int, val width: Int, val height: Int)
internal object Color { const val WHITE = -1; const val BLACK = -0x1000000 }
internal object Shader { enum class TileMode { CLAMP } }
internal object PorterDuff { enum class Mode { ADD } }
internal class PorterDuffXfermode(val mode: PorterDuff.Mode)
internal class LightingColorFilter(val tint: Int, val add: Int)
internal class LinearGradient(val x: Float, val y: Float, val endX: Float, val endY: Float,
                              val colors: IntArray, positions: FloatArray?, tile: Shader.TileMode) {
    constructor(x: Float, y: Float, endX: Float, endY: Float, first: Int, last: Int, tile: Shader.TileMode) :
        this(x, y, endX, endY, intArrayOf(first, last), null, tile)
}
internal class Paint(flags: Int) {
    companion object {
        const val ANTI_ALIAS_FLAG = 1
        const val FILTER_BITMAP_FLAG = 2
    }
    enum class Style { FILL, STROKE }
    var style = Style.FILL
    var strokeWidth = 1f
    var shader: LinearGradient? = null
    var xfermode: PorterDuffXfermode? = null
    var colorFilter: LightingColorFilter? = null
    var color = Color.BLACK
    var alpha: Int
        get() = color ushr 24
        set(value) { color = (value shl 24) or (color and 0xffffff) }
}
internal class Rect {
    var l = 0; var t = 0; var r = 0; var b = 0
    fun set(l: Int, t: Int, r: Int, b: Int) { this.l=l; this.t=t; this.r=r; this.b=b }
}
internal class RectF {
    var l = 0f; var t = 0f; var r = 0f; var b = 0f
    fun set(l: Float, t: Float, r: Float, b: Float) { this.l=l; this.t=t; this.r=r; this.b=b }
}
internal class Path {
    class Pt(val x: Float, val y: Float, val move: Boolean)
    val points = ArrayList<Pt>()
    fun rewind() = points.clear()
    fun moveTo(x: Float, y: Float) { points.add(Pt(x,y,true)) }
    fun lineTo(x: Float, y: Float) { points.add(Pt(x,y,false)) }
    fun close() = Unit // Filled contours are emitted as closed triangle fans.
}

// Homogeneous coordinates survive all the way to Metal's perspective interpolator.
internal class Matrix(
    var a: Float=1f, var b: Float=0f, var c: Float=0f,
    var d: Float=0f, var e: Float=1f, var f: Float=0f,
    var g: Float=0f, var h: Float=0f, var i: Float=1f
) {
    operator fun times(m: Matrix) = Matrix(
        a*m.a+b*m.d+c*m.g, a*m.b+b*m.e+c*m.h, a*m.c+b*m.f+c*m.i,
        d*m.a+e*m.d+f*m.g, d*m.b+e*m.e+f*m.h, d*m.c+e*m.f+f*m.i,
        g*m.a+h*m.d+i*m.g, g*m.b+h*m.e+i*m.h, g*m.c+h*m.f+i*m.i
    )

    // Both sources (texture bounds and the ribbon plane) are axis-aligned.
    fun setPolyToPoly(src: FloatArray, from: Int, dst: FloatArray, to: Int, count: Int): Boolean {
        val dx1 = dst[2]-dst[4]; val dy1 = dst[3]-dst[5]
        val dx2 = dst[6]-dst[4]; val dy2 = dst[7]-dst[5]
        val dx3 = dst[0]-dst[2]+dst[4]-dst[6]
        val dy3 = dst[1]-dst[3]+dst[5]-dst[7]
        val det = dx1*dy2-dx2*dy1
        if (det == 0f) return false
        val u = (dx3*dy2-dy3*dx2)/det
        val v = (dx1*dy3-dy1*dx3)/det
        val width = src[2]-src[0]
        val height = src[5]-src[1]
        a = (dst[2]*(1+u)-dst[0])/width
        b = (dst[6]*(1+v)-dst[0])/height
        d = (dst[3]*(1+u)-dst[1])/width
        e = (dst[7]*(1+v)-dst[1])/height
        g = u/width
        h = v/height
        c = dst[0]-a*src[0]-b*src[1]
        f = dst[1]-d*src[0]-e*src[1]
        i = 1f-g*src[0]-h*src[1]
        return true
    }
}
