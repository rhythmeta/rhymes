package org.rhythmeta.rhymes.preview.ongeki

import android.graphics.*
import org.rhythmeta.rhymes.PreviewData
import kotlin.math.*

internal class OngekiRenderer(private val data: PreviewData.Ongeki, private val art: OngekiArt) {
    val header = OngekiHeader(data, art)
    private val stage = art.background
    private val field = data.field
    private var pose = field.party.at(0f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val matrix = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val sparkSrc = Rect()
    private val tints = mutableMapOf<Int, LightingColorFilter>()
    private val skyFade = LinearGradient(0f,256f,0f,405f,intArrayOf(0x001c2858,0x9b253561.toInt(),
        0xff445775.toInt()),null,Shader.TileMode.CLAMP)
    private val stripes = LinearGradient(0f,356f,0f,440f,0x00a3ecff,0x22a3ecff,Shader.TileMode.CLAMP)
    private val horizon = LinearGradient(0f,356f,0f,389f,0x65365079,0x004f668d,Shader.TileMode.CLAMP)
    private val nearFade = LinearGradient(0f,820f,0f,906f,0x00060912,0xff060912.toInt(),Shader.TileMode.CLAMP)
    private data class Warning(val origin: Float, val target: Float, val width: Float)
    private val warnings = HashSet<Warning>()
    private val wallEdge = Path()
    private val wallOutside = Path()
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val floor = LinearGradient(0f,356f,0f,906f,intArrayOf(0x00485d85,0xff64819c.toInt(),
        0xffa6c4d6.toInt(),0xff638591.toInt()),null,Shader.TileMode.CLAMP)
    private val guide = LinearGradient(0f,390f,0f,662f,intArrayOf(0x00ffdc00,0xffffec37.toInt(),
        0xffffd300.toInt(),0x00ffdc00),null,Shader.TileMode.CLAMP)
    private val plus = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private var inPlayArea = true
    private var now = 0f
    private var base = 0.0
    private var rate = 0f
    private var mirror = false
    private var aimRate = 0f
    private val samples = ArrayList<Float>()
    private val visible = ArrayList<Key>()
    private val visibleIds = IntArray(field.keys.size)
    // A hold can begin before the visible range and still be active.
    private val lastEnd = field.keys.runningFold(Float.NEGATIVE_INFINITY) { end, key -> max(end,key.end) }
    private val walls = field.lanes.filter { it.side!=0 }
    private val ribbons = field.lanes.filter { it.side==0 && !it.isBeam && !it.transparent }.sortedBy { it.start }
    private val laneEnds = ribbons.runningFold(Float.NEGATIVE_INFINITY) { end, lane -> max(end,lane.end) }
    private val stamps = ArrayList<Stamp>()
    private data class Point(val x: Float,val y: Float,val k: Float)
    private data class Stamp(val p: Point,val image: String,val flip: Boolean,val critical: Boolean,val side: Int)
    // level10 Main Camera: (0,4.75,-1), target (0,-3.5,25), vertical FOV 60°.
    // Normalized depth 0 is the judge plane (Z=7.5), 1 is the spawn plane (Z=40).
    private fun project(x: Float, d: Float, height: Float = 0f): Point {
        val z = 8.5f + d*32.5f
        val h = 4.75f-height
        val scale = 935.30744f / (z*.9531662f + h*.302447f)
        return Point(304+(x-pose.camera)*pose.zoom*.1f*scale,540-(z*.302447f-h*.9531662f)*scale,scale/(10*UNIT))
    }
    private fun rawDepth(t: Float, pattern: Int = 0): Float {
        val zero = if (pattern == 0) base else field.distance(now,pattern)
        return ((field.distance(t,pattern)-zero)*rate).toFloat()
    }
    private fun depth(t: Float) = rawDepth(t).coerceIn(BOTTOM,1f)
    private fun point(x: Float,t: Float) = project(x,depth(t))
    private fun edge(t: Float,side: Int,before: Boolean=false): Float {
        val l=field.edge(t,-1,before)
        val r=field.edge(t,1,before)
        return (l+r)*.5f+side*max(0f,(r-l)*.5f)
    }
    private fun line(c: Canvas,a: Point,b: Point,color: Int,width: Float) {
        paint.color=color
        paint.strokeWidth=width
        c.drawLine(a.x,a.y,b.x,b.y,paint)
    }
    private fun image(c: Canvas,name: String,x: Float,y: Float,w: Float,h: Float,alpha: Int=255) {
        val bitmap=art[name] ?: return
        rect.set(x-w/2,y-h/2,x+w/2,y+h/2)
        paint.color=Color.WHITE
        paint.alpha=alpha
        c.drawBitmap(bitmap,null,rect,paint)
        paint.alpha=255
    }

    // Map the full texture to a projected trapezoid. Both edges share the exact
    // endpoint with the next section even when a hold turns across a side wall.
    private fun strip(c: Canvas,name: String,a: Point,b: Point,width: Float,offset: Float=0f,alpha: Int=255) {
        val bitmap=art[name] ?: return
        val x=a.x+offset*a.k
        val y=b.x+offset*b.k
        val h=width*a.k
        val k=width*b.k
        if (abs(a.y-b.y)<.01f) {
            if (abs(x-y)>1) {
                c.save()
                c.translate(x,a.y)
                c.rotate(if (y>x) -90f else 90f)
                image(c,name,0f,abs(y-x)/2,h*.85f,abs(y-x),alpha)
                c.restore()
            }
            return
        }
        dst[0]=x-h; dst[1]=a.y
        dst[2]=x+h; dst[3]=a.y
        dst[4]=y+k; dst[5]=b.y
        dst[6]=y-k; dst[7]=b.y
        quad(c,bitmap,alpha)
    }

    private fun quad(c: Canvas, bitmap: Bitmap, alpha: Int) {
        src[2]=bitmap.width.toFloat()
        src[4]=src[2]
        src[5]=bitmap.height.toFloat()
        src[7]=src[5]
        if (matrix.setPolyToPoly(src,0,dst,0,4)) {
            paint.color=Color.WHITE
            paint.alpha=alpha
            c.drawBitmap(bitmap,matrix,paint)
            paint.alpha=255
        }
    }

    // Use one camera transform for the entire mesh. Fitting a homography to
    // each sharp turn can put its perspective pole inside the texture.
    private val plane = floatArrayOf(-24f,0f, 24f,0f, 24f,1f, -24f,1f)
    private val mesh = FloatArray(12)

    private fun projectRibbons(c: Canvas) {
        for (i in plane.indices step 2) {
            val p = project(plane[i],plane[i+1])
            dst[i]=p.x
            dst[i+1]=p.y
        }
        matrix.setPolyToPoly(plane,0,dst,0,4)
        c.concat(matrix)
    }

    // Pin the texture's center stripe to the chart path even at a tight turn.
    private fun meshRow(i: Int, x: Float, z: Float, dx: Float, dz: Float) {
        mesh[i]=x+dx; mesh[i+1]=z+dz
        mesh[i+2]=x; mesh[i+3]=z
        mesh[i+4]=x-dx; mesh[i+5]=z-dz
    }

    private var laneX = FloatArray(32)
    private var laneZ = FloatArray(32)
    private var laneT = FloatArray(32)
    private var count = 0

    private fun vertex(x: Float, t: Float, pattern: Int) {
        val z=rawDepth(t,pattern)
        if (count>0 && laneX[count-1]==x && laneZ[count-1]==z) return
        if (count==laneX.size) {
            laneX=laneX.copyOf(count*2)
            laneZ=laneZ.copyOf(count*2)
            laneT=laneT.copyOf(count*2)
        }
        laneX[count]=x
        laneZ[count]=z
        laneT[count]=t
        count++
    }

    private fun ribbon(c: Canvas,lane: Lane,from: Float,until: Float,limit: Float,hold: Boolean,
                       pattern: Int = lane.pattern) {
        if (from>limit) return
        val name = if (lane.type=="CL") art.colors.getOrNull(lane.colorId) ?: return
            else if (hold && !inPlayArea) "nt_linehold_blk"
            else (if (hold) "nt_linehold_" else "nt_line_")+lane.color(mirror)
        val tex = art[name] ?: return
        val add = if (hold && from<=now && inPlayArea) art[name+"_add"] else null
        // Both joins of the segment crossing judgment need their original
        // neighbors. A moving endpoint would shrink the miter on every frame.
        val breaks=field.breaks(pattern)
        val start=if (from>=now) from else maxOf(from,
            lane.nodes.getOrNull(lane.after(Math.nextDown(now))-2)?.t ?: from,
            breaks.getOrNull(field.nextBreak(Math.nextDown(now),pattern)-2) ?: from)
        val end=if (until<=limit) until else minOf(until,
            lane.nodes.getOrNull(lane.after(limit)+1)?.t ?: until,
            breaks.getOrNull(field.nextBreak(limit,pattern)+1) ?: until)
        // Keep all corners at the same tick, including horizontal strokes.
        count=0
        var i=lane.after(Math.nextDown(start))
        if (lane.nodes.getOrNull(i)?.t!=start) vertex(lane.x(start),start,pattern)
        var j=field.nextBreak(start,pattern)
        while (i<lane.nodes.size && lane.nodes[i].t<=end) {
            val node=lane.nodes[i++]
            while (j<breaks.size && breaks[j]<node.t) {
                val at=breaks[j++]
                vertex(lane.x(at),at,pattern)
            }
            if (breaks.getOrNull(j)==node.t) j++
            vertex(node.x,node.t,pattern)
        }
        while (j<breaks.size && breaks[j]<end) {
            val at=breaks[j++]
            vertex(lane.x(at),at,pattern)
        }
        if (lane.nodes.getOrNull(i-1)?.t!=end) vertex(lane.x(end),end,pattern)
        if (count<2) return

        // Game widths are 0.08 x 0.20 for lines, 0.60 x 0.60 for holds.
        // X uses tenths of a world unit, depth covers 32.5 world units.
        val halfX=if (hold) 3f else .4f
        val halfZ=(if (hold) .3f else .1f)/32.5f
        var ux=0f
        var uz=0f
        var ax=0f
        var az=0f
        var previousLength=0f
        for (k in 0 until count) {
            var vx=ux
            var vz=uz
            var length=previousLength
            if (k+1<count) {
                val dx=(laneX[k+1]-laneX[k])/halfX
                val dz=(laneZ[k+1]-laneZ[k])/halfZ
                length=hypot(dx,dz)
                vx=dx/length
                vz=dz/length
            }
            var bx=-vz
            var bz=vx
            if (k==0) {
                ax=bx
                az=bz
            } else {
                // Intersect the offset edges at the turn. Limit a hairpin's
                // extension to avoid folding a short quad back over itself.
                val dot=ux*vx+uz*vz
                if (dot>-.9999f) {
                    val cap=min(4f,min(previousLength,length)*.49f)
                    val divisor=max(1f+dot,abs(ux*vz-uz*vx)/cap)
                    bx=-(uz+vz)/divisor
                    bz=(ux+vx)/divisor
                } else {
                    // Opposite directions have no common miter.
                    bx=-uz
                    bz=ux
                }
                val ad=laneZ[k-1]
                val bd=laneZ[k]
                if (laneT[k]>=now && min(ad,bd)<=1f && max(ad,bd)>=BOTTOM) {
                    // Clip both edges by the same fraction. A stop can still
                    // move sideways, so use chart time when depth is constant.
                    val crossed=laneT[k-1]<now
                    val a=if (crossed) 0f else ad.coerceIn(BOTTOM,1f)
                    val b=bd.coerceIn(BOTTOM,1f)
                    val u=when {
                        a!=ad -> (a-ad)/(bd-ad)
                        crossed && ad==bd -> (now-laneT[k-1])/(laneT[k]-laneT[k-1])
                        else -> 0f
                    }
                    val v=if (b==bd) 1f else (b-ad)/(bd-ad)
                    val x=laneX[k-1]
                    val dx=laneX[k]-x
                    if (u<v) {
                        meshRow(0,x+dx*u,a,(ax+(bx-ax)*u)*halfX,(az+(bz-az)*u)*halfZ)
                        meshRow(6,x+dx*v,b,(ax+(bx-ax)*v)*halfX,(az+(bz-az)*v)*halfZ)
                        paint.color=Color.WHITE
                        paint.alpha=lane.opacity
                        c.drawBitmapMesh(tex,2,1,mesh,0,null,0,paint)
                        if (add!=null) {
                            paint.xfermode=plus
                            paint.alpha=104
                            c.drawBitmapMesh(add,2,1,mesh,0,null,0,paint)
                            paint.xfermode=null
                        }
                        paint.alpha=255
                    }
                }
                ax=if (dot>-.9999f) bx else -vz
                az=if (dot>-.9999f) bz else vx
            }
            ux=vx
            uz=vz
            previousLength=length
        }
    }

    private fun ground(c: Canvas,t: Float,end: Float,stealthField: Boolean) {
        paint.color=Color.WHITE
        paint.shader=floor
        c.drawRect(0f,356f,608f,906f,paint)
        paint.shader=null
        val scroll = (base % 1700 / 1700).toFloat()
        image(c,"fd_circuit01",304f,602f+scroll*24,1050f,1050f,58)
        paint.shader=stripes
        for (i in -26..26) line(c,project(i*3f,1f),project(i*3f,BOTTOM),Color.WHITE,3f)
        paint.shader=null
        for (side in sides) {
            val post=project(side*24f,0f)
            line(c,project(side*24f,1f),project(side*24f,-.047f),0xbbbaf4ff.toInt(),1.3f)
            line(c,post,post.copy(y=post.y-69),0xbaffdd7a.toInt(),1f)
        }
        if (!stealthField) playfield(c,t,end)
        strip(c,"fd_charaline",project(0f,0f),project(0f,-.04614f),24*UNIT,alpha=146)
        strip(c,"fd_charazone",project(0f,-.043f),project(0f,-.04614f),24*UNIT,alpha=210)
        for (i in data.chart.firstBarAfter(Math.nextDown(t)) until data.chart.bars.size) {
            val bar=data.chart.bars[i]
            if (bar>end) break
            if (rawDepth(bar) !in -.04614f..1f) continue
            val lo=edge(bar,-1)
            val hi=edge(bar,1)
            for (side in sides) {
                val a=point(if (side<0) lo else hi,bar)
                val b=point((lo+hi)/2+side*min(5f,(hi-lo)*.26f),bar)
                if (abs(b.x-a.x)<.1f) continue
                paint.shader=LinearGradient(a.x,0f,b.x,0f,intArrayOf(Color.WHITE,Color.WHITE,
                    0xccffffff.toInt(),0x00ffffff),null,Shader.TileMode.CLAMP)
                line(c,a,b,Color.WHITE,max(.8f,3*a.k))
                paint.shader=null
            }
        }
        val x=pose.center
        paint.shader=guide
        val start=project(x,.055f)
        val stop=project(x,.72f)
        line(c,start,stop,0x22ffffff,6f)
        line(c,start,stop,Color.WHITE,1.7f)
        paint.shader=null
    }

    private fun playfield(c: Canvas,t: Float,end: Float) {
        // Wall corners and speed changes delimit straight strips. Sample both
        // sides of a jump at its exact depth, including the area below judgment.
        val begin=field.visibleSince(t,-BOTTOM/rate)
        samples.clear()
        samples.add(begin)
        samples.add(t)
        for (lane in walls) {
            if (lane.start>end || lane.end<begin) continue
            for (i in lane.after(begin) until lane.nodes.size) {
                val at=lane.nodes[i].t
                if (at>=end) break
                samples.add(at)
            }
        }
        for (i in field.nextBreak(begin) until field.breaks().size) {
            val at=field.breaks()[i]
            if (at>=end) break
            samples.add(at)
        }
        samples.add(end)
        samples.sort()
        path.rewind()
        var prev=begin
        for (at in samples) {
            if (at<=prev) continue
            val a=depth(prev)
            val b=depth(at)
            if (a!=b) {
                val al=project(edge(prev,-1),a)
                val ar=project(edge(prev,1),a)
                val bl=project(edge(at,-1,true),b)
                val br=project(edge(at,1,true),b)
                // The walls can coincide between playable sections. A closed
                // strip has no surface and should leave no antialiased seam.
                if (al.x==ar.x && bl.x==br.x) {
                    prev=at
                    continue
                }
                // Use the same winding on reversed sections so overlapping
                // strips fill the field instead of punching holes through it.
                path.moveTo(al.x,al.y)
                if (a<b) path.lineTo(ar.x,ar.y) else path.lineTo(bl.x,bl.y)
                path.lineTo(br.x,br.y)
                if (a<b) path.lineTo(bl.x,bl.y) else path.lineTo(ar.x,ar.y)
                path.close()
            }
            prev=at
        }
        paint.color=0xff050408.toInt()
        c.drawPath(path,paint)
        for (lane in walls) {
            if (lane.transparent || lane.start>end || lane.end<begin) continue
            for (block in lane.blocks) {
                val start=maxOf(begin,lane.start,block.start)
                val stop=minOf(end,lane.end,block.endInclusive)
                if (stop<=start) continue
                val side=lane.side
                var a=point(edge(start,side),start)
                wallEdge.rewind()
                wallOutside.rewind()
                wallEdge.moveTo(a.x,a.y)
                wallOutside.moveTo(a.x+side*WALL*a.k,a.y)
                for (at in samples) {
                    if (at<=start) continue
                    val time=min(at,stop)
                    val b=point(edge(time,side,true),time)
                    if (abs(a.y-b.y)>.01f) {
                        val dy=b.y-a.y
                        val pad=min(.25f/abs(dy),.1f)
                        val dx=(b.x-a.x)*pad
                        strip(c,"fd_sidewall",Point(a.x-dx,a.y-dy*pad,a.k),
                            Point(b.x+dx,b.y+dy*pad,b.k),side*WALL/2,side*WALL/2)
                    }
                    wallEdge.lineTo(b.x,b.y)
                    wallOutside.lineTo(b.x+side*WALL*b.k,b.y)
                    if (at>=stop) break
                    a=point(edge(time,side),time)
                    if (a.x!=b.x) {
                        wallEdge.lineTo(a.x,a.y)
                        wallOutside.lineTo(a.x+side*WALL*a.k,a.y)
                    }
                }
                for (w in 9 downTo 1 step 2) {
                    border.color=if (w==1) 0x9964ebfa.toInt() else 0x1835eaff
                    border.strokeWidth=w.toFloat()
                    c.drawPath(wallOutside,border)
                }
                border.color=0xfffff6ce.toInt()
                border.strokeWidth=1.35f
                c.drawPath(wallEdge,border)
            }
        }
    }

    private fun smooth(u: Float): Float {
        val f = u.coerceIn(0f,1f)
        return f*f*(3-2*f)
    }

    // Project the prefab plane, including yaw. The two sides lie at different
    // depths on oblique beams, so a screen-space shear isn't sufficient.
    private fun beam(c: Canvas, lane: Lane, t: Float) {
        val frame = (t-lane.start)*.06f
        val stop = (t-lane.end)*.06f
        if (frame < -45f || stop >= 10f) return
        val emitter = lane.emitter(t)
        val target = lane.x(t)
        val yaw = atan2(target-emitter,325f)
        val sx = sin(yaw)
        val sz = cos(yaw)
        val warning = frame < -10
        val age = frame + 10
        val width = when {
            warning -> 1f
            stop >= 0 -> 1-smooth(stop/10f)
            else -> smooth(age/3f)
        }
        val length = if (warning || stop >= 0) 1f else smooth(age/17f)
        val half = lane.width * width * (if (warning) .5f else .52f)
        fun vertex(along: Float, across: Float): Point =
            project(emitter + along*sx + across*sz, 1f-(along*sz-across*sx)/325f)
        val origin = vertex(0f,0f)
        if (warning && !warnings.add(Warning(emitter,target,lane.width))) return
        if (width > .001f && length > .0001f) {
            val a = vertex(0f,-half)
            val b = vertex(0f,half)
            val d = vertex(400*length,half)
            val e = vertex(400*length,-half)
            dst[0]=a.x; dst[1]=a.y; dst[2]=b.x; dst[3]=b.y
            dst[4]=d.x; dst[5]=d.y; dst[6]=e.x; dst[7]=e.y
            fun layer(tex: Bitmap, alpha: Int) {
                src[2]=tex.width.toFloat()
                src[4]=src[2]
                src[5]=tex.height.toFloat()
                src[7]=src[5]
                if (!matrix.setPolyToPoly(src,0,dst,0,4)) return
                paint.color=Color.WHITE
                paint.alpha=alpha
                c.drawBitmap(tex,matrix,paint)
                paint.alpha=255
            }
            if (warning) {
                layer(requireNotNull(art["warning"]), (255*smooth((frame+45)/3)).toInt())
            } else {
                val tick = (if (stop >= 0) stop else age).toInt()
                layer(art.beamEdge, if (tick%2==0) 17 else 255)
                layer(art.beamFrames[tick % art.beamFrames.size],255)
            }
        }
        paint.xfermode=plus
        if (warning) {
            val u = smooth((frame+45)/6)
            val r = 22f + 10f*cos(frame*.21f)
            effect(c,"Charge_Circle",origin.x,origin.y,r,0xff3cb1,u)
            effect(c,"Charge_Light",origin.x,origin.y,37f,0xff3ce1,u)
            for (i in 0..5) {
                val phase = (frame + 45 + i*3) % 18 / 18
                val angle = i*2.4f+phase
                effect(c,"Bullet_Flower2",origin.x+cos(angle)*32*(1-phase),
                    origin.y+sin(angle)*32*(1-phase),5f,0xe100fa,u*phase)
            }
        } else {
            // Needle1 stays at the emitter, Needle2 follows the moving wavefront.
            for (along in ends) {
                val p = vertex(along*length,0f)
                val r = 98f*p.k
                effect(c,"FX_Laser_02Start_Needle",p.x,p.y,r,0xff42fc,width)
                effect(c,"Charge_Light",p.x,p.y,r*.52f,0xff78f5,width)
                effect(c,"FX_Laser_02Start_Needle",p.x,p.y,r*.67f,0xffffff,width)
            }
        }
        paint.xfermode=null
    }

    fun draw(c: Canvas,width: Float,height: Float,t: Float,speed: Float,scale: Float,mirror: Boolean,
             effects: Boolean, showJudge: Boolean, judgePosition: Int, stealthField: Boolean) {
        c.save()
        c.scale(width/VIEW_WIDTH,height/VIEW_HEIGHT)
        paint.color=Color.WHITE
        c.drawColor(0xff060912.toInt())
        val panorama = max(608f,480f*stage.width/stage.height)
        val shift = field.enemyX(t)*1.3f
        rect.set(304f-panorama/2+shift,0f,304f+panorama/2+shift,480f)
        c.drawBitmap(stage,null,rect,paint)
        paint.shader=skyFade
        c.drawRect(0f,256f,608f,550f,paint)
        paint.shader=null
        if (mirror) c.scale(-1f,1f,304f,0f)
        pose=field.party.at(t)
        inPlayArea=field.inPlayArea(t)
        now=t
        base=field.distance(t)
        this.mirror=mirror
        val speedFactor=if (speed==20f) 30f else 1f+.27f*(speed-1f)
        rate=.2f*speedFactor*.06f*scale/32.5f
        aimRate=.2f*max(2.35f,speedFactor)*.06f*scale/32.5f
        val span = 1.01f/rate
        val end = min(data.duration+500f,field.visibleUntil(t,span))
        val noteEnd = field.visibleUntilAny(t,span)
        fun limit(pattern: Int) = if (pattern == 0) end else field.visibleUntil(t,span,pattern)
        c.save()
        c.clipRect(0f,356f,608f,906f)
        ground(c,t,end,stealthField)
        // Only blend the scenery and track. Keep approaching keys fully legible.
        paint.color=Color.WHITE
        paint.shader=horizon
        c.drawRect(0f,356f,608f,388f,paint)
        paint.shader=nearFade
        c.drawRect(0f,820f,608f,906f,paint)
        paint.shader=null
        c.save()
        projectRibbons(c)
        for (index in laneEnds.lastAt(Math.nextDown(t)) { it }.coerceAtLeast(0) until ribbons.size) {
            val lane=ribbons[index]
            if (lane.start>noteEnd) break
            if (lane.end<t) continue
            ribbon(c,lane,lane.start,lane.end,limit(lane.pattern),false)
        }
        visible.clear()
        stamps.clear()
        val first=lastEnd.lastAt(t-420f) { it }
        for (index in first.coerceAtLeast(0) until field.keys.size) {
            val n=field.keys[index]
            if (n.t>noteEnd) break
            if ((n.pickupTime ?: n.end)<t-350) continue
            visibleIds[visible.size]=index
            visible.add(n)
            val lane=n.lane
            if (n.end>n.t && n.end>t) {
                if (n.t>t) ribbon(c,lane,n.t,n.end,limit(n.pattern),true,n.pattern)
                val tail = rawDepth(n.end,n.pattern)
                if (tail in -.04614f..1f) {
                    val model=when {
                        !inPlayArea -> "nt_end_blk"
                        n.t<=t -> "nt_end_wht"
                        lane.side!=0 -> "nt_holdend_"+lane.color(mirror)
                        else -> "nt_end_"+lane.color(mirror) }
                    stamps.add(Stamp(project(lane.x(n.end),tail),model,false,false,0))
                }
            }
            if (n.t<t || n.type=="BEL") continue
            val head = rawDepth(n.t,n.pattern)
            if (head !in -.04614f..1f) continue
            val name=when {
                n.isFlick -> "nt_flick"
                !inPlayArea && lane.side==0 -> "nt_tap_blk"
                !inPlayArea && n.end>n.t -> "nt_hold_blk"
                !inPlayArea -> "nt_tap_sblk"
                lane.side!=0 && n.end>n.t -> "nt_hold_"+lane.color(mirror)
                else -> "nt_tap_"+lane.color(mirror)
            }
            stamps.add(Stamp(project(n.x,head),name,n.flip,(inPlayArea || n.isFlick) && n.type.startsWith("C"),lane.side))
        }
        // Independent scroll patterns can park several holds on top of one
        // another. Keep the one being judged above the waiting bodies.
        for (n in visible) {
            if (n.t>t) break
            if (n.end>t) ribbon(c,n.lane,n.t,n.end,limit(n.pattern),true,n.pattern)
        }
        c.restore()
        warnings.clear()
        for (lane in field.beams) {
            if (lane.start>t+750f) break
            beam(c,lane,t)
        }
        c.restore()
        for (i in 0..15) {
            val p = project((i-7.5f)*3f,0f)
            image(c,"fd_checkline",p.x,p.y,3*UNIT*pose.zoom+.4f,8f)
        }
        stamps.sortBy { it.p.y }
        for (s in stamps) {
            val p=s.p
            if (s.side!=0) {
                val endX=304f
                if (abs(endX-p.x)>1) {
                    val color=if ((s.side<0) != mirror) 0xff7825ff.toInt() else 0xffff26cb.toInt()
                    paint.shader=LinearGradient(p.x,0f,endX,0f,intArrayOf(Color.WHITE,color,color and 0xffffff),
                        null,Shader.TileMode.CLAMP)
                    line(c,p,Point(endX,p.y,p.k),Color.WHITE,4*p.k)
                    paint.shader=null
                }
            }
            c.save()
            c.translate(p.x,p.y)
            c.scale(if (s.flip) -p.k else p.k,p.k)
            if (s.critical) {
                val ex=when {
                    s.image=="nt_flick" -> "nt_ex_flick"
                    s.side==0 -> "nt_ex_red"
                    else -> s.image.replace("nt_hold_", "nt_exhold_").replace("nt_tap_", "nt_ex_")
                }
                val w=512*KEY_SCALE
                val h=288*KEY_SCALE
                val pulse=.5f-.5f*cos(t*.006283185f)
                paint.xfermode=plus
                image(c,ex+"_glow",0f,0f,w*1.25f,h*1.25f,(165+90*pulse).toInt())
                paint.xfermode=null
                effect(c,ex,0f,0f,w*.58f,0xffce42,1f,h*.61f)
                effect(c,ex,0f,0f,w*.556f,0xfff9b1,1f,h*.572f)
            }
            val bitmap=requireNotNull(art[s.image])
            image(c,s.image,0f,0f,bitmap.width*KEY_SCALE,bitmap.height*KEY_SCALE)
            c.restore()
        }
        c.save()
        c.clipRect(0f,320f,608f,906f)
        projectiles(c,t)
        c.restore()
        drawParty(c,t)
        hits(c,t,effects)
        if (showJudge) {
            if (mirror) c.scale(-1f,1f,304f,0f)
            judgments(c,t,judgePosition)
        }
        c.restore()
    }

    private fun drawParty(c: Canvas, t: Float) {
        val before = field.party.at(t-12f)
        val after = field.party.at(t+12f)
        for (i in party.indices) {
            val px = project(pose[i],0f).x
            val idleY = if (i==1) 859f else 818f
            val py = idleY + (732f+33.6f*pose.zoom-idleY)*pose.onLine
            val bob = sin(t*.009f+i-1)*3f*(1f-pose.onLine)
            val size = (119f-23f*pose.onLine)*pose.zoom
            val lean = ((after[i]-before[i])*4f).coerceIn(-14f,14f)
            paint.color=0x73001330
            c.drawOval(px-size*.26f,py-5,px+size*.26f,py+6,paint)
            c.save()
            c.rotate(lean,px,py-size*.35f)
            image(c,party[i],px,py-size*.35f+bob,size,size)
            c.restore()
        }
    }

    private inline fun <T> List<T>.lastAt(t: Float, time: (T) -> Float): Int {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (time(this[mid]) <= t) lo = mid + 1 else hi = mid
        }
        return lo - 1
    }

