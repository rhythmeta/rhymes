package org.rhythmeta.rhymes.preview.ongeki

import org.rhythmeta.rhymes.PreviewData
import kotlin.math.*

data class Node(val t: Float, val x: Float)
class Lane(
    val type: String,
    val width: Float = 0f,
    val shootOffset: Float = 0f,
    val colorId: Int = 0,
    val brightness: Int = 3,
    val transparent: Boolean = false,
) {
    var pattern = 0
        internal set
    val isBeam get() = type == "BM" || type == "OB"
    fun emitter(t: Float) = if (type == "OB") nodes.first().x + shootOffset else x(t)
    val opacity = (153 + 34 * brightness).coerceIn(0, 255)
    val nodes = ArrayList<Node>()
    val blocks = ArrayList<ClosedFloatingPointRange<Float>>()
    val side = when(type) { "WL" -> -1; "WR" -> 1; else -> 0 }
    fun color(mirror: Boolean) = when(type) {
        "LC", "CL" -> "grn"
        "LR" -> if (mirror) "red" else "blu"
        "WL" -> if (mirror) "pur" else "vio"
        "WR" -> if (mirror) "vio" else "pur"
        else -> if (mirror) "blu" else "red"
    }
    val start get() = nodes.first().t
    val end get() = nodes.last().t
    fun after(t: Float): Int {
        var l = 0
        var r = nodes.size
        while (l<r) {
            val mid = (l+r)/2
            if (nodes[mid].t<=t) l=mid+1 else r=mid
        }
        return l
    }
    fun x(t: Float): Float {
        val i = after(t)
        if (i==0) return nodes.first().x
        val a = nodes[i-1]
        val b = nodes.getOrNull(i) ?: return a.x
        return a.x+(b.x-a.x)*(t-a.t)/(b.t-a.t)
    }
}
data class Key(val type: String, val t: Float, val x: Float, val lane: Lane,
               val end: Float, val flip: Boolean, val flight: Flight? = null, val pattern: Int = 0) {
    // Missed bells have no pickup effect or sound. Early pickups resolve on the beat.
    var pickupTime: Float? = null
        internal set
    val isFlick get() = type == "FLK" || type == "CFK"
}

data class Flight(val origin: String, val offset: Float, val speed: Float,
                  val aimed: Boolean, val scatter: Int, val size: Float, val shape: String) {
    // Creation locks the target at speed 6, with the palette factor capped
    // at 1. The appearance frame uses the full palette speed separately.
    fun lockTime(hit: Float) = hit - 32.5f / (.2f * 2.35f * .06f * min(1f, speed))
}

class Shot(val t: Float, val x: Float, val sprite: String, val flight: Flight, val jitter: Int,
           val strength: String, val pattern: Int) {
    val size get() = flight.size
    val radius get() = if (flight.shape == "CIR") 2f else 1f
}

class OngekiField(data: PreviewData.Ongeki) {
    val keys = ArrayList<Key>()
    val shots = ArrayList<Shot>()
    val lanes = ArrayList<Lane>()
    private val left: List<Lane>
    private val right: List<Lane>
    private val enemy = Lane("enemy")
    private val scrolls: Map<Int, Scroll>
    private val mainScroll: Scroll
    private class Speed(val start: Float, val end: Float, val value: Float)
    private class Area(val ticks: IntRange, val places: IntRange, val pattern: Int)
    val beams: List<Lane>
    val bells: List<Key>
    val party: OngekiParty
    val judgments = ArrayList<Node>()
    val clicks: List<Float>
    val slowestFlight: Float

