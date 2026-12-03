package app.malachite.core.library

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The folder of favourites: a copy of every song with a heart, all in one folder of the main
 * folder («_Избранное», «_Favorites» when the player speaks English), named «Artist - Title».
 * It is there to be taken somewhere: to a computer, a USB stick, a car, a friend.
 *
 * The copies follow the hearts: a heart put – the song is copied; taken off – its copy goes;
 * the song changed (healing wrote its tags or cover) – it is copied again; moved or renamed by
 * healing – its copy stays and is only renamed when its name has to change.
 *
 * Only the files the player made itself are ever replaced or removed: the folder keeps the list
 * of them ([MANIFEST]). A file put into the folder by hand is never touched, and its name is never
 * taken. The library does not read the folder ([LibraryLayout.RESERVED]): the copies are not new
 * songs.
 */
object FavoritesCopies {

    val FOLDERS = listOf(LibraryLayout.FAVORITES_DIR, LibraryLayout.FAVORITES_DIR_EN)

    /** The list of the copies the player made, inside the folder (a dot file: hidden). */
    const val MANIFEST = ".malachite-copies.json"

    /** Keeps the copies out of Android's media index: other players would show every favourite twice. */
    const val NO_MEDIA = ".nomedia"

    /**
     * The hidden note a transfer leaves in the folder it filled (on a USB stick, the memory card, a
     * folder of the phone): what it sent there, so that the next transfer only adds what is new.
     */
    const val TRANSFER_NOTE = ".malachite-transfer.json"

    /**
     * A folder the player filled with copies itself: the folder of favourites, or one it took them
     * to. The search for new songs on the phone leaves such a folder alone – the copies are not new
     * songs, the library has them already.
     */
    fun isCopiesFolder(dir: File): Boolean = File(dir, MANIFEST).isFile || File(dir, TRANSFER_NOTE).isFile

    @Serializable
    data class Copy(
        /** The song in the main folder ("Artist/Album/Title.mp3"). */
        val source: String,
        /** The copy's file name in the folder. */
        val name: String,
        /** The song's size and time of change when it was copied: a song that changed is copied again. */
        val sourceSize: Long,
        val sourceModified: Long,
    )

