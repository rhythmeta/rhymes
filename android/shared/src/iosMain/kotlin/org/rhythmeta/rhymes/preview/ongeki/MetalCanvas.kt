package org.rhythmeta.rhymes.preview.ongeki

import kotlin.math.*

/**
 * Android's playfield uses a small subset of Canvas. Keep its painter's order,
 * combining only consecutive triangles with identical texture, clip and blend.
 * Vertex layout and batch layout are consumed by OngekiMetalRenderer.
 */
internal class Canvas {
    private class State(val matrix: Matrix, val top: Float, val bottom: Float)
    private var matrix = Matrix()
    private var top = 0f
    private var bottom = 0f
    private val stack = ArrayList<State>()
    var vertices = FloatArray(65536)
    var batches = IntArray(4096)
    var used = 0
    var batchSize = 0
    private var color = 0
    private var gradient: LinearGradient? = null
    private val clear = Paint(0)

    fun reset() {
        used = 0
        batchSize = 0
    }

    fun save() { stack.add(State(matrix,top,bottom)) }
    fun restore() {
        val saved = stack.removeLast()
        matrix = saved.matrix
        top = saved.top
        bottom = saved.bottom
    }
    fun concat(transform: Matrix) { matrix = matrix * transform }
    fun translate(x: Float, y: Float) = concat(Matrix(c=x, f=y))
    fun scale(x: Float, y: Float, px: Float=0f, py: Float=0f) =
        concat(Matrix(a=x, e=y, c=px*(1-x), f=py*(1-y)))
    fun rotate(degrees: Float, px: Float=0f, py: Float=0f) {
        val radians = degrees * (PI / 180).toFloat()
        val u = cos(radians)
        val v = sin(radians)
        concat(Matrix(u,-v,px*(1-u)+py*v, v,u,py*(1-u)-px*v))
    }

    // The playfield and projectile clips span the entire width, also when mirrored.
    fun clipRect(left: Float, y: Float, right: Float, end: Float) {
        top = y
        bottom = end
    }

    private fun begin(p: Paint, count: Int, texture: Int = 0) {
        val mode = if (p.xfermode != null) 1 else 0
        gradient = p.shader
        color = if (texture == 0 && gradient == null) p.color
            else (p.alpha shl 24) or ((p.colorFilter?.tint ?: Color.WHITE) and 0xffffff)
        if (used + count*6 > vertices.size) vertices = vertices.copyOf(max(vertices.size*2,used+count*6))
        val last = batchSize - 10
        if (last >= 0 && gradient == null && batches[last+5] == 0 && batches[last+1] == texture &&
            batches[last+2] == mode && batches[last+3] == top.toInt() && batches[last+4] == bottom.toInt()) {
            batches[last] += count
            return
        }
        if (batchSize+10 > batches.size) batches = batches.copyOf(batches.size*2)
        val stops = gradient?.colors
        batches[batchSize++] = count
        batches[batchSize++] = texture
        batches[batchSize++] = mode
        batches[batchSize++] = top.toInt()
        batches[batchSize++] = bottom.toInt()
        batches[batchSize++] = stops?.size ?: 0
        for (i in 0..3) batches[batchSize++] = stops?.getOrNull(i) ?: 0
    }

    private fun vertex(x: Float, y: Float, u: Float=0f, v: Float=0f) {
        val m = matrix
        val g = gradient
        val data = vertices
        data[used++] = m.a*x + m.b*y + m.c
        data[used++] = m.d*x + m.e*y + m.f
        data[used++] = m.g*x + m.h*y + m.i
        data[used++] = when {
            g == null -> u
            g.x != g.endX -> (x-g.x)/(g.endX-g.x)
            else -> (y-g.y)/(g.endY-g.y)
        }
        data[used++] = v
        data[used++] = Float.fromBits(color)
    }

    private fun quad(l: Float, t: Float, r: Float, b: Float,
                     u: Float=0f, v: Float=0f, s: Float=1f, w: Float=1f) {
        vertex(l,t,u,v); vertex(r,t,s,v); vertex(l,b,u,w)
        vertex(l,b,u,w); vertex(r,t,s,v); vertex(r,b,s,w)
    }