    private val lastJudges = FloatArray(97)
    private fun judgments(c: Canvas, t: Float, position: Int) {
        val depth = (judgeZ[position] - 7.5f) / 32.5f
        val list = field.judgments
        val last = list.lastAt(t) { it.t }
        lastJudges.fill(Float.NEGATIVE_INFINITY)
        for (i in last downTo 0) {
            val hit = list[i]
            val age = (t - hit.t) / 260f
            if (age >= 1f) break
            // Dismiss the preceding pop-up at the same input position.
            val col = (hit.x.roundToInt() + 48).coerceIn(0,96)
            if (lastJudges[col] >= hit.t) continue
            lastJudges[col] = hit.t
            val point = project(hit.x, depth)
            val x = (if (mirror) 608f-point.x else point.x).coerceIn(35f,573f)
            val y = point.y - 10f * smooth(age)
            val alpha = (255 * (1 - smooth((age-.57f)/.43f))).toInt()
            val scale = 1f + .12f*(1 - smooth(age*5))
            image(c,"critical_break",x,y,112*scale,44.8f*scale,alpha)
            val number = (i+1).toString()
            for (j in number.indices) {
                image(c,digits[number[j]-'0'],x+(j-(number.length-1)*.5f)*11f,
                    y+22f,18f,19.35f,alpha)
            }
        }
    }

