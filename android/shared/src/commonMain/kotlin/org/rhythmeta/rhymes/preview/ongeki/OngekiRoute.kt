package org.rhythmeta.rhymes.preview.ongeki

import kotlin.math.*

/** Plan the fader on the chart clock. No route decisions depend on playback FPS or seeking. */
internal class OngekiRoute(private val field: OngekiField, duration: Float) {
    private val party = field.party
    private val steps: List<Step>
    private val parents: ByteArray
    private val frame = 1000f / 60
    private val bellRadius = 10.6f

    private class Barrier(val x: Float, val radius: Float, val previous: Float?)
    private class Target(val x: Float, val radius: Float)
    private class Step(val t: Float, val left: Float, val right: Float, val stroke: OngekiParty.Stroke?) {
        val hazards = ArrayList<Barrier>()
        val targets = ArrayList<Target>()
        // During a flick each state is a translation of the entire three-person stroke.
        val origin = stroke?.poseAt(t)?.center ?: 0f
        val range = stroke?.shift ?: 48
        var x = 0f
        var spread = 7f
    }

    init {
        // Include the exact endpoints of every swept collision and gesture. A short
        // laser or a row between two display frames must not disappear from the plan.
        val times = mutableSetOf(0f, duration)
        for (shot in field.shots) {
            times.add(shot.t)
            times.add(max(0f, shot.t - frame))
        }
        for (beam in field.beams) {
            times.add(max(0f, beam.start - frame))
            for (node in beam.nodes) times.add(node.t)
        }
        for (bell in field.bells) times.add(bell.t)
        for (stroke in party.strokes) {
            times.add(stroke.start)
            times.add(stroke.time)
            times.add(stroke.end)
        }
        for (wall in field.lanes) if (wall.side != 0) {
            for (node in wall.nodes) times.add(node.t)
        }
        val knots = times.filter { it in 0f..duration }.sorted()
        val samples = ArrayList<Step>()
        var index = 0
        fun append(t: Float) {
            while (index < party.strokes.size && party.strokes[index].end < t) index++
            val stroke = party.strokes.getOrNull(index)?.takeIf { it.start <= t }
            // Some sections close both walls off screen between short playable
            // islands. Stay on the fader and prepare for the next island.
            val left = max(-24f, field.edge(t, -1))
            val right = min(24f, field.edge(t, 1))
            samples.add(if (left < right) Step(t, left, right, stroke)
                else Step(t, -24f, 24f, stroke))
        }
        append(0f)
        for (i in 1..knots.lastIndex) {
            val a = knots[i - 1]
            val span = knots[i] - a
            val count = ceil(span / frame).toInt()
            for (j in 1 until count) append(a + span * j / count)
            append(knots[i])
        }
        steps = samples
        parents = ByteArray(steps.size * 97)
    }

    private fun index(t: Float) = steps.binarySearchBy(t) { it.t }.let {
        if (it >= 0) it else (-it - 1).coerceAtMost(steps.lastIndex)
    }

    private fun target(x: Float, t: Float, flight: Flight?) =
        if (flight?.aimed == true && party.guide.nodes.isNotEmpty()) field.impact(x, t, flight) else x

