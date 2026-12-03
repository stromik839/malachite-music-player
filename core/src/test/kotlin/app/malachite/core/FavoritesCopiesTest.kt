package app.malachite.core

import app.malachite.core.library.FavoritesCopies
import app.malachite.core.library.FavoritesCopies.Copy
import app.malachite.core.library.FavoritesCopies.Manifest
import app.malachite.core.library.FavoritesCopies.Song
import app.malachite.core.library.FavoritesCopies.Step
import app.malachite.core.library.LibraryLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FavoritesCopiesTest {
    private fun song(path: String, artist: String, title: String, size: Long = 1000, modified: Long = 5) =
        Song(path, artist, title, size, modified)

    private val blood = song("Кино/Группа крови (1988)/Группа крови.mp3", "Кино", "Группа крови")
    private val star = song("Кино/Звезда по имени Солнце (1989)/Звезда по имени Солнце.flac", "Кино", "Звезда по имени Солнце", size = 3000)

    /** Does what a pass does to a folder ([present]: name → size) and returns the list after it. */
    private fun pass(
        favorites: List<Song>,
        start: Manifest,
        present: MutableMap<String, Long>,
        inLibrary: (String) -> Boolean = { true },
        trust: Boolean = true,
    ): Manifest {
        var m = start
        for (st in FavoritesCopies.plan(favorites, m, present, inLibrary, trust)) {
            when (st) {
                is Step.Drop -> Unit
                is Step.Remove -> present.remove(st.copy.name)
                is Step.Rename -> if (st.name != st.copy.name) present[st.name] = present.remove(st.copy.name)!!
                is Step.Refresh -> { present.remove(st.copy.name); present[st.name] = st.song.size }
                is Step.Add -> { assertFalse(st.name.lowercase() in present.keys.map { it.lowercase() }, "never written over: ${st.name}"); present[st.name] = st.song.size }
                is Step.Adopt -> assertEquals(st.song.size, present[st.name])
            }
            m = FavoritesCopies.apply(m, st)
        }
        // a second pass right after has nothing left to do
        assertEquals(emptyList(), FavoritesCopies.plan(favorites, m, present, inLibrary, trust))
        return m
    }

    @Test
    fun favouritesAreCopiedAsArtistDashTitle() {
        val present = HashMap<String, Long>()
        val m = pass(listOf(blood, star), Manifest(), present)
        assertEquals(setOf("Кино - Группа крови.mp3", "Кино - Звезда по имени Солнце.flac"), present.keys)
        assertEquals(setOf(blood.path, star.path), m.copies.map { it.source }.toSet())
    }

    @Test
    fun theSameNameTwiceGetsANumber() {
        val live = song("Кино/Концерт/Группа крови.mp3", "Кино", "Группа крови", size = 2000)
        val present = HashMap<String, Long>()
        pass(listOf(live, blood), Manifest(), present)
        assertEquals(setOf("Кино - Группа крови.mp3", "Кино - Группа крови (2).mp3"), present.keys)
    }

    @Test
    fun aFilePutThereByHandIsNeverTouchedNorItsNameTaken() {
        val present = hashMapOf("Кино - Группа крови.mp3" to 77L)
        val m = pass(listOf(blood), Manifest(), present)
        assertEquals(77L, present["Кино - Группа крови.mp3"])
        assertEquals(listOf("Кино - Группа крови (2).mp3"), m.copies.map { it.name })
        // the heart taken off: only the player's own copy goes
        pass(emptyList(), m, present)
        assertEquals(mapOf("Кино - Группа крови.mp3" to 77L), present)
    }

    @Test
    fun aCopyNotWrittenDownIsTakenBackNotMadeTwice() {
        // the copy was made, then the app was closed before it was written down (or the folder
        // came from another phone): the same name and size – it is the player's again
        val present = hashMapOf("Кино - Группа крови.mp3" to blood.size)
        val steps = FavoritesCopies.plan(listOf(blood), Manifest(), present, { true }, true)
        assertEquals(listOf<Step>(Step.Adopt(blood, "Кино - Группа крови.mp3")), steps)
        val m = pass(listOf(blood), Manifest(), present)
        assertEquals(listOf(Copy(blood.path, "Кино - Группа крови.mp3", blood.size, blood.modified)), m.copies)
        assertEquals(setOf("Кино - Группа крови.mp3"), present.keys)
    }

    @Test
    fun heartTakenOffRemovesTheCopy() {
        val present = HashMap<String, Long>()
        val m = pass(listOf(blood, star), Manifest(), present)
        val after = pass(listOf(star), m, present)
        assertEquals(setOf("Кино - Звезда по имени Солнце.flac"), present.keys)
        assertEquals(listOf(star.path), after.copies.map { it.source })
    }

    @Test
    fun aChangedSongIsCopiedAgain() {
        val present = HashMap<String, Long>()
        val m = pass(listOf(blood), Manifest(), present)
        val healed = blood.copy(size = 1500, modified = 9)
        val steps = FavoritesCopies.plan(listOf(healed), m, present, { true }, true)
        assertEquals(listOf<Step>(Step.Refresh(m.copies[0], healed, "Кино - Группа крови.mp3")), steps)
        val after = pass(listOf(healed), m, present)
        assertEquals(Copy(healed.path, "Кино - Группа крови.mp3", 1500, 9), after.copies.single())
    }

    @Test
    fun aMovedSongKeepsItsCopy() {
        val present = HashMap<String, Long>()
        val m = pass(listOf(blood), Manifest(), present)
        // healing put it into another folder: same file, same size and time
        val moved = blood.copy(path = "Кино/Синглы/Группа крови.mp3")
        val steps = FavoritesCopies.plan(listOf(moved), m, present, { it == moved.path }, true)
        assertEquals(listOf<Step>(Step.Rename(m.copies[0], moved, "Кино - Группа крови.mp3")), steps)
        val after = pass(listOf(moved), m, present, { it == moved.path })
        assertEquals(moved.path, after.copies.single().source)
        assertEquals(setOf("Кино - Группа крови.mp3"), present.keys)
    }

    @Test
    fun aMovedAndRetitledSongIsOnlyRenamed() {
        val present = HashMap<String, Long>()
        val m = pass(listOf(blood), Manifest(), present)
        val moved = blood.copy(path = "КИНО/Группа крови/Группа Крови.mp3", artist = "КИНО")
        val after = pass(listOf(moved), m, present, { it == moved.path })
        assertEquals(setOf("КИНО - Группа крови.mp3"), present.keys)
        assertEquals(moved.path, after.copies.single().source)
    }

    @Test
    fun aCopyDeletedByHandComesBack() {
        val present = HashMap<String, Long>()
        val m = pass(listOf(blood), Manifest(), present)
        present.clear()
        val steps = FavoritesCopies.plan(listOf(blood), m, present, { true }, true)
        assertEquals(listOf(Step.Drop(m.copies[0]), Step.Add(blood, "Кино - Группа крови.mp3")), steps)
        pass(listOf(blood), m, present)
        assertEquals(setOf("Кино - Группа крови.mp3"), present.keys)
    }

    @Test
    fun copiesStayWhileTheLibraryLooksIncomplete() {
        val present = HashMap<String, Long>()
        val m = pass(listOf(blood, star), Manifest(), present)
        // the songs are not found (a card taken out): nothing goes
        assertEquals(emptyList(), FavoritesCopies.plan(emptyList(), m, present, { false }, trustMissing = false))
        // they are really gone
        val steps = FavoritesCopies.plan(emptyList(), m, present, { false }, trustMissing = true)
        assertEquals(2, steps.count { it is Step.Remove })
    }

    @Test
    fun anotherLetterCaseTakesTheCopysOwnName() {
        val old = song("кино/группа крови.mp3", "кино", "группа крови")
        val present = HashMap<String, Long>()
        val m = pass(listOf(old), Manifest(), present)
        val fixed = old.copy(artist = "Кино", title = "Группа крови", size = 1001, modified = 6)
        pass(listOf(fixed), m, present)
        assertEquals(setOf("Кино - Группа крови.mp3"), present.keys)
    }

    @Test
    fun aNameFreedNowIsGivenAgain() {
        val present = HashMap<String, Long>()
        val m = pass(listOf(blood), Manifest(), present)
        // the heart moves from one recording to another of the same song
        val other = song("Кино/Концерт/Группа крови.mp3", "Кино", "Группа крови", size = 2000)
        val steps = FavoritesCopies.plan(listOf(other), m, present, { true }, true)
        assertEquals(listOf(Step.Remove(m.copies[0]), Step.Add(other, "Кино - Группа крови.mp3")), steps)
    }

    @Test
    fun numberedNamesFit() {
        assertTrue(FavoritesCopies.fits("A - B.mp3", "A - B", "mp3"))
        assertTrue(FavoritesCopies.fits("A - B (2).mp3", "A - B", "mp3"))
        assertTrue(FavoritesCopies.fits("A - B (12).mp3", "A - B", "mp3"))
        assertFalse(FavoritesCopies.fits("A - B (1).mp3", "A - B", "mp3"))
        assertFalse(FavoritesCopies.fits("A - B (x).mp3", "A - B", "mp3"))
        assertFalse(FavoritesCopies.fits("A - B.flac", "A - B", "mp3"))
        assertFalse(FavoritesCopies.fits("A - Bc.mp3", "A - B", "mp3"))
    }

    @Test
    fun namesAreSafeAndFallBackToTheFileName() {
        assertEquals("AC DC - Back In Black", FavoritesCopies.baseName(song("a/b.mp3", "AC/DC", "Back In Black")))
        assertEquals("Трек 01", FavoritesCopies.baseName(song("Папка/Трек 01.mp3", "", "")))
        assertEquals("Без исполнителя", FavoritesCopies.baseName(song("x/y.mp3", "", "Без исполнителя")))
    }

    @Test
    fun theFolderIsNotPartOfTheLibrary() {
        assertTrue(LibraryLayout.FAVORITES_DIR in LibraryLayout.RESERVED)
        assertTrue(LibraryLayout.FAVORITES_DIR_EN in LibraryLayout.RESERVED)
        // an artist called like the folder gets a folder of its own
        assertEquals("__Избранное", LibraryLayout.sanitize("_Избранное"))
    }

    @Test
    fun theListSurvivesWritingAndReading() {
        val m = Manifest(copies = listOf(Copy(blood.path, "Кино - Группа крови.mp3", 1000, 5)), librarySize = 12)
        assertEquals(m, FavoritesCopies.decode(FavoritesCopies.encode(m)))
        assertEquals(null, FavoritesCopies.decode("not json"))
    }
}
