package org.rhythmeta.rhymes.preview.ongeki

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Positions are in OGKR units. Mirror the complete playfield only after sampling. */
data class PartyPose(
    val left: Float, val center: Float, val right: Float,
    val onLine: Float = 0f, val camera: Float = 0f, val zoom: Float = 1f,
) {
    operator fun get(index: Int) = when (index) {
        0 -> left
        1 -> center
        else -> right
    }

    fun blend(other: PartyPose, u: Float): PartyPose {
        val f = u.coerceIn(0f, 1f)
        val weight = f*f*(3f-2f*f)
        fun mix(a: Float, b: Float) = a+(b-a)*weight
        return PartyPose(mix(left,other.left), mix(center,other.center), mix(right,other.right),
            mix(onLine,other.onLine), mix(camera,other.camera), mix(zoom,other.zoom))
    }
}

/** A stroke crosses the note at its exact timestamp, with room to move on
 * both sides of the hit. No state is carried between displayed frames. */
class OngekiParty internal constructor(keys: List<Key>) {
    internal val guide = Lane("guide")
    internal val spacing = Lane("spacing")

    internal class Stroke(val notes: List<Key>, val halfTime: Float) {
        val time = notes.first().t
        private val mid = (notes.first().x + notes.last().x) * .5f
        // The outside members take the outer notes. On a single arrow the
        // party closes ranks. In a wide pair, the middle member shares the
        // inner edge of one arrow instead of standing in the gap.
        private val spread = max(5.6f, (notes.last().x - notes.first().x)*.5f)
        private val arrows = arrayOf(notes.first(), notes.minBy { abs(it.x-mid) }, notes.last())
        private val hit = floatArrayOf(
            mid-spread, mid.coerceIn(arrows[1].x-6f,arrows[1].x+6f), mid+spread
        )
        // A whole stroke can shift sideways within the intersection of all three
        // hit windows. Its chosen offset must stay constant through the swipe.
        val shift = (0..2).minOf { 10f - abs(hit[it] - arrows[it].x) }.toInt().coerceIn(0, 4)
        var offset = 0f
        private val travel = min(4f, halfTime*.095f)
        // Only reframe strokes past the visible edges. Hold the framing still
        // throughout the swipe so the camera cannot cancel its direction.
        private val extent = (hit[2]-hit[0])*.5f + travel
        private val margin = max(0f, 26f-extent)
        private val camera get() = mid + offset - (mid + offset).coerceIn(-margin, margin)
        private val zoom = min(1f,26f/extent)
        private fun pose(offset: Float): PartyPose {
            fun x(i: Int) = hit[i] + if (arrows[i].flip) -offset else offset
            return PartyPose(x(0),x(1),x(2),1f,0f,zoom)
        }
        val start = time - halfTime
        val end = time + halfTime
        private val startPose = pose(-travel)
        private val endPose = pose(travel)
        val entry get() = startPose.copy(camera = camera)
        val exit get() = endPose.copy(camera = camera)
        fun poseAt(t: Float) = entry.blend(exit, (t-start)/(2f*halfTime))
        fun crosses(before: PartyPose, at: PartyPose, after: PartyPose): Boolean {
            if (at.onLine < 1f) return false
            return (0..2).all { i ->
                val direction = if (arrows[i].flip) -1 else 1
                abs(at[i]-arrows[i].x) <= 10f &&
                    (at[i]-before[i])*direction > 0f && (after[i]-at[i])*direction > 0f
            }
        }
    }

    internal val strokes: List<Stroke>
    private val hits = HashSet<Float>()
    init {
        val groups = keys.filter { it.isFlick }.groupBy { it.t }.values.toList()
        strokes = groups.mapIndexed { i, group ->
            val time = group.first().t
            val before = groups.getOrNull(i-1)?.first()?.t ?: Float.NEGATIVE_INFINITY
            val after = groups.getOrNull(i+1)?.first()?.t ?: Float.POSITIVE_INFINITY
            Stroke(group.sortedBy { it.x }, min(48f, min(time-before,after-time)*.23f))
        }
    }

    internal fun judge(judgments: MutableList<Node>) {
        for (stroke in strokes) {
            val t = stroke.time
            val dt = min(16f,stroke.halfTime*.5f)
            if (!stroke.crosses(at(t-dt),at(t),at(t+dt))) continue
            hits.add(t)
            for (key in stroke.notes) judgments.add(Node(t,key.x))
        }
    }

    fun hitAt(t: Float) = t in hits

    fun at(t: Float): PartyPose {
        var lo = 0
        var hi = strokes.size
        while (lo < hi) {
            val mid = (lo+hi) ushr 1
            if (strokes[mid].end < t) lo = mid+1 else hi = mid
        }
        val next = strokes.getOrNull(lo)
        val prev = strokes.getOrNull(lo-1)
        if (next != null && t >= next.start) {
            val pose = next.poseAt(t)
            return pose.follow(pose.center + next.offset)
        }
        // Dense runs connect directly. As the gap grows, give control back
        // to the normal avoidance path without snapping to it between notes.
        val gap = if (prev != null && next != null) next.start-prev.end else Float.POSITIVE_INFINITY
        val x = guide.x(t)
        val spread = spacing.x(t)
        val base = PartyPose(x-spread,x,x+spread)
        val approach = min(240f,gap*.5f)
        val recovery = when {
            next != null && next.start-t < approach -> next.entry.blend(base,(next.start-t)/approach)
            prev != null && t-prev.end < approach -> prev.exit.blend(base,(t-prev.end)/approach)
            else -> base
        }
        val formation = if (prev == null || next == null || gap >= 400f) recovery else {
            val direct = prev.exit.blend(next.entry,(t-prev.end)/gap)
            direct.blend(recovery,(gap-140f)/260f)
        }
        // Only blend formation and height here. The planned center already
        // connects both swipes, including any dodge or pickup between them.
        return formation.follow(x)
    }

    private fun PartyPose.follow(x: Float): PartyPose {
        val dx = x - center
        val l = left + dx
        val r = right + dx
        val margin = 26f / zoom
        val pan = camera.coerceIn(min(r-margin, l+margin), max(r-margin, l+margin))
        return copy(left = l, center = x, right = r, camera = pan)
    }
}