    fun plan() {
        val aimed = field.shots.any { it.flight.aimed } || field.bells.any { it.flight?.aimed == true }
        // Re-evaluate player-targeted palettes against the preceding route. Keep
        // the best resolved pass if following the fader would cause oscillation.
        val pickups = field.bells.map { index(it.t) }.toIntArray()
        var best = Int.MAX_VALUE
        var bestPath: List<Node>? = null
        var bestSpacing: List<Node>? = null
        var offsets = FloatArray(0)
        for (pass in 0 until if (aimed) 4 else 2) {
            prepare(pickups)
            solve()
            smooth()
            val missed = field.bells.indices.filter { pickup(field.bells[it]) == null }
            var collisions = field.shots.count { field.hit(it) }
            for (beam in field.beams) field.beamContacts(beam) { collisions++ }
            val score = collisions * 4 + missed.size
            if (score <= best) {
                best = score
                bestPath = party.guide.nodes.toList()
                bestSpacing = party.spacing.nodes.toList()
                offsets = FloatArray(party.strokes.size) { party.strokes[it].offset }
            }
            if (missed.isEmpty() && (!aimed || (pass > 0 && collisions == 0))) break
            for (id in missed) {
                val bell = field.bells[id]
                // A blocked center beat can still be collected earlier or slightly later.
                val x = target(bell.x, bell.t, bell.flight)
                val window = index(bell.t - 9 * frame)..index(bell.t + 4 * frame)
                pickups[id] = window.filter { steps[it].t <= bell.t + 4 * frame }.minByOrNull {
                    val s = steps[it]
                    val r = reach(bell, s)
                    val dx = abs(x - s.x)
                    val obstruction = s.hazards.maxOfOrNull { h -> h.radius + 1 - abs(h.x - x) } ?: 0f
                    max(0f, dx - r) + .15f * dx + max(0f, obstruction) + .25f * abs(s.t - bell.t) / frame
                } ?: index(bell.t)
            }
        }
        party.guide.nodes.apply { clear(); addAll(requireNotNull(bestPath)) }
        party.spacing.nodes.apply { clear(); addAll(requireNotNull(bestSpacing)) }
        party.strokes.forEachIndexed { i, stroke -> stroke.offset = offsets[i] }
        for (bell in field.bells) bell.pickupTime = pickup(bell)
    }

    private fun reach(bell: Key, s: Step): Float {
        val dy = (s.t - bell.t) / (10 * frame)
        return bellRadius * sqrt(max(0f, 1 - dy * dy))
    }

    private fun prepare(pickups: IntArray) {
        for (s in steps) {
            s.hazards.clear()
            s.targets.clear()
        }
        for (shot in field.shots) {
            val x = target(shot.x, shot.t, shot.flight) + shot.jitter
            val first = index(shot.t - frame)
            for (i in first..index(shot.t)) {
                steps[i].hazards.add(Barrier(x, shot.radius, if (i == first) null else x))
            }
        }
        for (beam in field.beams) {
            var previous: Float? = null
            for (i in index(beam.start - frame) until index(beam.end)) {
                val x = beam.x(max(beam.start, steps[i].t))
                steps[i].hazards.add(Barrier(x, beam.width / 2, previous))
                previous = x
            }
        }
        for ((id, bell) in field.bells.withIndex()) {
            val s = steps[pickups[id]]
            s.targets.add(Target(target(bell.x, bell.t, bell.flight), reach(bell, s)))
        }
    }

    private fun solve() {
        var last = FloatArray(97) { abs(it - 48) * .1f }
        var next = FloatArray(97)
        for ((n, s) in steps.withIndex()) {
            val prev = steps.getOrNull(n - 1)
            val dt = if (prev == null) 1f else ((s.t - prev.t) / frame).coerceAtLeast(.05f)
            val locked = s.stroke != null && s.stroke === prev?.stroke
            val limit = prev?.range ?: 48
            val origin = prev?.origin ?: 0f
            val reach = ceil(3.5f * dt).toInt()
            var minimum = Float.POSITIVE_INFINITY
            for (i in -s.range..s.range) {
                val x = s.origin + i
                var clearance = min(x - s.left, s.right - x)
                var cost = max(0f, -clearance) * 2000f
                var low = -Float.MAX_VALUE
                var high = Float.MAX_VALUE
                for (h in s.hazards) {
                    val d = abs(x - h.x) - h.radius
                    clearance = min(clearance, d)
                    if (d <= 0f) cost += 20000f - d * 100f
                    val old = h.previous ?: continue
                    if (x < h.x) high = min(high, old - h.radius)
                    else low = max(low, old + h.radius)
                }
                // Reward actual room on BOTH sides up to the normal formation's
                // half-width. A barely passable slit is not equivalent to an open lane.
                if (s.hazards.isNotEmpty()) {
                    val shortfall = (8f - clearance).coerceIn(0f, 8f)
                    cost += .65f * shortfall * shortfall
                }
                for (b in s.targets) {
                    val d = abs(x - b.x)
                    if (d > b.radius) cost += 3000f + 10f * (d - b.radius)
                    cost += .12f * d * d
                }
                cost += dt * (.02f * abs(x - (s.left + s.right) / 2) + if (s.stroke != null) .2f * abs(i) else 0f)
                val middle = (x - origin).roundToInt().coerceIn(-limit, limit)
                val from = if (locked) i else max(-limit, middle - reach)
                val to = if (locked) i else min(limit, middle + reach)
                var best = Float.POSITIVE_INFINITY
                var parent = middle
                for (j in from..to) {
                    val oldX = origin + j
                    val dx = x - oldX
                    // Dense swipes may require extra speed, but leaving a stroke
                    // must not create a cheap jump to the other side of the field.
                    val excess = max(0f, abs(dx) - reach)
                    val speedCost = (.23f * dx * dx + 12f * excess * excess) / dt
                    val crossing = if (oldX <= low || oldX >= high) 20000f else 0f
                    val total = last[j + 48] + speedCost + crossing
                    if (total < best) {
                        best = total
                        parent = j
                    }
                }
                next[i + 48] = best + cost
                minimum = min(minimum, next[i + 48])
                parents[n * 97 + i + 48] = parent.toByte()
            }
            for (i in -s.range..s.range) next[i + 48] -= minimum
            val tmp = last
            last = next
            next = tmp
        }
        val range = steps.last().range
        var state = (-range..range).minBy { last[it + 48] }
        for (n in steps.indices.reversed()) {
            val s = steps[n]
            s.x = s.origin + state
            s.stroke?.offset = state.toFloat()
            state = parents[n * 97 + state + 48].toInt()
        }
    }