    init {
        val rows = data.ogkr.removePrefix("\uFEFF").lineSequence().map { it.trim().split('\t') }.toList()
        val resolution = rows.first { it[0]=="TRESOLUTION" }[1].toInt()
        val unit = rows.firstOrNull { it[0]=="XRESOLUTION" }?.get(1)?.toFloat() ?: 4096f
        fun List<String>.tick(i: Int) = this[i].toInt()*resolution + this[i+1].toInt()
        fun List<String>.ms(i: Int, extra: Int = 0) = data.chart.timeAtTick(tick(i) + extra)
        // ClickList.recalc merges explicit CLK rows with count-in beats up to CLK_DEF.
        val clickTicks = mutableSetOf<Int>()
        val meters = mutableMapOf(0 to 4)
        var clickEnd = 0
        for (r in rows) when (r[0]) {
            "CLK" -> clickTicks.add(r[1].toInt() * resolution + r[2].toInt())
            "CLK_DEF" -> clickEnd = r[1].toInt()
            "MET_DEF" -> meters[0] = r[2].toInt()
            "MET" -> meters[r[1].toInt() * resolution + r[2].toInt()] = r[4].toInt()
        }
        var clickTick = 0
        while (clickTick < clickEnd && data.chart.timeAtTick(clickTick) < data.duration) {
            clickTicks.add(clickTick)
            val meter = meters.keys.filter { it <= clickTick }.maxOrNull() ?: 0
            clickTick += (resolution / meters.getValue(meter).coerceAtLeast(1)).coerceAtLeast(1)
        }
        clicks = clickTicks.sorted().map(data.chart::timeAtTick)
        val progressBpm = rows.firstOrNull { it[0]=="PROGJUDGE_BPM" }?.get(1)
            ?.toFloatOrNull()?.takeIf { it > 0f && it.isFinite() } ?: 240f
        // HoldObj.CreateJudgePoint restarts the grid at each checkpoint,
        // taking the tempo there, and always includes the release.
        fun checkpoints(r: List<String>, path: Lane) {
            var tick = r[2].toInt()*resolution + r[3].toInt()
            val end = r[6].toInt()*resolution + r[7].toInt()
            while (tick < end) {
                var step = resolution / 4
                var tempo = data.chart.tempoAtTick(tick).coerceAtLeast(3.75)
                while (tempo < progressBpm && step > 1) {
                    step /= 2
                    tempo *= 2
                }
                while (tempo >= progressBpm*2 && step < resolution*16) {
                    step *= 2
                    tempo /= 2
                }
                tick = min(end, tick + step.coerceAtLeast(1))
                val t = data.chart.timeAtTick(tick)
                judgments.add(Node(t, path.x(t)))
            }
        }
        val ids = mutableMapOf<String,Lane>()
        val palettes = mutableMapOf<String,Flight>()
        val speeds = mutableMapOf(0 to mutableListOf<Speed>())
        val areas = mutableListOf<Area>()
        // ISF matches the original hit location, before aiming or scattering.
        // The first matching region owns the entire note, including a hold tail.
        fun List<String>.pattern(i: Int, x: Float): Int {
            if (areas.isEmpty()) return 0
            val tick = tick(i)
            val place = x.toInt()
            return areas.firstOrNull { tick in it.ticks && place in it.places }?.pattern ?: 0
        }
        val laneCode = Regex("(WL|WR|LL|LC|LR|CL|BM|OB|EN)[SNE]")
        val widths = floatArrayOf(0f,2f,3f,4f,12f,20f)
        for (r in rows) {
            val k = r[0]
            when {
                laneCode.matches(k) -> {
                    val type = k.take(2)
                    val id = type+r[1]
                    if (k.last()=='S') {
                        val hidden = (r.getOrNull(7)?.toIntOrNull() ?: 0) >= 1
                        val lane = when (type) {
                            "BM", "OB" -> Lane(type, widths.getOrNull(r[5].toInt()) ?: 2f,
                                r.getOrNull(6)?.toFloatOrNull() ?: 0f)
                            "CL" -> Lane(type, colorId = r[5].toInt(), brightness = r[6].toInt(), transparent = hidden)
                            "EN" -> enemy
                            else -> Lane(type, transparent = hidden)
                        }
                        if (lane !== enemy) lanes.add(lane)
                        ids[id] = lane
                        if (!lane.isBeam && lane !== enemy) ids[r[1]]=lane
                    }
                    ids[id]?.nodes?.add(Node(r.ms(2),r[4].toFloat()))
                }
                k=="SFL" -> {
                    val group = r.getOrNull(5)?.toIntOrNull() ?: 0
                    speeds.getOrPut(group) { mutableListOf() }
                        .add(Speed(r.ms(1), r.ms(1,r[3].toInt()), r[4].toFloat()))
                }
                k=="ISF" -> {
                    val start = r.tick(1)
                    val center = r[3].toInt()
                    val half = r[5].toInt()/2
                    val group = r[6].toInt()
                    areas.add(Area(start until start+r[4].toInt(), center-half..center+half, group))
                    speeds.getOrPut(group) { mutableListOf() }
                }
                k=="BPL" -> palettes[r[1]]=Flight(
                    r[2], r[3].toFloat(), r[5].toFloat().coerceAtLeast(.01f),
                    r[4]=="PLR", r.getOrNull(8)?.toIntOrNull()?.coerceIn(0, 4096) ?: 0,
                    when (r[6]) { "L" -> 1.4f; "S" -> .65f; else -> 1f }, r[7])
            }
        }
        enemy.nodes.sortBy(Node::t)
        lanes.forEach { it.nodes.sortBy(Node::t) }
        beams = lanes.filter { it.isBeam }.sortedBy { it.start }
        scrolls = speeds.mapValues { Scroll(it.value) }
        mainScroll = scrolls.getValue(0)
        left = lanes.filter { it.side<0 && it.start<it.end }.sortedBy { it.start }
        right = lanes.filter { it.side>0 && it.start<it.end }.sortedBy { it.start }
        val fallback = Lane("LL")
        for (r in rows) when(val k=r[0]) {
            "LBK" -> ids[r[1]]?.blocks?.add(r.ms(2)..r.ms(6))
            "TAP","CTP","HLD","CHD" -> {
                val t = r.ms(2)
                val x = r[4].toFloat()+(r[5].toFloatOrNull() ?: 0f)/unit
                val hold = k.endsWith("D")
                val end = if (hold) r.ms(6) else t
                val lane = ids[r[1]] ?: fallback
                val path = if (hold && (lane.side!=0 || lane.nodes.isEmpty())) Lane(lane.type).apply {
                    nodes.add(Node(t,x))
                    lane.nodes.filterTo(nodes) { it.t>t && it.t<end }
                    nodes.add(Node(end,(r.getOrNull(8)?.toFloatOrNull() ?: x)+(r.getOrNull(9)?.toFloatOrNull() ?: 0f)/unit))
                } else lane
                val pattern = r.pattern(2,x)
                if (hold) path.pattern = pattern
                keys.add(Key(k,t,x,path,end,lane.side<0,pattern=pattern))
                judgments.add(Node(t,x))
                if (hold) checkpoints(r,path)
            }
            "FLK","CFK","BEL" -> {
                val t = r.ms(1)
                val x = r[3].toFloat()
                keys.add(Key(k,t,x,fallback,t,r.getOrNull(4)=="L",
                    if (k=="BEL") palettes[r.getOrNull(4)] else null, r.pattern(1,x)))
            }
            "BLT" -> {
                val p = palettes[r[1]] ?: Flight("UPS",0f,1f,false,0,1f,"CIR")
                val color = when(r[5]) { "NML" -> "red"; "STR" -> "pur"; else -> "blk" }
                val sprite = when(p.shape) { "NDL" -> "nt_mineneedle2_"; "SQR" -> "nt_minerect2_"; else -> "nt_mine_" }
                val hit = r.ms(2)
                val x = r[4].toFloat()
                // A preview has no arcade session seed. Keep shot positions stable on seek.
                val jitter = if (p.scatter == 0) 0 else kotlin.random.Random(
                    data.chart.id + x.toInt() + (hit*.06f).toInt()*100
                ).nextInt(-p.scatter, p.scatter)
                shots.add(Shot(hit,x,sprite+color,p,jitter,r[5],r.pattern(2,x)))
            }
        }
        keys.sortBy(Key::t)
        shots.sortBy(Shot::t)
        bells = keys.filter { it.type=="BEL" }
        party = OngekiParty(keys)
        slowestFlight = minOf(1f, shots.minOfOrNull { it.flight.speed } ?: 1f,
            bells.minOfOrNull { it.flight?.speed ?: 1f } ?: 1f)
        OngekiRoute(this, data.duration).plan()
        party.judge(judgments)
        judgments.sortBy(Node::t)
    }

