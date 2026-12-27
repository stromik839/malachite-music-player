package app.malachite.core.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Where the music plays with no words, the lyrics show a note. */
class PauseTest {
    private fun l(vararg lines: LyricLine) = Lyrics(lines.toList(), synced = true)

    @Test
    fun aLongIntroIsAPause() {
        val ly = l(LyricLine(12_000, null, "Первая строка"), LyricLine(15_000, null, "Вторая"))
        assertEquals(listOf(Pause(-1, 0, 12_000)), ly.pauses())
    }

    @Test
    fun aShortIntroIsNot() {
        assertEquals(emptyList(), l(LyricLine(3_000, null, "a"), LyricLine(5_000, null, "b")).pauses())
    }

    @Test
    fun aKnownEndNeedsAShorterBreak() {
        // the line ends at 4 s (blank LRC line), the next starts at 10 s: 6 s of music
        val ly = l(LyricLine(1_000, 4_000, "Строка"), LyricLine(10_000, null, "Дальше"))
        assertEquals(listOf(Pause(0, 4_000, 10_000)), ly.pauses())
    }

    @Test
    fun aGuessedEndNeedsALongerBreak() {
        // 20 letters: about 1.5 s; the next line 6 s later is not enough without a known end
        val short = l(LyricLine(1_000, null, "Двадцать букв ровно."), LyricLine(8_000, null, "b"))
        assertEquals(emptyList(), short.pauses())
        val long = l(LyricLine(1_000, null, "Двадцать букв ровно."), LyricLine(12_000, null, "b"))
        assertEquals(listOf(Pause(0, 2_500, 12_000)), long.pauses())
    }

    @Test
    fun theLastWordGivesTheEnd() {
        val ly = l(
            LyricLine(1_000, null, "раз два", listOf(LyricWord(1_000, 1_400, "раз"), LyricWord(1_400, 2_000, "два"))),
            LyricLine(8_000, null, "дальше"),
        )
        assertEquals(listOf(Pause(0, 2_000, 8_000)), ly.pauses())
    }

    @Test
    fun theNoteShowsAfterABreathAndGoesBeforeTheNextLine() {
        val ly = l(LyricLine(1_000, 4_000, "Строка"), LyricLine(10_000, null, "Дальше"))
        val ps = ly.pauses()
        assertNull(ly.pauseAt(4_500, ps, 400)) // a breath, not yet a break
        assertEquals(0, ly.pauseAt(6_000, ps, 400)?.after)
        assertNull(ly.pauseAt(9_700, ps, 400)) // the next line is already on its way
    }

    @Test
    fun aNoteThatIsAlwaysThereFillsFromTheFirstMoment() {
        val ly = l(LyricLine(1_000, 4_000, "Строка"), LyricLine(10_000, null, "Дальше"))
        assertEquals(0, ly.pauseAt(4_100, ly.pauses(), 400, appearMs = 0)?.after)
    }

    @Test
    fun theOffsetMovesTheNoteWithTheText() {
        val ly = l(LyricLine(1_000, 4_000, "Строка"), LyricLine(10_000, null, "Дальше")).withOffset(2_000)
        assertNull(ly.pauseAt(6_000, ly.pauses(), 400))
        assertEquals(0, ly.pauseAt(8_000, ly.pauses(), 400)?.after)
    }

    @Test
    fun aWrittenNoteGivesWayToTheDrawnOne() {
        // the line would seem to end at 2.5 s by its letters; the written note says 4 s
        val ly = l(LyricLine(1_000, null, "Двадцать букв ровно."), LyricLine(4_000, null, "♪"), LyricLine(9_000, null, "Дальше"))
        val shown = ly.withoutPauseLines()
        assertEquals(listOf("Двадцать букв ровно.", "Дальше"), shown.lines.map { it.text })
        assertEquals(listOf(Pause(0, 4_000, 9_000)), shown.pauses())
    }

    @Test
    fun aWrittenNoteBeforeTheFirstWordsIsTheIntro() {
        val ly = l(LyricLine(0, null, "♪"), LyricLine(12_000, null, "Первая"), LyricLine(14_000, null, "Вторая"))
        val shown = ly.withoutPauseLines()
        assertEquals(listOf("Первая", "Вторая"), shown.lines.map { it.text })
        assertEquals(listOf(Pause(-1, 0, 12_000)), shown.pauses())
    }

    @Test
    fun aTextWithoutWrittenNotesStaysTheSame() {
        val ly = l(LyricLine(1_000, 4_000, "Строка"), LyricLine(10_000, null, "Дальше"))
        assertEquals(ly, ly.withoutPauseLines())
    }
}
