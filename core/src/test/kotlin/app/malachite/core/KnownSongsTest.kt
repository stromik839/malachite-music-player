package app.malachite.core

import app.malachite.core.library.KnownSongs
import app.malachite.core.library.LibraryScanner
import app.malachite.core.library.TrackInfo
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A copy of a song the library has already is not a new song. */
class KnownSongsTest {
    private lateinit var root: File
    private lateinit var outside: File

    @BeforeTest fun setUp() {
        root = Files.createTempDirectory("known").toFile()
        outside = Files.createTempDirectory("download").toFile()
    }

    @AfterTest fun tearDown() { root.deleteRecursively(); outside.deleteRecursively() }

    private fun put(fixture: String, to: File): File = to.also { f ->
        f.parentFile.mkdirs()
        javaClass.getResourceAsStream("/audio/$fixture")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
    }

    private fun library(): List<TrackInfo> = LibraryScanner(root).scan(emptyList())

    @Test
    fun theSameSoundUnderAnotherNameIsKnown() {
        put("sine.mp3", File(root, "Artist/Album/Song.mp3"))
        val known = KnownSongs(root, library())
        val sent = put("sine.mp3", File(outside, "file_12345.mp3"))
        // a messenger's file with no names in it
        val asFound = library().single().copy(path = sent.name, title = "", artist = "", albumArtist = "")
        assertEquals("Artist/Album/Song.mp3", known.twinOf(sent, asFound)?.path)
    }

    @Test
    fun theSameNameAndLengthIsKnownInAnyLetters() {
        val known = KnownSongs(root, listOf(TrackInfo("К/А/1.mp3", title = "Группа крови", artist = "Кино", durationMs = 285_000, format = "MP3")))
        val copy = TrackInfo("x.m4a", title = "Gruppa krovi", artist = "KINO", durationMs = 286_400, format = "M4A")
        assertEquals("К/А/1.mp3", known.twinOf(File(outside, "x.m4a"), copy)?.path)
    }

    @Test
    fun anotherVersionOrAnUnnamedSongIsNew() {
        val known = KnownSongs(
            root,
            listOf(
                TrackInfo("a.mp3", title = "Song", artist = "Band", durationMs = 200_000, format = "MP3"),
                TrackInfo("b.mp3", title = "Track 01", artist = "", durationMs = 100_000, format = "MP3"),
            ),
        )
        // the extended version is a minute longer
        assertNull(known.twinOf(File(outside, "y.mp3"), TrackInfo("y.mp3", title = "Song", artist = "Band", durationMs = 260_000, format = "MP3")))
        assertNull(known.twinOf(File(outside, "z.mp3"), TrackInfo("z.mp3", title = "Track 01", artist = "", durationMs = 100_000, format = "MP3")))
    }

    @Test
    fun aSongAddedMeanwhileIsKnownToo() {
        val known = KnownSongs(root)
        val t = TrackInfo("n.mp3", title = "New", artist = "One", durationMs = 60_000, format = "MP3")
        assertNull(known.twinOf(File(outside, "n.mp3"), t))
        known.add(t.copy(path = "One/New.mp3"))
        assertEquals("One/New.mp3", known.twinOf(File(outside, "n (1).mp3"), t)?.path)
    }
}