    fun hit(shot: Shot): Boolean {
        val x = impact(shot.x, shot.t, shot.flight) + shot.jitter
        return crosses(shot.t, x, x, shot.radius)
    }

    /** BeamNoteCore compares both the fader and beam over each 60 Hz interval. */
    fun beamContacts(beam: Lane, onHit: (Float) -> Unit) {
        var previous = beam.x(beam.start)
        var frame = 0
        while (true) {
            val t = beam.start + frame * (1000f / 60)
            if (t >= beam.end) break
            val x = beam.x(t)
            if (crosses(t, previous, x, beam.width / 2)) onHit(t)
            previous = x
            frame++
        }
    }

    private fun crosses(t: Float, previousX: Float, x: Float, radius: Float): Boolean {
        val before = party.at(t - 1000f / 60).center - previousX
        val now = party.at(t).center - x
        return min(before, now) <= radius && max(before, now) >= -radius
    }

    // An instantaneous wall jump has two distinct edges at the same tick.
    // Gaps between wall objects return to the default field on each side.
    fun edge(t: Float, side: Int, before: Boolean = false): Float {
        val lanes = if (side<0) left else right
        var lo = 0
        var hi = lanes.size
        while (lo < hi) {
            val mid = (lo+hi) ushr 1
            if (lanes[mid].start < t || (!before && lanes[mid].start == t)) lo=mid+1 else hi=mid
        }
        for (i in lo-1 downTo 0) {
            val lane = lanes[i]
            if (lane.end < t || (!before && lane.end == t)) continue
            if (before) {
                var j = lane.after(t)-1
                if (j >= 0 && lane.nodes[j].t == t) {
                    while (j > 0 && lane.nodes[j-1].t == t) j--
                    return lane.nodes[j].x
                }
            }
            return lane.x(t)
        }
        return side*24f
    }

