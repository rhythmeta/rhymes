package org.rhythmeta.rhymes.preview.ongeki

import org.rhythmeta.rhymes.preview.chuni.ChartCue
import org.rhythmeta.rhymes.preview.chuni.ChartSound
import kotlin.math.roundToLong

/** MU3 cue layers from pack_ongeki_sfx.py. Loop bounds are exclusive, resampled to 48 kHz. */
internal enum class OngekiCue(
    override val index: Int,
    val limit: Int,
    releaseMs: Int,
    val loop: Pair<Int, Int>? = null,
) : ChartCue {
    Tap(1, 2, 30), Ex(2, 1, 400), Wall(3, 2, 500), Flick(4, 2, 300),
    Bell(5, 1, 250), HoldEnd(6, 2, 50), Answer(7, 2, 10), Count(8, 2, 10),
    Graze(9, 1, 250), BeamHit(10, 2, 50),
    HoldLow(11, 6, 500, 98290 to 139422), HoldHigh(12, 6, 500, 93936 to 178256),
    HoldStart(13, 6, 500), HoldSweep(14, 6, 500, 41343 to 66737),
    NoticeStart(15, 3, 200), NoticeLoop(16, 3, 200, 41343 to 66737),
    BeamStart(17, 3, 400), BeamLoop(18, 3, 400, 78991 to 149895),
    Damage(19, 1, 30), StrongDamage(20, 1, 30), DangerDamage(21, 1, 30),
    Impact(22, 2, 50);

    override val looping get() = loop != null
    // The attack layers are finite waves. A seek can still land inside them.
    override val resumeOnSeek get() = looping || this == HoldStart || this == BeamStart || this == NoticeStart
    override val releaseFrames = releaseMs * 48
}

/** Autoplay sound decisions share the field, flick judgments and bullet targets with rendering. */
internal object OngekiSounds {
    private const val FRAME = 800L // 60 Hz at 48 kHz
    private fun at(ms: Float) = (ms.toDouble() * 48).roundToLong()
    private fun guide(ms: Float) = (ms.toDouble() * .06).roundToLong() * FRAME

    fun build(field: OngekiField): List<ChartSound> {
        val events = ArrayList<ChartSound>()
        fun emit(cue: OngekiCue, start: Long, stop: Long = -1L, fade: Int = 0) {
            if (stop != -1L && stop <= start) return
            events.add(ChartSound(start, cue, stop, fade))
        }
        for (click in field.clicks) emit(OngekiCue.Count, guide(click))
        for (key in field.keys) {
            val start = at(key.t)
            if (key.type == "BEL") {
                key.pickupTime?.let { emit(OngekiCue.Bell, at(it)) }
                continue
            }
            emit(OngekiCue.Answer, guide(key.t))
            if (key.isFlick && !field.party.hitAt(key.t)) continue
            emit(when {
                key.isFlick -> OngekiCue.Flick
                key.lane.side != 0 -> OngekiCue.Wall
                else -> OngekiCue.Tap
            }, start)
            // playNoteSE recursively plays the base cue for EX notes. Both
            // CR side tap and CR flick reference the EX tap cue in MU3.acb.
            if (key.type.startsWith('C')) emit(OngekiCue.Ex, start)
            if (key.end <= key.t) continue
            val end = maxOf(start + 1, guide(key.end))
            // Both held-note categories use cue 41. Checkpoints do not retrigger the attack.
            emit(OngekiCue.HoldStart, start, end)
            emit(OngekiCue.HoldLow, start, end)
            emit(OngekiCue.HoldHigh, start, end)
            emit(OngekiCue.HoldSweep, start, end)
            emit(OngekiCue.HoldEnd, end)
            emit(OngekiCue.Answer, end)
        }

        val hits = ArrayList<Pair<Long, OngekiCue>>()
        for (shot in field.shots) {
            val time = at(shot.t)
            if (field.hit(shot)) {
                val voice = when (shot.strength) {
                    "NML" -> OngekiCue.Damage
                    "STR" -> OngekiCue.StrongDamage
                    else -> OngekiCue.DangerDamage
                }
                hits.add(time to voice)
            } else emit(OngekiCue.Graze, time)
        }
        for (beam in field.beams) {
            val start = at(beam.start)
            val end = at(beam.end)
            if (end <= start) continue
            val notice = start - 45 * FRAME
            val fire = start - 10 * FRAME
            emit(OngekiCue.NoticeStart, notice, fire)
            emit(OngekiCue.NoticeLoop, notice, fire)
            emit(OngekiCue.BeamStart, fire, end, (start - fire).toInt())
            emit(OngekiCue.BeamLoop, fire, end, (start - fire).toInt())
            field.beamContacts(beam) { hits.add(at(it) to OngekiCue.BeamHit) }
        }
        // NotesManager suppresses repeat damage for 28.5 game frames.
        var invincibleUntil = 0L
        for ((frame, cue) in hits.sortedBy { it.first }) {
            if (frame <= invincibleUntil) continue
            invincibleUntil = frame + 28 * FRAME + FRAME / 2
            emit(OngekiCue.Impact, frame)
            if (cue == OngekiCue.BeamHit) {
                emit(cue, frame)
                emit(OngekiCue.StrongDamage, frame)
            } else emit(cue, frame)
        }
        return limitVoices(events)
    }

    // Avoid stacking identical samples on chords or dense bullet rows. For
    // simultaneous holds keep the longest span, including when seeking into it.
    private fun limitVoices(events: List<ChartSound>): List<ChartSound> {
        val result = ArrayList<ChartSound>(events.size)
        for ((kind, group) in events.groupBy { it.kind as OngekiCue }) {
            val sorted = group.sortedWith(compareBy<ChartSound> { it.frame }.thenByDescending { it.stopFrame })
                .distinctBy { it.frame }
            for ((i, sound) in sorted.withIndex()) {
                val cut = sorted.getOrNull(i + kind.limit)?.frame
                if (cut != null && (sound.stopFrame < 0 || cut < sound.stopFrame)) {
                    result.add(ChartSound(sound.frame, kind, cut, sound.fadeInFrames))
                } else result.add(sound)
            }
        }
        return result.sortedBy { it.frame }
    }
}