    @Serializable
    data class Manifest(
        val version: Int = 1,
        val copies: List<Copy> = emptyList(),
        /** Songs in the library at the last pass: a library that suddenly shrank (a card taken out) is not believed. */
        val librarySize: Int = 0,
        /** Since when the library has looked that much smaller (ms); 0: it does not. */
        val smallSince: Long = 0,
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(m: Manifest): String = json.encodeToString(Manifest.serializer(), m)

    fun decode(text: String): Manifest? = runCatching { json.decodeFromString(Manifest.serializer(), text) }.getOrNull()

    /** A favourite song as the plan needs it: [size] and [modified] are the file's own, read now. */
    data class Song(val path: String, val artist: String, val title: String, val size: Long, val modified: Long) {
        val extension: String get() = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
    }

    sealed interface Step {
        /** [song] gets a copy named [name]. */
        data class Add(val song: Song, val name: String) : Step

        /** [song] changed (or its copy did): it is copied again, as [name] (the copy's name, or a new one). */
        data class Refresh(val copy: Copy, val song: Song, val name: String) : Step

        /** The copy stays as it is; it now belongs to [song] (moved by healing) and/or is called [name]. */
        data class Rename(val copy: Copy, val song: Song, val name: String) : Step

        /** The copy goes: its song has no heart now, or is no longer in the main folder. */
        data class Remove(val copy: Copy) : Step

        /** The copy's file is gone already (deleted by hand): it only leaves the list. */
        data class Drop(val copy: Copy) : Step

        /**
         * A file not on the list is just what the copy of [song] would be (its name, its size): it
         * is taken onto the list instead of copying the song once more. That is a copy whose
         * writing down was cut off, or a folder brought over from another phone.
         */
        data class Adopt(val song: Song, val name: String) : Step
    }

    /** «Artist - Title», safe for every file system (the file name when the song has no title). */
    fun baseName(song: Song): String {
        val title = song.title.trim()
        val artist = song.artist.trim()
        val stem = when {
            title.isEmpty() -> song.path.substringAfterLast('/').substringBeforeLast('.')
            artist.isEmpty() -> title
            else -> "$artist - $title"
        }
        return LibraryLayout.sanitize(stem, maxBytes = 150).ifEmpty { "Song" }
    }

    /** The [n]th name for [base]: «base.ext», then «base (2).ext», «base (3).ext»… */
    fun fileName(base: String, n: Int, extension: String): String =
        (if (n <= 1) base else "$base ($n)") + if (extension.isEmpty()) "" else ".$extension"

    /** Whether [name] is one of the names a song with [base] may have (its own or a numbered one). */
    fun fits(name: String, base: String, extension: String): Boolean {
        val ext = if (extension.isEmpty()) "" else ".$extension"
        if (!name.endsWith(ext)) return false
        val stem = name.substring(0, name.length - ext.length)
        if (stem == base) return true
        if (!stem.startsWith("$base (") || !stem.endsWith(")")) return false
        val n = stem.substring(base.length + 2, stem.length - 1)
        return n.isNotEmpty() && n.length <= 4 && n.all { it in '0'..'9' } && n.toInt() >= 2
    }

    /**
     * What to do to make the folder hold a copy of every one of [favorites] and nothing else of the
     * player's. [present]: the files in the folder now (dot files left out) and their sizes;
     * [inLibrary]: whether a path is a song of the library; [trustMissing]: false while the
     * library looks incomplete – then the copies of songs that are not found stay for now.
     * The steps are to be done in the order [ordered] gives.
     */
    fun plan(
        favorites: List<Song>,
        manifest: Manifest,
        present: Map<String, Long>,
        inLibrary: (String) -> Boolean,
        trustMissing: Boolean,
    ): List<Step> {
        val steps = ArrayList<Step>()
        val byPath = favorites.associateBy { it.path }
        // names that are not free: every file in the folder, except the copies that go now
        val taken = present.keys.mapTo(HashSet()) { it.lowercase() }
        val covered = HashSet<String>()
        // songs that need a name: new copies, and copies whose name no longer fits their song
        val toName = ArrayList<Pair<Song, Copy?>>()
        val orphans = ArrayList<Copy>()
        val seen = HashSet<String>()

        fun remove(c: Copy) {
            steps += Step.Remove(c)
            taken -= c.name.lowercase()
        }

        /** [c] belongs to [song] from now on: refreshed, renamed, or both, as needed. */
        fun keep(c: Copy, song: Song) {
            covered += song.path
            val changed = c.sourceSize != song.size || c.sourceModified != song.modified || present[c.name] != song.size
            when {
                !fits(c.name, baseName(song), song.extension) -> toName += song to c
                changed -> steps += Step.Refresh(c, song, c.name)
                c.source != song.path -> steps += Step.Rename(c, song, c.name)
            }
        }

        for (c in manifest.copies) {
            // a name listed twice (a list written by an older pass): the second one is only dropped
            if (!seen.add(c.name.lowercase()) || present[c.name] == null) {
                steps += Step.Drop(c)
                continue
            }
            val song = byPath[c.source]
            when {
                song != null && song.path !in covered -> keep(c, song)
                // a second copy of one song, or the heart was taken off
                song != null || inLibrary(c.source) -> remove(c)
                else -> orphans += c
            }
        }

        // the same file under another path: moved or renamed by healing (renaming keeps size and time)
        val waiting = favorites.filter { it.path !in covered }.groupBy { Triple(it.size, it.modified, it.extension) }
        for (c in orphans) {
            val ext = c.name.substringAfterLast('.', "").lowercase()
            val same = waiting[Triple(c.sourceSize, c.sourceModified, ext)]?.filter { it.path !in covered }.orEmpty()
            when {
                same.size == 1 -> keep(c, same[0])
                trustMissing -> remove(c)
                // the library may only look smaller for a moment: the copy stays as it is
                else -> Unit
            }
        }

        for (s in favorites) if (covered.add(s.path)) toName += s to null

        // in a fixed order: the same songs get the same names on every phone
        val bases = HashMap<String, String>()
        fun base(s: Song) = bases.getOrPut(s.path) { baseName(s) }
        toName.sortWith(compareBy<Pair<Song, Copy?>>({ base(it.first).lowercase() }, { it.first.path }))
        // the files not on the list, which a song without a copy may turn out to have already
        val listed = manifest.copies.mapTo(HashSet()) { it.name.lowercase() }
        val strangers = present.keys.filterTo(ArrayList()) { it.lowercase() !in listed }
        for ((song, copy) in toName) {
            val b = base(song)
            if (copy == null) {
                val same = strangers.firstOrNull { present[it] == song.size && fits(it, b, song.extension) }
                if (same != null) {
                    strangers -= same
                    steps += Step.Adopt(song, same)
                    continue
                }
            }
            val own = copy?.name?.lowercase()
            var n = 1
            var name = fileName(b, n, song.extension)
            // a copy may take a name only it has (the same name in other letter case)
            while (name.lowercase() in taken && name.lowercase() != own) {
                n++
                name = fileName(b, n, song.extension)
            }
            taken += name.lowercase()
            steps += when {
                copy == null -> Step.Add(song, name)
                copy.sourceSize != song.size || copy.sourceModified != song.modified || present[copy.name] != song.size ->
                    Step.Refresh(copy, song, name)
                else -> Step.Rename(copy, song, name)
            }
        }
        return ordered(steps)
    }

    /**
     * Names for taking [favorites] somewhere as they are, without the folder: «Artist - Title.ext»,
     * numbered when two would have the same name – the names a new folder of favourites gives them.
     */
    fun names(favorites: List<Song>): List<Pair<Song, String>> {
        val bases = favorites.associate { it.path to baseName(it) }
        val taken = HashSet<String>()
        return favorites.sortedWith(compareBy<Song>({ bases.getValue(it.path).lowercase() }, { it.path })).map { s ->
            val b = bases.getValue(s.path)
            var n = 1
            var name = fileName(b, n, s.extension)
            while (!taken.add(name.lowercase())) {
                n++
                name = fileName(b, n, s.extension)
            }
            s to name
        }
    }

    private val NOT_ON_EVERY_DISK = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")

    /**
     * [names] made fit for any disk – a USB stick or a memory card is mostly FAT, which takes no
     * «?», «:», «"»… and does not tell «a» from «A» – and still different from each other there.
     */
    fun portable(names: List<String>): List<String> {
        val taken = HashSet<String>()
        return names.map { original ->
            val clean = NOT_ON_EVERY_DISK.replace(original, "_").trim().trimEnd('.').ifEmpty { "_" }
            val dot = clean.lastIndexOf('.')
            val base = if (dot > 0) clean.substring(0, dot) else clean
            val ext = if (dot > 0) clean.substring(dot + 1) else ""
            var n = 1
            var name = clean
            while (!taken.add(name.lowercase())) {
                n++
                name = fileName(base, n, ext)
            }
            name
        }
    }

    /** What a transfer does with one song in the folder it fills. */
    enum class Send {
        /** Not there yet: copied. */
        COPY,

        /** Put there by an earlier transfer, but the song changed since (or the copy there is broken): copied again. */
        REPLACE,

        /** There already, the same: left as it is. */
        SKIP,

        /** A file of that name the player did not put there: never written over. */
        THEIRS,
    }

    /**
     * What to do with a song of [size] bytes changed at [modified], when the folder it is taken to
     * has [there] bytes under its name (null: no such file) and the last transfer wrote down [sent]
     * for that name (null: nothing).
     */
    fun send(size: Long, modified: Long, there: Long?, sent: Copy?): Send = when {
        there == null -> Send.COPY
        // sent before, but the note was not written (the transfer was cut off): the same size is the same song
        sent == null -> if (there == size) Send.SKIP else Send.THEIRS
        sent.sourceSize == size && sent.sourceModified == modified && there == size -> Send.SKIP
        else -> Send.REPLACE
    }

    /** First what frees names and space (drops, removals), then renames, then the copying. */
    fun ordered(steps: List<Step>): List<Step> = steps.sortedBy {
        when (it) {
            is Step.Drop -> 0
            is Step.Remove -> 1
            is Step.Rename, is Step.Adopt -> 2
            is Step.Refresh -> 3
            is Step.Add -> 4
        }
    }

    /** The list after [step] was done. */
    fun apply(m: Manifest, step: Step, written: Song? = null): Manifest = when (step) {
        is Step.Drop -> m.copy(copies = m.copies - step.copy)
        is Step.Remove -> m.copy(copies = m.copies - step.copy)
        is Step.Rename -> m.copy(copies = m.copies.map { if (it == step.copy) it.copy(source = step.song.path, name = step.name) else it })
        is Step.Refresh -> {
            val s = written ?: step.song
            m.copy(copies = m.copies.map { if (it == step.copy) Copy(s.path, step.name, s.size, s.modified) else it })
        }
        is Step.Add -> {
            val s = written ?: step.song
            m.copy(copies = m.copies + Copy(s.path, step.name, s.size, s.modified))
        }
        is Step.Adopt -> m.copy(copies = m.copies + Copy(step.song.path, step.name, step.song.size, step.song.modified))
    }
}