    private fun flightDepth(hit: Float, flight: Flight, t: Float, pattern: Int): Float =
        if (flight.aimed) (hit-t)*aimRate*flight.speed
        else rawDepth(hit,pattern)*flight.speed

    private class DrawShot(val index: Int) {
        var depth = 0f
        var cameraDepth = 0f
    }
    private val shotCache = arrayOfNulls<DrawShot>(field.shots.size)
    private val shotOrder = ArrayList<DrawShot>()
    private val farFirst = compareByDescending<DrawShot> { it.cameraDepth }

    private fun projectiles(c: Canvas, t: Float) {
        // Palette speeds can be much slower than the chart. PLR travels in
        // real time while FIX follows stops and reversals.
        val span = 1.01f / field.slowestFlight
        val end = max(field.visibleUntilAny(t,span/rate), t + span/aimRate)
        for (i in field.bells.lastAt(end) { it.t } downTo 0) {
            val n=field.bells[i]
            if (n.t<t-4f/.06f) break
            if (t > (n.pickupTime ?: n.t)) continue
            val f=n.flight
            val d=if (f==null) rawDepth(n.t,n.pattern) else flightDepth(n.t,f,t,n.pattern)
            if (d !in -.12f..1f) continue
            val x=if (f==null) n.x else {
                val hit=field.impact(n.x,n.t,f)
                hit+(field.origin(n.x,n.t,f,rate,n.pattern)-hit)*d
            }
            val ground=project(x,d)
            val p=project(x,d,.3f)
            image(c,"nt_bell_shadow01",ground.x,ground.y,42*ground.k,19*ground.k,115)
            image(c,"nt_bell_01",p.x,p.y,43*p.k,43*p.k)
            paint.xfermode=plus
            image(c,"nt_bell_02",p.x,p.y,56*p.k,56*p.k,(155+55*sin(t*.012f)).toInt())
            paint.xfermode=null
        }
        shotOrder.clear()
        for (i in field.shots.lastAt(end) { it.t } downTo 0) {
            val b=field.shots[i]
            if (b.t<t-8/.06f) break
            val f=b.flight
            val d=flightDepth(b.t,f,t,b.pattern)
            if (d !in -.12f..1f || (b.t<t && d>0f)) continue
            // ShellNoteCore moves each model toward the camera and scales it
            // by the same factor. Only the depth order changes on screen.
            val factor=when (b.strength) { "NML" -> .8f; "STR" -> .825f; else -> .85f }
            val item=shotCache[i] ?: DrawShot(i).also { shotCache[i]=it }
            item.depth=d
            item.cameraDepth=(8.5f+32.5f*d)*factor
            shotOrder.add(item)
        }
        shotOrder.sortWith(farFirst)
        for (item in shotOrder) {
            val i=item.index
            val b=field.shots[i]
            val f=b.flight
            val d=item.depth
            val hit=field.impact(b.x,b.t,f)+b.jitter
            val from=field.origin(b.x,b.t,f,rate,b.pattern)
            val x=hit+(from-hit)*d
            if (f.shape=="CIR") {
                val p=project(x,d,.3f)
                val size=b.size*p.k
                if (p.x < -30*size || p.x > VIEW_WIDTH+30*size) continue
                if (b.sprite=="nt_mine_blk") {
                    image(c,"nt_mine_blk_core_inside",p.x,p.y,38*size,38*size)
                    image(c,"nt_mine_blk_glow_dark",p.x,p.y,60*size,60*size)
                }
                image(c,b.sprite,p.x,p.y,39*size,39*size)
                if (b.sprite!="nt_mine_blk") {
                    val tick=(((t*.06f).toInt()+i)%36+36)%36
                    val atlas=requireNotNull(art["nt_mine_red_sparkptn"])
                    val u=tick%6
                    val v=tick/6
                    sparkSrc.set(u*atlas.width/6,v*atlas.height/6,
                        (u+1)*atlas.width/6,(v+1)*atlas.height/6)
                    val radius=25*size
                    rect.set(p.x-radius,p.y-radius,p.x+radius,p.y+radius)
                    paint.color=Color.WHITE
                    paint.colorFilter=tint(if (b.sprite=="nt_mine_red") 0xff4836 else 0xde4bff)
                    paint.xfermode=plus
                    c.drawBitmap(atlas,sparkSrc,rect,paint)
                    paint.xfermode=null
                    paint.colorFilter=null
                }
            } else {
                // Invert the baked mesh UV scale (pack_ongeki_android.py),
                // then rotate all four corners in the playfield plane.
                val angle=atan2((from-hit)*1.3f,325f)
                val sx=sin(angle)
                val sz=cos(angle)
                val halfW=b.size/.92f
                val halfL=b.size/.84f
                fun corner(index: Int, across: Float, along: Float) {
                    val p=project(x+10f*(along*sx+across*sz),d+(along*sz-across*sx)/32.5f,.3f)
                    dst[index]=p.x
                    dst[index+1]=p.y
                }
                corner(0,-halfW,halfL)
                corner(2,halfW,halfL)
                corner(4,halfW,-halfL)
                corner(6,-halfW,-halfL)
                art[b.sprite]?.let { quad(c,it,255) }
                art[b.sprite+"_light"]?.let {
                    paint.xfermode=plus
                    quad(c,it,155)
                    paint.xfermode=null
                }
            }
        }
    }

