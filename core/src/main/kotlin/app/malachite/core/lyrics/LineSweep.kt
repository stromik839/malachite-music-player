package app.malachite.core.lyrics

/**
 * "Letter by letter, with a soft edge": the sung colour runs through the line while it is sung.
 *
 * With words timed one by one the edge runs through each word for as long as that word is sung and waits in
 * the pauses between them; else it runs through the whole line at one even pace, so only the time of the line
 * is needed. Within what it runs through its speed never changes: vowels used to get more of the time than
 * consonants and the signs almost none, and since a comma may be as wide as a letter, the edge crept through a
 * held word and then leapt over the last tenth of it. (Songs timed by hand show that the words are met just as
 * well with every letter counted alike.)
 */
object LineSweep {
    /** The line is fully coloured a moment before the next one takes over. */
    private const val DONE_BEFORE_MS = 120L
    /** A word fills in no less than this, however quick: its edge is still seen to pass. */
    private const val WORD_SHORTEST_MS = 90L
    /** Several such words in a row: once the edge is this far behind the singing, each takes only the least of time. */
    private const val LATE_MS = 150L
    private const val WORD_LATE_MS = 25L
    /** A word whose end is not known is not stretched over the pause after it. */
    private const val WORD_MS_PER_LETTER = 180L
    private const val WORD_EXTRA_MS = 300L

    /**
     * Where the edge is: it runs through the characters [from] until [to] and has come [share] (0…1) of the way.
     * All before them is sung, nothing after them is.
     */
    class Edge {
        var from = 0
            private set
        var to = 0
            private set
        var share = 0f
            private set

        internal fun set(a: Int, b: Int, s: Float) { from = a; to = b; share = s.coerceIn(0f, 1f) }
    }

    /**
     * Puts into [into] where the colour is in [text] (the line as shown) at [posMs] on the lyrics' own
     * timeline; [doneMs]: when the line is sung through ([Lyrics.doneMs]).
     */
    fun edge(text: String, line: LyricLine, posMs: Long, doneMs: Long, byWords: Boolean, into: Edge) {
        val n = text.length
        val start = line.words.firstOrNull()?.startMs ?: line.startMs
        if (n == 0 || posMs <= start) return into.set(0, n, 0f)
        if (byWords && line.words.size >= 2 && throughWords(text, line, posMs, doneMs, into)) return
        val end = doneMs - before(doneMs - start)
        into.set(0, n, if (posMs >= end) 1f else (posMs - start).toFloat() / (end - start))
    }

    /** The same as one number: how many characters have their colour, with the fraction of the one at the edge. */
    fun reach(text: String, line: LyricLine, posMs: Long, doneMs: Long, byWords: Boolean = true): Float =
        Edge().also { edge(text, line, posMs, doneMs, byWords, it) }.run { from + (to - from) * share }

    /** How long before its end something of [ms] is coloured through: a quick one has no time to spare. */
    private fun before(ms: Long) = (ms / 5).coerceIn(0L, DONE_BEFORE_MS)

    /**
     * [edge] for a line whose words are timed one by one. What stands between two words is coloured with the
     * word before it. False when the words cannot be found in [text].
     */
    private fun throughWords(text: String, line: LyricLine, posMs: Long, doneMs: Long, into: Edge): Boolean {
        val words = line.words
        val last = words.lastIndex
        val from = IntArray(words.size)
        var at = 0
        for (k in words.indices) {
            val w = words[k].text.trim()
            from[k] = if (w.isEmpty()) at else text.indexOf(w, at, ignoreCase = true)
            if (from[k] < 0) return false
            at = from[k] + w.length
        }
        /** Where word [k] ends, with the signs that follow it but without the space before the next one. */
        fun to(k: Int): Int {
            var e = if (k == last) text.length else from[k + 1]
            while (e > from[k] && text[e - 1].isWhitespace()) e--
            return e
        }
        // when the edge is through with the word before
        var free = Long.MIN_VALUE
        for (k in words.indices) {
            val w = words[k]
            val start = maxOf(w.startMs, free)
            if (posMs < start) { into.set(from[k], from[k], 0f); return true }
            val next = words.getOrNull(k + 1)?.startMs
            var end = minOf(w.endMs ?: (w.startMs + w.text.length * WORD_MS_PER_LETTER + WORD_EXTRA_MS), next ?: Long.MAX_VALUE)
            // a quick word is still seen to pass: it takes a little of the next one's time, the edge catches up there
            end = maxOf(end, start + if (start - w.startMs < LATE_MS) WORD_SHORTEST_MS else WORD_LATE_MS)
            if (k == last) end = minOf(end, doneMs - before(doneMs - start))
            if (posMs < end) { into.set(from[k], to(k), (posMs - start).toFloat() / (end - start)); return true }
            free = end
        }
        into.set(0, text.length, 1f)
        return true
    }

    /**
     * The colour mix (0 waiting … 1 sung) of character [i] of [n] with the edge at [reach],
     * blended over [soft] characters: nothing is coloured at 0, everything at [n].
     */
    fun mix(i: Int, n: Int, reach: Float, soft: Float = 1.6f): Float {
        if (n <= 0) return 0f
        val edge = (0.5f - soft / 2) + (n - 1 + soft) * (reach / n)
        return ((edge - (i + 0.5f)) / soft + 0.5f).coerceIn(0f, 1f)
    }
}
