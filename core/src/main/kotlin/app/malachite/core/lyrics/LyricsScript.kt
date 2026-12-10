package app.malachite.core.lyrics

/**
 * Lyrics written in another alphabet than the song: «Звезда по имени Солнце» with
 * "I dve tysyachi let voyna…" is a transliteration (or a translation) somebody uploaded, not
 * the words as they are sung. Such text is never put on a song by itself.
 */
object LyricsScript {
    /** The services a text can come from by itself; a text the user typed, synced or fixed is theirs. */
    val FOUND_SOURCES = setOf("LRCLIB", "NetEase", "Genius", "lyrics.ovh")

    /** The text came from one of the services, by itself or picked by hand from their list ("LRCLIB, выбран вручную"). */
    fun fromService(source: String?): Boolean = source != null && source.substringBefore(',').trim() in FOUND_SOURCES

    /** Lines that start this close together are one moment: only one of them can be sung there. */
    private const val SAME_MOMENT_MS = 60L

    private enum class Alphabet { LATIN, OTHER, UNSURE }

    private fun alphabet(text: String): Alphabet {
        val share = latinShare(text, minLetters = 2) ?: return Alphabet.UNSURE
        return when {
            share >= 0.7 -> Alphabet.LATIN
            share <= 0.3 -> Alphabet.OTHER
            else -> Alphabet.UNSURE
        }
    }

    /**
     * Synced lyrics from the services often carry a translation or a transliteration under every
     * line, starting at the very same moment: «Звёзды падают» and "Stars are falling" both at
     * 0:12.34. Only one of two lines that start together can be sung, and the player lit the
     * second one (the translation) all the time the first one was sung: half of the text did not
     * match the song. Of every such moment one line stays: the one in the song's own alphabet,
     * else the first one (the words as sung come first, the translation under them). Two lines in
     * the same alphabet are only taken for a translation when most moments of the song have two.
     */
    fun withoutTranslations(lyrics: Lyrics, title: String, artist: String = ""): Lyrics {
        if (!lyrics.synced || lyrics.lines.size < 2) return lyrics
        val moments = ArrayList<MutableList<LyricLine>>()
        for (line in lyrics.lines) {
            val last = moments.lastOrNull()
            if (last != null && line.startMs - last.first().startMs <= SAME_MOMENT_MS) last += line else moments += mutableListOf(line)
        }
        val shared = moments.count { it.size > 1 }
        if (shared == 0) return lyrics
        // The song's alphabet: a name in Cyrillic, Greek, Japanese… tells it (a name in Latin
        // letters does not: "Zvezda po imeni Solntse" is sung in Russian). Otherwise the lines
        // that have no second one beside them tell it, when there are enough of them.
        val name = latinShare(title, minLetters = 3) ?: latinShare("$title $artist", minLetters = 3)
        val alone = moments.filter { it.size == 1 }.map { alphabet(it[0].text) }.filter { it != Alphabet.UNSURE }
        val song = when {
            name != null && name <= 0.3 -> Alphabet.OTHER
            alone.size >= 3 && alone.count { it == Alphabet.LATIN } * 10 >= alone.size * 7 -> Alphabet.LATIN
            alone.size >= 3 && alone.count { it == Alphabet.OTHER } * 10 >= alone.size * 7 -> Alphabet.OTHER
            else -> null
        }
        val everywhere = shared >= 3 && shared * 2 >= moments.size
        val out = ArrayList<LyricLine>(lyrics.lines.size)
        for (m in moments) {
            if (m.size == 1) { out += m[0]; continue }
            val kinds = m.map { alphabet(it.text) }
            val twoAlphabets = Alphabet.LATIN in kinds && Alphabet.OTHER in kinds
            when {
                twoAlphabets -> out += m.firstOrNull { song != null && alphabet(it.text) == song } ?: m.first()
                everywhere -> out += m.first()
                // two lines together now and then (two voices?): kept as they were
                else -> out += m
            }
        }
        return if (out.size == lyrics.lines.size) lyrics else lyrics.copy(lines = out)
    }

    /** Share of Latin letters among the letters of [text], or null when it has fewer than [minLetters] letters. */
    fun latinShare(text: String, minLetters: Int = 1): Double? {
        var latin = 0
        var all = 0
        for (c in text) {
            if (!c.isLetter()) continue
            all++
            if (c in 'a'..'z' || c in 'A'..'Z' || c in 'À'..'ɏ') latin++
        }
        return if (all < minLetters) null else latin.toDouble() / all
    }

    /**
     * The song is named in another alphabet (Cyrillic, Greek, Japanese…) and the text is all in
     * Latin letters. A song named in Latin letters is not judged: "Zvezda po imeni Solntse" is
     * often a Russian song with Russian words.
     */
    fun foreignLetters(title: String, artist: String, lyrics: Lyrics): Boolean {
        if (lyrics.lines.isEmpty()) return false
        // the title tells the language; a title without words ("45") – together with the artist
        val name = latinShare(title, minLetters = 3) ?: latinShare("$title $artist", minLetters = 3) ?: return false
        if (name > 0.3) return false
        val text = latinShare(lyrics.plainText, minLetters = 40) ?: return false
        return text >= 0.85
    }
}