    // NotesManager.updateFader allows a two-unit margin and 6.5 frames
    // outside the playfield. Sample backwards so seeking gives the same state.
    fun inPlayArea(t: Float): Boolean {
        for (frame in 0..6) {
            val at = t - frame / .06f
            val x = party.at(at).center
            if (x >= edge(at,-1)-2f && x <= edge(at,1)+2f) return true
        }
        return false
    }

    fun enemyX(t: Float) = if (enemy.nodes.isNotEmpty()) enemy.x(t)
        else 16f * sin(t * (2 * PI / 3000).toFloat())

    fun impact(x: Float, hit: Float, flight: Flight) =
        if (flight.aimed) x + party.at(flight.lockTime(hit)).center else x

    fun origin(x: Float, hit: Float, flight: Flight, rate: Float, pattern: Int): Float {
        val source = when (flight.origin) {
            "CEN" -> 0f
            "ENE" -> enemyX(if (flight.aimed) flight.lockTime(hit)
                else scroll(pattern).firstAt(distance(hit,pattern) - 1.0 / (rate * flight.speed), hit))
            else -> impact(x, hit, flight)
        }
        return source + flight.offset
    }

    private fun scroll(pattern: Int) = if (pattern == 0) mainScroll else scrolls.getValue(pattern)
    fun distance(t: Float, pattern: Int = 0) = scroll(pattern).at(t)
    fun visibleSince(t: Float, span: Float) = mainScroll.firstAt(mainScroll.at(t)-span,t)
    fun visibleUntil(t: Float, span: Float, pattern: Int = 0) =
        scroll(pattern).let { it.lastAt(it.at(t)+span, t) }

    // A later hit can already be on screen in another pattern (stop or reversal).
    fun visibleUntilAny(t: Float, span: Float) =
        scrolls.values.maxOf { it.lastAt(it.at(t)+span, t) }
    fun breaks(pattern: Int = 0) = scroll(pattern).times
    fun nextBreak(t: Float, pattern: Int = 0) = scroll(pattern).after(t)

    // Piecewise-linear integral. Double avoids cancellation after a 1000x jump.
    // A reversal can put several disjoint intervals in the same depth range.
    private class Scroll(changes: List<Speed>) {
        private val nodes = buildList<Node> {
            add(Node(0f,1f))
            for (change in changes.sortedBy { it.start }) {
                // A new range supersedes an earlier reset, even at the same tick.
                while (isNotEmpty() && last().t >= change.start) removeAt(lastIndex)
                add(Node(change.start,change.value))
                add(Node(change.end,1f))
            }
        }
        val times = FloatArray(nodes.size) { nodes[it].t }
        private val distances = DoubleArray(nodes.size)
        init {
            for (i in 1 until nodes.size) {
                distances[i] = distances[i-1] + (times[i].toDouble()-times[i-1])*nodes[i-1].x
            }
        }
        fun after(t: Float): Int {
            var l = 0
            var r = times.size
            while (l < r) {
                val i = (l+r)/2
                if (times[i] <= t) l=i+1 else r=i
            }
            return l
        }
        fun at(t: Float): Double {
            val i = after(t)-1
            return if (i<0) t.toDouble()-times.first()
                else distances[i]+(t.toDouble()-times[i])*nodes[i].x
        }
        fun firstAt(z: Double, hit: Float): Float {
            for (i in 0 until after(hit)) {
                if (distances[i] >= z) return if (i==0) (times[0]+z).toFloat()
                    else (times[i-1]+(z-distances[i-1])/nodes[i-1].x).toFloat()
            }
            val i = after(hit)-1
            return if (i<0) (times.first()+z).toFloat()
                else (times[i]+(z-distances[i])/nodes[i].x).toFloat()
        }
        fun lastAt(z: Double, now: Float): Float {
            for (i in nodes.lastIndex downTo (after(now)-1).coerceAtLeast(0)) {
                if (distances[i] <= z && nodes[i].x>0)
                    return (times[i]+(z-distances[i])/nodes[i].x).toFloat()
            }
            return (times.first()+z).toFloat().coerceAtLeast(now)
        }
    }
}