    private fun hits(c: Canvas, t: Float, effects: Boolean) {
        if (!effects) return
        for (i in visible.indices.reversed()) {
            val n=visible[i]
            val hitTime = if (n.type == "BEL") n.pickupTime ?: continue else n.t
            val elapsed=t-hitTime
            if (elapsed<0 || (n.isFlick && !field.party.hitAt(n.t))) continue
            val hold=n.end>n.t
            val x=project(if (hold) n.lane.x(min(t,n.end)) else
                n.flight?.let { field.impact(n.x,n.t,it) } ?: n.x,0f).x
            if (n.type=="BEL") {
                if (elapsed<=340) catchBell(c,x,elapsed/340,visibleIds[i])
                continue
            }
            paint.xfermode=plus
            if (hold && t<n.end) {
                val pulse=.65f+.3f*cos(elapsed*.035f)
                effect(c,"Hold_Charge",x,732f,57f,0xffed83,pulse,27f)
                effect(c,"Hold_Core",x,732f,79f,0xffed83,pulse,35f)
                effect(c,"Hold_Flower",x,725f,39f,0xffffff,1f)
            } else if (hold && t-n.end<=280) {
                val u=(t-n.end)/280
                effect(c,"Release_Launch",x,732f,40+u*113,0xffee60,1-u,20+u*42)
                effect(c,"Release_Shine",x,726f,64+u*80,0xfff099,1-u)
            }
            if (n.isFlick && elapsed<245) {
                val u=elapsed/245
                val dir=if (n.flip) -1 else 1
                effect(c,"Bullet_Flower",x,732f,85f,0xffb326,1-u)
                effect(c,"Bullet_CoreShine",x+dir*145*u,719f,68f,0xffed4a,1-u)
                for (j in 0..3) effect(c,"Bullet_Needle",x+dir*(45+j*38)*u,731f-j*5,
                    88f,0xffc32f,1-u,16f)
            } else if (elapsed<190) {
                val u=elapsed/190
                val radius=30+u*114
                effect(c,"Tap_Wave",x,732f,radius,0xfff64a,1-u,radius*.42f)
                effect(c,"Tap_Core",x,732f,105f,0xffff54,1-u,48f)
                effect(c,"Tap_Refraction",x,732f,82f,0xfff68a,1-u,57f)
            }
            if (n.type.startsWith("C") && elapsed < 230) {
                val u=elapsed/230
                effect(c,"Explode_Twinkle",x,732f,92f,0xffdc5a,1-u)
            }
            paint.xfermode=null
        }
    }

