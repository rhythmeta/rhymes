package org.rhythmeta.rhymes

import kotlin.test.*

class LibraryTest {
    private val mai = Profile("a", "Player", Game.MAIMAI, Server.CN)
    private val chuni = Profile("b", "Player", Game.CHUNITHM, Server.INTL)
    private val library = Library().add(mai).add(chuni)
    private val play = Play(mai.id, "Song", "MAS", "DX", 14.0, false, ResultValue.Mai(100.5), 1)
    private val other = play.copy(profileId = chuni.id, result = ResultValue.Chuni(1_009_000), chartType = "")

    @Test fun lateWriteIsScopedToOriginalProfileAndRestores() {
        val saved = library.record(play).record(other)
        val restored = Library.decode(saved.encode())
        assertEquals(saved, restored)
        assertEquals(chuni, restored.active)
        assertEquals(0.32, restored.best(chuni).rating)
        assertEquals(315.0, restored.select(mai.id).best(mai).rating)
        assertEquals(1, restored.best(mai).old.size)
    }

    @Test fun rejectWrongGameAndUnknownOrDuplicateProfiles() {
        assertFails { library.record(play.copy(profileId = chuni.id)) }
        assertFails { library.select("missing") }
        assertFails { library.add(mai) }
        assertFails { ResultValue.Mai(Double.NaN) }
        assertFails { ResultValue.Chuni(1_010_001) }
    }

    @Test fun keepHistoryButOnlyCountBestPerChart() {
        val saved = library.record(play).record(play.copy(result = ResultValue.Mai(97.0)))
            .record(play.copy(chartType = "标准")).record(play.copy(difficulty = "EXP"))
        assertEquals(4, saved.plays.size)
        assertEquals(945.0, saved.best(mai).rating)
        assertEquals(316, MaiRating.calculate(14.0, 101.0, "app", true))
    }

    @Test fun independentSlotLimits() {
        val plays = (1..60).flatMap { index ->
            listOf(play, other).flatMap { score ->
                listOf(true, false).map { score.copy(title = "$index-$it", isNew = it) }
            }
        }
        val data = library.copy(plays = plays)
        assertEquals(35, data.best(mai).old.size)
        assertEquals(15, data.best(mai).recent.size)
        assertEquals(30, data.best(chuni).old.size)
        assertEquals(20, data.best(chuni).recent.size)
        assertEquals(16.15, data.best(chuni).rating)
    }
}
