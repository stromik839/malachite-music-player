package app.malachite.player.data

import app.malachite.core.i18n.Tr
import app.malachite.core.i18n.tr
import app.malachite.core.library.FavoritesCopies
import app.malachite.core.library.FavoritesCopies.Manifest
import app.malachite.core.library.FavoritesCopies.Song
import app.malachite.core.library.FavoritesCopies.Step
import app.malachite.core.library.LibraryLayout
import app.malachite.core.library.LibraryStore
import app.malachite.player.heal.HealingEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Keeps the folder of favourites (see [FavoritesCopies]) in step with the hearts, in the
 * background. A pass starts a moment after the favourites, the library or the setting change;
 * it waits while healing or a reading of the main folder runs (they move and rewrite songs), and
 * stops when the setting is switched off or something changes again. What is done is written
 * down after every file: a pass cut off goes on from there the next time.
 */
class FavoritesFolder(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val healing: HealingEngine,
) {
    data class Status(
        /** Songs are being copied now: [done] of [total], [now] the one being copied. */
        val working: Boolean = false,
        val done: Int = 0,
        val total: Int = 0,
        val now: String = "",
        /** Copies in the folder and their size. */
        val copies: Int = 0,
        val bytes: Long = 0,
        /** Where the folder is (once it exists). */
        val folder: String = "",
        /** Why the last pass stopped short (no room left…); null: it did not. */
        val problem: String? = null,
        /** What the pass waits for before it starts. */
        val waiting: String? = null,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** One pass at a time; taking the copies away waits for it too. */
    private val lock = Mutex()

    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch {
            combine(
                settings.state.map { it.favoritesFolder to it.favoritesFolderVisible }.distinctUntilChanged(),
                library.openRoot,
                library.tracks,
                // only the hearts count: plays and the rest change the data all the time
                library.data.map { d -> d.tracks.entries.mapNotNullTo(HashSet()) { (p, u) -> p.takeIf { u.favorite } } }.distinctUntilChanged(),
            ) { setting, _, _, _ -> setting.first }
                .debounce(1500)
                .collectLatest { on ->
                    if (!on) {
                        _status.value = Status()
                        return@collectLatest
                    }
                    try {
                        // stopped short for want of room: looked at again now and then (room may be freed)
                        while (pass()) delay(RETRY_MS)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.w("favorites-folder", "Папка избранного: проход не удался", e)
                        _status.update { it.copy(working = false, problem = tr("Не получилось обновить папку: ${e.message ?: e.javaClass.simpleName}")) }
                    }
                }
        }
    }

    /** The folder: the one there already (it may have been made in the other language), or a new one. */
    fun folderIn(root: File): File =
        FavoritesCopies.FOLDERS.map { File(root, it) }.firstOrNull { File(it, FavoritesCopies.MANIFEST).isFile }
            ?: File(root, if (Tr.english) LibraryLayout.FAVORITES_DIR_EN else LibraryLayout.FAVORITES_DIR)

    /** The name of the folder, to be shown. */
    fun folderName(): String = library.root?.let { folderIn(it).name } ?: LibraryLayout.FAVORITES_DIR

    /** How much the copies of all favourites take, and how much room the phone has (call off the main thread). */
    fun estimate(): Pair<Long, Long> {
        val root = library.root ?: return 0L to 0L
        val data = library.data.value
        val need = library.tracks.value.sumOf { t -> if (data.user(t.path).favorite) t.size else 0L }
        return need to root.usableSpace
    }

    /** Healing and reading the main folder move and rewrite songs: they go first. */
    private fun busy(): String? {
        val h = healing.state.value
        return when {
            library.scan.value.running -> tr("ждёт, пока перечитывается главная папка")
            h.running != null || h.queued.isNotEmpty() -> tr("ждёт окончания исцеления")
            else -> null
        }
    }

    /** One pass; true when it stopped short and is worth trying again later. */
    private suspend fun pass(): Boolean = lock.withLock {
        val root = library.root ?: return@withLock false
        while (true) {
            val why = busy() ?: break
            _status.update { it.copy(waiting = why) }
            delay(4000)
        }
        _status.update { it.copy(waiting = null) }
        val tracks = library.tracks.value
        val data = library.data.value
        // nothing read yet (the library is still opening): nothing is judged by that
        if (tracks.isEmpty() || data.tracks.isEmpty() || !root.isDirectory) return@withLock false
        val folder = folderIn(root)
        if (!folder.isDirectory && !folder.mkdirs()) {
            _status.value = Status(problem = tr("Не получилось создать папку ${folder.absolutePath}"))
            return@withLock true
        }
        val listFile = File(folder, FavoritesCopies.MANIFEST)
        var manifest = read(listFile)
        val visible = settings.value.favoritesFolderVisible
        hideOrShow(folder, visible, manifest)

        val favorites = ArrayList<Song>()
        for (t in tracks) {
            if (!data.user(t.path).favorite) continue
            val f = File(root, t.path)
            val size = f.length()
            if (size <= 0L) continue
            favorites += Song(t.path, t.displayArtist, t.displayTitle, size, f.lastModified())
        }
        val inLibrary = tracks.mapTo(HashSet(tracks.size * 2)) { it.path }
        val present = HashMap<String, Long>()
        folder.listFiles()?.forEach { f -> if (f.isFile && !f.name.startsWith(".")) present[f.name] = f.length() }

        // A library far smaller than at the last pass is not believed at once (songs not found
        // for a moment must not take their copies along); after a day it is.
        val now = System.currentTimeMillis()
        val small = tracks.size * 2 < manifest.librarySize
        if (small && manifest.smallSince == 0L) manifest = manifest.copy(smallSince = now)
        val trust = !small || now - manifest.smallSince > DAY_MS
        if (trust) manifest = manifest.copy(librarySize = tracks.size, smallSince = 0L)

        val steps = FavoritesCopies.plan(favorites, manifest, present, { it in inLibrary }, trust)
        val copying = steps.count { it is Step.Add || it is Step.Refresh }
        // a problem of the last pass (no room) stays in sight until a copy really starts
        _status.value = Status(working = copying > 0, total = copying, folder = folder.absolutePath, copies = manifest.copies.size, problem = _status.value.problem)
        val context = currentCoroutineContext()
        val active = { context.isActive && settings.value.favoritesFolder }
        val touched = ArrayList<File>()
        var done = 0
        var problem: String? = null
        try {
            for (st in steps) {
                if (!active()) break
                when (st) {
                    is Step.Drop, is Step.Adopt -> manifest = FavoritesCopies.apply(manifest, st)
                    is Step.Remove -> {
                        val f = File(folder, st.copy.name)
                        if (!f.exists() || f.delete()) {
                            manifest = FavoritesCopies.apply(manifest, st)
                            touched += f
                        }
                    }
                    is Step.Rename -> if (st.name == st.copy.name || rename(folder, st.copy.name, st.name)) {
                        manifest = FavoritesCopies.apply(manifest, st)
                        if (st.name != st.copy.name) touched += listOf(File(folder, st.copy.name), File(folder, st.name))
                    }
                    is Step.Add, is Step.Refresh -> {
                        val song = if (st is Step.Add) st.song else (st as Step.Refresh).song
                        val name = if (st is Step.Add) st.name else (st as Step.Refresh).name
                        val old = (st as? Step.Refresh)?.copy?.name
                        // room for the copy, and some left over for the phone
                        val freed = old?.let { File(folder, it).length() } ?: 0L
                        if (folder.usableSpace + freed - song.size < KEEP_FREE) {
                            problem = tr("Не хватает места на телефоне: скопированы не все избранные. Освободите место — папка дополнится сама")
                            break
                        }
                        _status.update { it.copy(done = done, now = name.substringBeforeLast('.'), problem = null) }
                        val written = copyInto(File(root, song.path), folder, name, old, song, active)
                        if (written != null) {
                            manifest = FavoritesCopies.apply(manifest, st, written)
                            touched += File(folder, name)
                            write(listFile, manifest)
                        }
                        done++
                        _status.update { it.copy(done = done) }
                        // a breath between songs: the music playing reads from the same storage
                        delay(40)
                    }
                }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { write(listFile, manifest) }
                folder.listFiles { f -> f.name.startsWith(".") && f.name.endsWith(PART) }?.forEach { it.delete() }
                if (visible && touched.isNotEmpty()) library.notifySystem(touched)
                _status.value = Status(
                    copies = manifest.copies.size,
                    bytes = manifest.copies.sumOf { File(folder, it.name).length() },
                    folder = folder.absolutePath,
                    problem = problem,
                )
            }
        }
        problem != null
    }

    /**
     * Takes away every copy the player made (files put there by hand stay), and the folder when
     * nothing else is left in it. Returns how many copies went.
     */
    suspend fun removeCopies(): Int = withContext(Dispatchers.IO) {
        lock.withLock {
            val root = library.root ?: return@withLock 0
            var n = 0
            val gone = ArrayList<File>()
            for (name in FavoritesCopies.FOLDERS) {
                val folder = File(root, name)
                if (!folder.isDirectory) continue
                for (c in read(File(folder, FavoritesCopies.MANIFEST)).copies) {
                    val f = File(folder, c.name)
                    if (f.isFile && f.delete()) { n++; gone += f }
                }
                File(folder, FavoritesCopies.MANIFEST).delete()
                File(folder, FavoritesCopies.NO_MEDIA).delete()
                folder.listFiles { f -> f.name.startsWith(".") && (f.name.endsWith(PART) || f.name.endsWith(RENAMING)) }?.forEach { it.delete() }
                if (folder.list()?.isEmpty() == true) folder.delete()
            }
            library.notifySystem(gone)
            _status.value = Status()
            n
        }
    }

    /** Other players see the copies only when asked: else a ".nomedia" keeps them out of Android's media index. */
    private fun hideOrShow(folder: File, visible: Boolean, manifest: Manifest) {
        val mark = File(folder, FavoritesCopies.NO_MEDIA)
        val changed = if (visible) mark.exists() && mark.delete() else !mark.exists() && runCatching { mark.createNewFile() }.getOrDefault(false)
        // the index looks at the copies again: they come into it or leave it
        if (changed) library.notifySystem(manifest.copies.map { File(folder, it.name) })
    }

    private fun read(f: File): Manifest =
        if (!f.isFile) Manifest() else runCatching { FavoritesCopies.decode(f.readText()) }.getOrNull() ?: Manifest()

    private fun write(f: File, m: Manifest) = LibraryStore.writeAtomic(f, FavoritesCopies.encode(m))

    /** Renames a copy, never over another file; a change of letter case only goes through a name of its own. */
    private fun rename(folder: File, from: String, to: String): Boolean {
        val a = File(folder, from)
        val b = File(folder, to)
        if (from.equals(to, ignoreCase = true)) {
            val tmp = File(folder, ".$to$RENAMING")
            if (!a.renameTo(tmp)) return false
            if (tmp.renameTo(b)) return true
            tmp.renameTo(a)
            return false
        }
        if (b.exists()) return false
        return a.renameTo(b)
    }

    /**
     * Copies [src] into [folder] as [name], over the copy [old] when it is one. Returns the song
     * as it was copied (its size and time), or null when it did not work out: the song changed
     * meanwhile, the pass was stopped, the name was taken meanwhile, or the copy failed.
     */
    private fun copyInto(src: File, folder: File, name: String, old: String?, song: Song, active: () -> Boolean): Song? {
        val target = File(folder, name)
        // never over a file that is not this very copy
        if (target.exists() && (old == null || !name.equals(old, ignoreCase = true))) return null
        val size = src.length()
        val time = src.lastModified()
        val part = File(folder, ".$name$PART")
        try {
            FileInputStream(src).use { input ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        if (!active()) return null
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                    out.fd.sync()
                }
            }
            if (part.length() != size || src.length() != size || src.lastModified() != time) return null
            if (old != null) File(folder, old).delete()
            if (!part.renameTo(target)) return null
            target.setLastModified(time)
            return song.copy(size = size, modified = time)
        } catch (e: IOException) {
            AppLog.w("favorites-folder", "Не скопировалось: ${src.name}", e)
            return null
        } finally {
            if (part.exists()) part.delete()
        }
    }

    private companion object {
        /** Room the copies always leave on the phone. */
        const val KEEP_FREE = 300L * 1024 * 1024
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val RETRY_MS = 10L * 60 * 1000
        const val PART = ".part"
        const val RENAMING = ".renaming"
    }
}

/** A size as people read it: «640,0 МБ», «1,2 ГБ». */
fun sizeText(bytes: Long): String =
    if (bytes >= 1024L * 1024 * 1024) tr("%.1f ГБ").format(bytes / 1073741824.0) else tr("%.1f МБ").format(bytes / 1048576.0)
