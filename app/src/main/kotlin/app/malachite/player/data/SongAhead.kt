package app.malachite.player.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.malachite.core.library.TrackUserData
import app.malachite.core.lyrics.BestMoment
import app.malachite.core.lyrics.Lyrics

/**
 * The words of a song and the best moment found in them, read ahead for the song playing and those "next" and
 * "previous" lead to (with their covers and colours, see [CoverPrefetch]). So everything of the next song is there
 * when it comes on: read only then, the words came a few frames after the name and the cover, and the song screen
 * was put together twice in the middle of its change.
 */
object SongAhead {
    /** What was read of a song; it holds as long as the song has the same words with the same timing. */
    class Ready internal constructor(val lyrics: Lyrics?, val chorus: Long?, private val of: TrackUserData?) {
        internal fun fits(u: TrackUserData) = of != null && of.lyricsId == u.lyricsId && of.lyricsOffsetMs == u.lyricsOffsetMs &&
            of.lyricsTempo == u.lyricsTempo && of.lyricsSource == u.lyricsSource
    }

    /** Grows when words are saved over others: whoever shows a song's words reads them again. */
    var revision by mutableIntStateOf(0)
        private set

    private const val KEPT = 6
    private val kept = object : LinkedHashMap<String, Ready>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ready>?) = size > KEPT
    }

    /** What is known of the song [path] already (nothing is read here). */
    fun ready(path: String): Ready? {
        val u = app.malachite.player.MalachiteApp.graph.library.data.value.user(path)
        if (u.lyricsId == null) return NOTHING
        return synchronized(kept) { kept[path] }?.takeIf { it.fits(u) }
    }

    /** The same, read from the file where it is not known yet. Not on the main thread. */
    fun read(path: String): Ready {
        val library = app.malachite.player.MalachiteApp.graph.library
        ready(path)?.let { return it }
        val u = library.data.value.user(path)
        val words = runCatching { library.loadLyrics(u) }.getOrNull()
        val made = Ready(words, words?.let { runCatching { BestMoment.guess(it) }.getOrNull() }, u)
        // (a file that could not be read this time is asked for again the next one)
        if (words != null) synchronized(kept) { kept[path] = made }
        return made
    }

    /** The words of [path] – null: of any song, by healing or from a backup – were saved anew or deleted. */
    fun forget(path: String?) {
        synchronized(kept) { if (path == null) kept.clear() else kept.remove(path) }
        revision++
    }

    private val NOTHING = Ready(null, null, null)
}