    private fun tint(color: Int) = tints.getOrPut(color) { LightingColorFilter(color or Color.BLACK,0) }

    private fun effect(c: Canvas,name: String,x: Float,y: Float,r: Float,tint: Int,opacity: Float,ry: Float=r) {
        paint.colorFilter=this.tint(tint)
        image(c,name,x,y,r*2,ry*2,(opacity*255).toInt().coerceIn(0,255))
        paint.colorFilter=null
    }

    private fun catchBell(c: Canvas,x: Float,age: Float,index: Int) {
        val r=25+age*218
        val fade=1-age
        paint.xfermode=plus
        effect(c,"CatchBell_Shine",x,732f,144f,0xfffa28,fade*fade)
        effect(c,"CatchBell_Particle",x,732f,105f,0xffef04,fade*fade)
        effect(c,"CatchBell_Wave",x,732f,r*1.42f,0xfffc0c,.72f*fade)
        effect(c,"CatchBell_Ghost",x,732f,r,0xffde14,.72f*fade)
        for (i in 0..6) {
            val a=i*2.4f+index*1.7f
            val d=r*(.4f+.1f*i)
            effect(c,"CatchBell_Particle",x+cos(a)*d,732+sin(a)*d,15*fade+3,0xfffa30,.72f*fade)
        }
        paint.xfermode=null
    }

    companion object {
        // The lower nameplate now starts just below the party's feet.
        private const val VIEW_WIDTH = 608f
        private const val VIEW_HEIGHT = 880f + 128f * VIEW_WIDTH / 1080f
        const val ASPECT_RATIO = VIEW_WIDTH / VIEW_HEIGHT
        private val judgeZ=floatArrayOf(8.8f,12f,15.2f,18.4f)
        private val digits=Array(10) { "combo_$it" }
        private val sides=intArrayOf(-1,1)
        private val party = arrayOf("ch_001002","ch_001004","ch_001001")
        private val ends = floatArrayOf(0f,410f)
        private const val UNIT = 9.806f
        private const val WALL = UNIT*5.5f
        // Baked at 96 texels per model unit; apply the prefab scale exactly once.
        private const val KEY_SCALE = UNIT*10f*.5f/96f
        private const val BOTTOM = -.0808975f
    }
}
