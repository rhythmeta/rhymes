package org.rhythmeta.rhymes.preview.chuni

// Adapt just the timing and input events for the shared Vorbis mixer,
// density graph and transport. The renderer receives the original OGKR.
internal fun ogkrTimeline(source: String, title: String, artist: String, level: String, id: Int): PreviewChart {
    val rows = source.removePrefix("\uFEFF").lineSequence().map { it.trim().split('\t') }.toList()
    val resolution = rows.first { it.first() == "TRESOLUTION" }[1].toInt()
    require(resolution > 0)
    val bpm = rows.first { it.first() == "BPM_DEF" }[1]
    val meter = rows.firstOrNull { it.first() == "MET_DEF" }
    val timing = mutableListOf(
        C2sRow(listOf("BPM", "0", "0", bpm), resolution),
        C2sRow(listOf("MET", "0", "0", meter?.get(2) ?: "4", meter?.get(1) ?: "4"), resolution)
    )
    for (row in rows) when (row.first()) {
        "BPM" -> timing.add(C2sRow(row, resolution))
        "MET" ->
            timing.add(C2sRow(listOf("MET", row[1], row[2], row[4], row[3]), resolution))
    }
    val timeline = Timeline(timing.associateBy { it.name to (it.int(1)*resolution + it.int(2)) }.values.toList(), resolution)
    fun point(row: List<String>, i: Int): ChartPoint {
        val tick = row[i].toInt() * resolution + row[i+1].toInt()
        val x = ((row[i+2].toFloat() + 24) / 3).coerceIn(0f, 15f)
        return ChartPoint(timeline.timeAt(tick), x, x+1, tick = tick)
    }
    val notes = rows.mapNotNull { row ->
        val kind = when (row.first()) {
            "TAP", "CTP" -> NoteKind.Tap
            "HLD", "CHD" -> NoteKind.Hold
            "FLK", "CFK" -> NoteKind.Flick
            "BEL" -> NoteKind.Mine
            else -> return@mapNotNull null
        }
        val points = when (kind) {
            NoteKind.Hold -> listOf(point(row,2), point(row,6))
            NoteKind.Tap -> listOf(point(row,2))
            else -> listOf(point(row,1))
        }
        ChartNote(kind, points, ex = row.first().startsWith("C"))
    }.sortedBy { it.points.first().ms }
    if (notes.isEmpty()) throw ChartUnavailable()
    // Bell positions can extend the chart, but never emit tap judgments or hit sounds.
    val inputs = notes.filter { it.kind != NoteKind.Mine }
    val judgments = inputs.flatMap { note ->
        note.points.mapIndexed { i, p -> ChartJudgment(note,p,i==0,false) }
    }.sortedBy { it.step }
    val lastHazard = rows.maxOf { row ->
        when (row.first()) {
            "BME", "OBE", "BLT" -> timeline.timeAt(row[2].toInt() * resolution + row[3].toInt())
            else -> 0f
        }
    }
    return PreviewChart(title, artist, level, 0, judgments, id, notes, timeline, inputs, null, "", lastHazard)
}
