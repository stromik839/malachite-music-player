package app.malachite.core

import app.malachite.core.lyrics.LineSweep
import app.malachite.core.lyrics.LyricLine
import app.malachite.core.lyrics.LyricWord
import app.malachite.core.lyrics.Lyrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LineSweepTest {
    private val text = "Делать по миллиону в день было бы разумно"
    private val line = LyricLine(startMs = 10_000, text = text)

    @Test
    fun nothingBeforeTheLineEverythingAtItsEnd() {
        assertEquals(0f, LineSweep.reach(text, line, 9_000, 13_900))
        assertEquals(text.length.toFloat(), LineSweep.reach(text, line, 13_900, 13_900))
    }

    private val timed = line.copy(
        words = listOf(
            LyricWord(10_000, 10_100, "Делать"), LyricWord(10_100, 10_150, "по"), LyricWord(10_150, 13_000, "миллиону"),
            LyricWord(13_000, 13_050, "в"), LyricWord(13_050, 13_100, "день"), LyricWord(13_100, 13_150, "было"),
            LyricWord(13_150, 13_200, "бы"), LyricWord(13_200, 13_800, "разумно"),
        ),
    )

    @Test
    fun anEvenPaceWhenAskedWhateverTheWordsSay() {
        // a quickly sung word and a held one: with the even pace the edge does not jump with them
        val steps = (10_000L..13_600L step 300).map { LineSweep.reach(text, timed, it, 13_900, byWords = false) }
        val moves = steps.zipWithNext { a, b -> b - a }
        // every 0.3 s the edge moves by the same number of letters
        assertTrue(moves.max() - moves.min() < 0.01f, moves.toString())
    }

    @Test
    fun eachTimedWordFillsAtItsOwnPace() {
        val from = text.indexOf("миллиону")
        val to = from + "миллиону".length
        // the two quick words are done almost at once
        assertTrue(LineSweep.reach(text, timed, 10_200, 13_900) >= from, "quick words")
        // the held word fills slowly over its 2.85 s: half way through it, the edge is in its middle
        val mid = LineSweep.reach(text, timed, 11_575, 13_900)
        assertTrue(mid > from + 2 && mid < to - 2, "held word: $mid of $from..$to")
        // the edge never goes back
        val steps = (10_000L..13_900L step 50).map { LineSweep.reach(text, timed, it, 13_900) }
        assertTrue(steps.zipWithNext().all { (a, b) -> b >= a }, steps.toString())
        // and the line is full by its end
        assertEquals(text.length.toFloat(), LineSweep.reach(text, timed, 13_900, 13_900))
    }

    @Test
    fun wordsOfOneMomentGoOneAfterAnother() {
        // three words with one time: they were coloured in one leap
        val l = LyricLine(0, 2_000, "раз два три четыре", listOf(LyricWord(0, 0, "раз"), LyricWord(0, 0, "два"), LyricWord(0, 0, "три"), LyricWord(600, 2_000, "четыре")))
        val steps = (0L..600L step 10).map { LineSweep.reach(l.text, l, it, 2_000) }
        assertTrue(steps.zipWithNext { a, b -> b - a }.all { it in 0f..1.7f }, steps.toString())
        assertTrue(steps.last() >= 12f, steps.toString())
    }

    @Test
    fun aPauseBetweenWordsHoldsTheEdge() {
        val words = LyricLine(
            startMs = 0, text = "раз два",
            words = listOf(LyricWord(0, 400, "раз"), LyricWord(2_000, 2_400, "два")),
        )
        // after the first word and before the second: the first word and the space are coloured, no more
        assertEquals(4f, LineSweep.reach("раз два", words, 1_000, 4_900))
        assertEquals(4f, LineSweep.reach("раз два", words, 1_900, 4_900))
        assertTrue(LineSweep.reach("раз два", words, 2_200, 4_900) in 4.5f..6.9f)
    }

    @Test
    fun aLongPauseAfterTheLineDoesNotStretchIt() {
        // the next line comes 30 seconds later (a solo): the line is still sung through at a normal
        // pace (about 4.5 s for these 41 letters), not spread over the 30 s
        val done = Lyrics(listOf(line, LyricLine(40_000, null, "Дальше")), synced = true).doneMs(0, 400)
        assertTrue(done in 13_000L..16_000L, "$done")
        assertEquals(text.length.toFloat(), LineSweep.reach(text, line, done, done))
    }

    @Test
    fun aSignAtTheEndOfAHeldWordIsNotLeaptOver() {
        // the comma is as wide as a letter in many fonts: with almost no time of its own the last tenth of
        // the word was coloured in one leap
        val held = LyricLine(0, 6_000, "И закружатся.", listOf(LyricWord(0, 300, "И"), LyricWord(400, 6_000, "закружатся.")))
        val steps = (400L..5_900L step 50).map { LineSweep.reach(held.text, held, it, 6_000) }
        val moves = steps.zipWithNext { a, b -> b - a }.filter { it > 0f }
        assertTrue(moves.max() < 0.2f, "the edge leaps: ${moves.max()}")
    }

    @Test
    fun everyLineIsColouredThroughBeforeItIsLeft() {
        // lines timed one by one, the third one before a long break: its note took over with half of it coloured
        val l = Lyrics(
            listOf(0L to "Первая строка этой песни", 3_000L to "Вторая строка этой песни", 6_000L to "Третья строка подлиннее всех остальных", 30_000L to "Четвёртая", 33_000L to "Пятая строка", 36_000L to "Конец")
                .map { (t, w) -> LyricLine(t, null, w) },
            synced = true,
        )
        val pauses = l.pauses()
        assertEquals(1, pauses.size)
        for (i in l.lines.indices) {
            val line = l.lines[i]
            val left = (line.startMs..line.startMs + 40_000).first { l.activeLineAhead(it, 360) != i || l.pauseAt(it, pauses, 360, 250) != null || it >= line.startMs + 39_000 }
            assertEquals(line.text.length.toFloat(), LineSweep.reach(line.text, line, left, l.doneMs(i, 360)), "line $i")
        }
    }

    @Test
    fun theEdgeBlendsOverAboutOneLetter() {
        val n = 10
        assertEquals(0f, LineSweep.mix(0, n, 0f))
        assertEquals(1f, LineSweep.mix(n - 1, n, n.toFloat()))
        val mid = (0 until n).map { LineSweep.mix(it, n, 5f) }
        assertEquals(1f, mid.first())
        assertEquals(0f, mid.last())
        assertTrue(mid.zipWithNext().all { (a, b) -> b <= a })
    }
}