    fun drawColor(argb: Int) {
        clear.color = argb
        drawRect(0f,0f,608f,608f/OngekiRenderer.ASPECT_RATIO,clear)
    }
    fun drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) {
        begin(p,6)
        quad(l,t,r,b)
    }
    fun drawBitmap(image: Bitmap, src: Rect?, dst: RectF, p: Paint) {
        begin(p,6,image.index)
        if (src == null) quad(dst.l,dst.t,dst.r,dst.b)
        else {
            val w = image.width.toFloat()
            val h = image.height.toFloat()
            quad(dst.l,dst.t,dst.r,dst.b,src.l/w,src.t/h,src.r/w,src.b/h)
        }
    }
    fun drawBitmap(image: Bitmap, transform: Matrix, p: Paint) {
        val saved = matrix
        concat(transform)
        begin(p,6,image.index)
        quad(0f,0f,image.width.toFloat(),image.height.toFloat())
        matrix = saved
    }

    // Android BitmapMesh splits each cell from the top right to the bottom left.
    fun drawBitmapMesh(image: Bitmap, cols: Int, rows: Int, xy: FloatArray, offset: Int,
                       colors: IntArray?, colorOffset: Int, p: Paint) {
        begin(p,6*cols*rows,image.index)
        for (j in 0 until rows) for (i in 0 until cols) {
            val a = offset+2*(j*(cols+1)+i)
            val b = a+2*(cols+1)
            val u = i.toFloat()/cols; val s = (i+1f)/cols
            val v = j.toFloat()/rows; val t = (j+1f)/rows
            vertex(xy[a],xy[a+1],u,v); vertex(xy[a+2],xy[a+3],s,v); vertex(xy[b],xy[b+1],u,t)
            vertex(xy[b],xy[b+1],u,t); vertex(xy[a+2],xy[a+3],s,v); vertex(xy[b+2],xy[b+3],s,t)
        }
    }

    fun drawOval(l: Float, t: Float, r: Float, b: Float, p: Paint) {
        val x = (l+r)/2; val y = (t+b)/2
        begin(p,96)
        for (i in 0 until 32) {
            vertex(x,y)
            for (j in i..i+1) vertex(x+(r-x)*circle[j*2],y+(b-y)*circle[j*2+1])
        }
    }

    fun drawLine(x: Float, y: Float, x2: Float, y2: Float, p: Paint) {
        val len = hypot(x2-x,y2-y)
        if (len == 0f) return
        val factor = p.strokeWidth / (2*len)
        val dx = (y-y2)*factor
        val dy = (x2-x)*factor
        stroke(x,y,dx,dy,x2,y2,dx,dy,p)
    }

    private fun stroke(x: Float, y: Float, a: Float, b: Float,
                       u: Float, v: Float, c: Float, d: Float, p: Paint) {
        begin(p,6)
        vertex(x+a,y+b); vertex(x-a,y-b); vertex(u+c,v+d)
        vertex(u+c,v+d); vertex(x-a,y-b); vertex(u-c,v-d)
    }

    fun drawPath(path: Path, p: Paint) {
        val points = path.points
        if (p.style == Paint.Style.FILL) {
            // The renderer emits a separate convex, opaque contour per wall interval.
            var first = 0
            for ((i, pt) in points.withIndex()) {
                if (pt.move) first = i
                if (i-first < 2) continue
                begin(p,3)
                vertex(points[first].x,points[first].y)
                vertex(points[i-1].x,points[i-1].y)
                vertex(pt.x,pt.y)
            }
            return
        }
        var ax = 0f; var ay = 0f
        val half = p.strokeWidth/2
        for (i in 1 until points.size) {
            val a = points[i-1]; val b = points[i]
            if (b.move) continue
            val length = hypot(b.x-a.x,b.y-a.y)
            if (length == 0f) continue
            val nx = (a.y-b.y)/length; val ny = (b.x-a.x)/length
            if (a.move) { ax = nx*half; ay = ny*half }
            var bx = nx*half; var by = ny*half
            val next = points.getOrNull(i+1)
            if (next != null && !next.move) {
                val span = hypot(next.x-b.x,next.y-b.y)
                if (span > 0f) {
                    val mx = (b.y-next.y)/span; val my = (next.x-b.x)/span
                    val divisor = 1+nx*mx+ny*my
                    if (divisor >= .125f) {
                        bx = (nx+mx)*half/divisor
                        by = (ny+my)*half/divisor
                    }
                }
            }
            stroke(a.x,a.y,ax,ay,b.x,b.y,bx,by,p)
            ax = bx; ay = by
        }
    }

    companion object {
        private val circle = FloatArray(66) { i ->
            val angle = (i/2)*(PI/16)
            (if (i%2 == 0) cos(angle) else sin(angle)).toFloat()
        }
    }
}