    private fun smooth() {
        val raw = Lane("route")
        for (s in steps) raw.nodes.add(Node(s.t, s.x))
        val guide = party.guide.nodes
        guide.clear()
        for (s in steps) {
            var lo = s.left
            var hi = s.right
            for (h in s.hazards) {
                if (s.x < h.x) hi = min(hi, h.x - h.radius - .5f)
                else lo = max(lo, h.x + h.radius + .5f)
            }
            val safeLeft = lo
            val safeRight = hi
            for (b in s.targets) if (abs(s.x - b.x) <= b.radius) {
                lo = max(lo, b.x - b.radius)
                hi = min(hi, b.x + b.radius)
            }
            // Project the time-weighted smoothing back into the chosen opening.
            var x = s.x
            if (s.stroke == null && lo <= hi) {
                var sum = 5 * x
                for (j in 1..4) sum += (5 - j) * (raw.x(s.t - frame * j) + raw.x(s.t + frame * j))
                x = (sum / 25).coerceIn(s.x - 1.5f, s.x + 1.5f).coerceIn(lo, hi)
            }
            guide.add(Node(s.t, x))
            s.spread = (min(x - safeLeft, safeRight - x) - .6f).coerceIn(3f, 7f)
        }
        // Tuck the outside members in before a narrow passage, then ease them back out.
        for (i in 1..steps.lastIndex) {
            val s = steps[i]
            val a = steps[i - 1]
            s.spread = min(s.spread, a.spread + .022f * (s.t - a.t))
        }
        for (i in steps.lastIndex - 1 downTo 0) {
            val s = steps[i]
            val b = steps[i + 1]
            s.spread = min(s.spread, b.spread + .03f * (b.t - s.t))
        }
        party.spacing.nodes.clear()
        for (s in steps) party.spacing.nodes.add(Node(s.t, s.spread))
    }

    // BellNoteCoreBase checks the swept fader segment against an ellipse in
    // position/time space, from ten frames early to four frames late.
    private fun pickup(bell: Key): Float? {
        val x = target(bell.x, bell.t, bell.flight)
        var dx = (party.at(bell.t - 10 * frame).center - x) / bellRadius
        for (j in -9..4) {
            val t = bell.t + j * frame
            val next = (party.at(t).center - x) / bellRadius
            val vx = next - dx
            val dy = (j - 1) * .1f
            val u = (-(dx * vx + dy * .1f) / (vx * vx + .01f)).coerceIn(0f, 1f)
            val a = dx + u * vx
            val b = dy + u * .1f
            if (a*a + b*b <= 1f) return max(bell.t, t)
            dx = next
        }
        return null
    }
}
