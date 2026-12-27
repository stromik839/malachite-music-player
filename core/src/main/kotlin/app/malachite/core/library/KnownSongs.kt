package app.malachite.core.library

import app.malachite.core.audio.AudioPayload
import app.malachite.core.text.TextFold
import java.io.File
import kotlin.math.abs

/**
 * Which songs the library has already. A song sent to a messenger comes back to the phone as a
 * download, a song is downloaded a second time: such a copy is not a new song and is not added.
 *
 * Told by the name (artist and title in any letters, and the same length) or, whatever the file is
 * called, by the sound itself: the bytes of the music without the tags and the cover around it.
 */
class KnownSongs(private val root: File, tracks: List<TrackInfo> = emptyList()) {
    private val byName = HashMap<String, MutableList<TrackInfo>>()
    private val bySecond = HashMap<Long, MutableList<TrackInfo>>()
    private val prints = HashMap<String, String?>()

    init { tracks.forEach(::add) }

    fun add(t: TrackInfo) {
        // without a length nothing can be compared
        if (t.durationMs <= 0) return
        nameKey(t)?.let { byName.getOrPut(it) { ArrayList(1) } += t }
        bySecond.getOrPut(t.durationMs / 1000) { ArrayList(4) } += t
    }

    /** The song of the library that [t], found in [file], is a copy of; null when it is a new one. */
    fun twinOf(file: File, t: TrackInfo): TrackInfo? {
        if (t.durationMs <= 0) return null
        nameKey(t)?.let { byName[it] }?.firstOrNull { abs(it.durationMs - t.durationMs) <= SAME_SONG_MS }?.let { return it }
        // under another name: only songs of the same format and exactly as long are read through
        val second = t.durationMs / 1000
        val near = (second - 1..second + 1).flatMap { bySecond[it].orEmpty() }
            .filter { it.format == t.format && abs(it.durationMs - t.durationMs) <= SAME_SOUND_MS }
        if (near.isEmpty()) return null
        val sound = printOf(file) ?: return null
        return near.firstOrNull { k -> prints.getOrPut(k.path) { printOf(File(root, k.path)) } == sound }
    }

    private fun printOf(f: File): String? = if (f.isFile) runCatching { AudioPayload.fingerprint(f) }.getOrNull() else null

    /** Null when the song does not say who sings it: "Track 01" is the name of a thousand songs. */
    private fun nameKey(t: TrackInfo): String? {
        val artist = TextFold.strictKey(t.displayArtist)
        val title = TextFold.strictKey(t.title)
        return if (artist.isEmpty() || title.isEmpty()) null else "$artist|$title"
    }

    private companion object {
        /** Two files of one song differ by a moment of silence at an end; a live or an extended version by more. */
        const val SAME_SONG_MS = 2_500L
        const val SAME_SOUND_MS = 400L
    }
}
