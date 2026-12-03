package app.malachite.player.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import app.malachite.core.i18n.Tr
import app.malachite.core.i18n.tr
import app.malachite.core.library.FavoritesCopies
import app.malachite.core.library.FavoritesCopies.Copy
import app.malachite.core.library.FavoritesCopies.Manifest
import app.malachite.core.library.FavoritesCopies.Send
import app.malachite.core.library.FavoritesCopies.Song
import app.malachite.core.library.ZipTransfer
import app.malachite.player.service.LongTaskService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Takes the songs with a heart elsewhere in one go: into a folder the user picks (a USB stick, the
 * memory card, a folder of the phone, a computer's folder over a cable) or into one ZIP file.
 *
 * What goes is the folder of favourites as it is, when it is switched on; else the songs with a
 * heart straight from the library, under the names the folder would give them («Artist - Title»).
 *
 * Into a folder: a folder «Избранное» is made there (or the one there is used). What an earlier
 * transfer put there and is still the same is skipped; what changed since is sent again. Nothing
 * there is ever deleted, and a file the player did not put there is never written over. A hidden
 * note ([FavoritesCopies.TRANSFER_NOTE]) keeps what was sent – it also tells the search for new
 * songs that these are copies, not new songs.
 */
class FavoritesTransfer(
    private val context: Context,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val folder: FavoritesFolder,
) {
    /** One song to take: the file, and its name there. */
    data class Item(val file: File, val name: String, val source: String)

    data class State(
        val running: Boolean = false,
        /** Into one ZIP file (else into a folder). */
        val zip: Boolean = false,
        val done: Int = 0,
        val total: Int = 0,
        val now: String = "",
        /** What the last transfer did (shown until the next one starts). */
        val result: String? = null,
        val failed: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var stopAsked = false

    /** Why the first song that did not go did not go: shown next to the count. */
    private var problem: String? = null

    /** The name of the folder made in the place the songs are taken to. */
    fun targetName(): String = if (Tr.english) "Favorites" else "Избранное"

    /** What goes: the songs, and whether they come from the folder of favourites (else straight from the library). */
    data class What(val items: List<Item>, val fromFolder: Boolean)

    /** What goes now (call off the main thread). */
    fun what(): What {
        val root = library.root ?: return What(emptyList(), false)
        // the folder as it is, when it is switched on and has something in it
        val dir = folder.folderIn(root)
        val inFolder: List<Pair<File, String>> = if (!settings.value.favoritesFolder || !dir.isDirectory) emptyList() else
            dir.listFiles().orEmpty()
                .filter { it.isFile && !it.name.startsWith(".") }
                .sortedBy { it.name.lowercase() }
                .map { it to it.name }
        val raw: List<Pair<File, String>> = inFolder.ifEmpty {
            val data = library.data.value
            val favorites = library.tracks.value.mapNotNull { t ->
                if (!data.user(t.path).favorite) return@mapNotNull null
                val f = File(root, t.path)
                val size = f.length()
                if (size <= 0L) null else Song(t.path, t.displayArtist, t.displayTitle, size, f.lastModified())
            }
            FavoritesCopies.names(favorites).map { (s, name) -> File(root, s.path) to name }
        }
        val names = FavoritesCopies.portable(raw.map { it.second })
        val items = raw.mapIndexed { i, (f, _) -> Item(f, names[i], f.relativeToOrNull(root)?.invariantSeparatorsPath ?: f.name) }
        return What(items, fromFolder = inFolder.isNotEmpty())
    }

    fun stop() {
        stopAsked = true
    }

    /** The songs go into a folder «Избранное» of the folder [tree] (a document tree the user picked). */
    fun toFolder(tree: Uri) = run(zip = false, tr("Перенос избранного")) { sendToFolder(tree) }

    /** The songs go into the ZIP file [file] (a document the user made). */
    fun toZip(file: Uri) = run(zip = true, tr("Избранное в ZIP")) { sendToZip(file) }

    /** The folder the songs went to last time, while the player may still write there and it is in place; null: none. */
    fun lastPlace(): Pair<Uri, String>? {
        val saved = settings.value.favoritesTransferTo
        if (saved.isEmpty()) return null
        val uri = runCatching { Uri.parse(saved) }.getOrNull() ?: return null
        if (context.contentResolver.persistedUriPermissions.none { it.uri == uri && it.isWritePermission }) return null
        // a stick that is not plugged in has no name
        val name = runCatching { DocumentFile.fromTreeUri(context, uri)?.takeIf { it.exists() }?.name }.getOrNull() ?: return null
        return uri to name
    }

    private fun run(zip: Boolean, title: String, block: () -> String) {
        if (_state.value.running) return
        stopAsked = false
        _state.value = State(running = true, zip = zip)
        LongTaskService.start(context, title, KEY_SERVICE)
        scope.launch {
            val r = try {
                runCatching { block() }
            } finally {
                LongTaskService.stop(context, KEY_SERVICE)
            }
            r.exceptionOrNull()?.let { AppLog.w("favorites-transfer", "Перенос избранного не удался", it) }
            _state.value = State(
                zip = zip,
                result = r.getOrElse { e -> tr("Не получилось: ${e.message ?: e.javaClass.simpleName}") },
                failed = r.isFailure,
            )
        }
    }

    private fun progress(done: Int, total: Int, now: String) {
        _state.update { it.copy(done = done, total = total, now = now) }
        LongTaskService.progress(context, now, done, total)
    }

    // ------------------------------------------------------------------ into a folder

    private fun sendToFolder(tree: Uri): String {
        val top = DocumentFile.fromTreeUri(context, tree)
        if (top == null || !top.exists()) throw IOException(tr("папка недоступна — флешка или карта памяти вставлена?"))
        insideMainFolder(tree)?.let { throw IOException(it) }
        remember(tree)
        val items = what().items
        if (items.isEmpty()) throw IOException(tr("нет песен с сердечком"))
        val name = targetName()
        val dir = top.listFiles().firstOrNull { it.name.equals(name, ignoreCase = true) && it.isDirectory }
            ?: top.createDirectory(name)
            ?: throw IOException(tr("не получилось создать папку «$name» — в это место нельзя записывать?"))

        val there = HashMap<String, DocumentFile>()
        var noteDoc: DocumentFile? = null
        for (d in dir.listFiles()) {
            val n = d.name ?: continue
            when {
                n == FavoritesCopies.TRANSFER_NOTE -> noteDoc = d
                // what a transfer cut off left behind
                n.startsWith(".") && n.endsWith(PART) -> d.delete()
                d.isFile -> there[n.lowercase()] = d
            }
        }
        val sent = HashMap<String, Copy>()
        noteDoc?.let { doc -> readNote(doc)?.copies?.forEach { sent[it.name.lowercase()] = it } }
        // the note first: the search for new songs on this phone knows at once that these are copies
        val note = noteDoc ?: dir.createFile(OCTET, FavoritesCopies.TRANSFER_NOTE)
        note?.let { writeNote(it, sent) }

        var copied = 0
        var skipped = 0
        var theirs = 0
        var failed = 0
        problem = null
        var sinceNote = 0
        val where = "${top.name ?: "…"}/${dir.name ?: name}"
        try {
            for ((i, item) in items.withIndex()) {
                if (stopAsked) break
                val size = item.file.length()
                val time = item.file.lastModified()
                if (size <= 0L) {
                    failed++
                    if (problem == null) problem = tr("пустой или пропавший файл: ${item.name}")
                    continue
                }
                val key = item.name.lowercase()
                val have = there[key]
                when (FavoritesCopies.send(size, time, have?.length(), sent[key])) {
                    Send.SKIP -> {
                        skipped++
                        sent[key] = Copy(item.source, item.name, size, time)
                    }
                    Send.THEIRS -> theirs++
                    Send.COPY, Send.REPLACE -> {
                        progress(i, items.size, item.name.substringBeforeLast('.'))
                        val doc = put(dir, item, have, size)
                        if (doc != null) {
                            copied++
                            there[key] = doc
                            sent[key] = Copy(item.source, item.name, size, time)
                            // written down now and then: a stick pulled out midway loses little
                            if (++sinceNote >= 10) {
                                note?.let { writeNote(it, sent) }
                                sinceNote = 0
                            }
                        } else if (!stopAsked) failed++
                    }
                }
            }
        } finally {
            note?.let { runCatching { writeNote(it, sent) } }
        }
        val parts = ArrayList<String>()
        parts += tr("скопировано $copied")
        if (skipped > 0) parts += tr("уже были там $skipped")
        if (theirs > 0) parts += tr("не тронуто чужих файлов с теми же именами: $theirs")
        if (failed > 0) parts += tr("не получилось $failed") + (problem?.let { " ($it)" } ?: "")
        return (if (stopAsked) tr("Остановлено. В «$where»:") else tr("Готово. В «$where»:")) + " " + parts.joinToString(", ")
    }

    /**
     * Writes [item] into [dir]: under a hidden name first, then put in place of [old] (a copy an
     * earlier transfer made): a stick pulled out midway never leaves half a song under its name.
     * Returns the document, or null when it did not work out (or was stopped).
     */
    private fun put(dir: DocumentFile, item: Item, old: DocumentFile?, size: Long): DocumentFile? {
        val tmp = dir.createFile(OCTET, ".${item.name}$PART") ?: return direct(dir, item, old, size)
        try {
            val ok = context.contentResolver.openOutputStream(tmp.uri, "w")?.use { out ->
                FileInputStream(item.file).use { input -> copy(input, out) }
            } ?: false
            if (!ok || tmp.length() != size) {
                if (!stopAsked) noteProblem(if (ok) tr("размер копии не совпал") else tr("запись оборвалась"))
                tmp.delete()
                return null
            }
            if (old != null && !old.delete()) {
                noteProblem(tr("не удалось заменить старую копию «${item.name}»"))
                tmp.delete()
                return null
            }
            if (tmp.renameTo(item.name) && tmp.name == item.name) return tmp
            // Android 9 renames the file and still reports a failure (the media index is updated
            // after the rename, and that step fails): the folder itself is asked what is there now
            placed(dir, item.name, size)?.let { return it }
        } catch (e: Exception) {
            AppLog.w("favorites-transfer", "Не перенеслось: ${item.name}", e)
            noteProblem(e.message ?: e.javaClass.simpleName)
            runCatching { tmp.delete() }
            return null
        }
        // a place that cannot rename: written once more, under the song's own name
        runCatching { tmp.delete() }
        return direct(dir, item, null, size)
    }

    private fun noteProblem(why: String) {
        if (problem == null) problem = why
    }

    /** The file [name] in [dir], when it is there whole ([size] bytes). */
    private fun placed(dir: DocumentFile, name: String, size: Long): DocumentFile? {
        // the phone's storage, its card and USB sticks name a file by its path: no listing needed
        val guess = runCatching {
            val id = DocumentsContract.getDocumentId(dir.uri) + "/" + name
            DocumentFile.fromSingleUri(context, DocumentsContract.buildDocumentUriUsingTree(dir.uri, id))
        }.getOrNull()?.takeIf { runCatching { it.exists() && it.name == name }.getOrDefault(false) }
        val doc = guess ?: runCatching { dir.findFile(name) }.getOrNull()
        return doc?.takeIf { it.isFile && it.length() == size }
    }

    /** Writes [item] straight under its name (over [old], a copy an earlier transfer made). */
    private fun direct(dir: DocumentFile, item: Item, old: DocumentFile?, size: Long): DocumentFile? {
        if (old != null && !old.delete()) {
            noteProblem(tr("не удалось заменить старую копию «${item.name}»"))
            return null
        }
        val ext = item.name.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: OCTET
        val doc = dir.createFile(mime, item.name) ?: run {
            noteProblem(tr("в эту папку не получается записывать"))
            return null
        }
        val ok = try {
            context.contentResolver.openOutputStream(doc.uri, "w")?.use { out ->
                FileInputStream(item.file).use { input -> copy(input, out) }
            } ?: false
        } catch (e: Exception) {
            AppLog.w("favorites-transfer", "Не перенеслось: ${item.name}", e)
            noteProblem(e.message ?: e.javaClass.simpleName)
            false
        }
        if (!ok || doc.length() != size || doc.name != item.name) {
            if (ok && !stopAsked) {
                noteProblem(if (doc.name != item.name) tr("система дала файлу другое имя: ${doc.name}") else tr("размер копии не совпал"))
            }
            runCatching { doc.delete() }
            return null
        }
        return doc
    }

    private fun copy(input: InputStream, out: OutputStream): Boolean {
        val buf = ByteArray(256 * 1024)
        while (true) {
            if (stopAsked) return false
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        out.flush()
        // on the stick itself, not in the phone's memory, before it counts as copied
        (out as? FileOutputStream)?.let { runCatching { it.fd.sync() } }
        return true
    }

    private fun readNote(doc: DocumentFile): Manifest? = runCatching {
        context.contentResolver.openInputStream(doc.uri)?.use { FavoritesCopies.decode(it.readBytes().toString(Charsets.UTF_8)) }
    }.getOrNull()

    private fun writeNote(doc: DocumentFile, sent: Map<String, Copy>) {
        val text = FavoritesCopies.encode(Manifest(copies = sent.values.sortedBy { it.name.lowercase() }))
        val out = runCatching { context.contentResolver.openOutputStream(doc.uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(doc.uri, "w")
        out?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** The folder is the main folder or inside it: the copies would be read as new songs there. */
    private fun insideMainFolder(tree: Uri): String? {
        val root = library.root ?: return null
        if (tree.authority != "com.android.externalstorage.documents") return null
        val id = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return null
        val volume = id.substringBefore(':')
        val rel = id.substringAfter(':', "")
        val base = if (volume.equals("primary", ignoreCase = true)) Storage.primaryRoot() else File("/storage", volume)
        val picked = if (rel.isEmpty()) base else File(base, rel)
        val a = runCatching { picked.canonicalPath }.getOrDefault(picked.absolutePath).trimEnd('/') + "/"
        val b = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath).trimEnd('/') + "/"
        return if (a.startsWith(b)) tr("это главная папка плеера или папка внутри неё — выберите другое место") else null
    }

    /** The place is kept (with the right to write there) for «Докопировать» next time. */
    private fun remember(tree: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(tree, flags) }
        val old = settings.value.favoritesTransferTo
        if (old.isNotEmpty() && old != tree.toString()) {
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
        }
        if (old != tree.toString()) settings.update { it.copy(favoritesTransferTo = tree.toString()) }
    }

    // ------------------------------------------------------------------ into a ZIP

    private fun sendToZip(file: Uri): String {
        val items = what().items
        if (items.isEmpty()) throw IOException(tr("нет песен с сердечком"))
        val top = targetName()
        var done = 0
        try {
            context.contentResolver.openOutputStream(file, "w")?.use { out ->
                ZipTransfer.exportFiles(
                    items.map { it.file to "$top/${it.name}" }, out,
                    { _, _ ->
                        done++
                        progress(done, items.size, items.getOrNull(done)?.name?.substringBeforeLast('.') ?: "")
                    },
                    { stopAsked },
                )
            } ?: throw IOException(tr("не удалось открыть файл"))
        } catch (e: Exception) {
            // half an archive is of no use to anybody
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, file) }
            if (stopAsked) return tr("Остановлено: файл ZIP удалён")
            throw e
        }
        return tr("Готово: ${items.size} песен в ZIP, ${sizeText(items.sumOf { it.file.length() })}")
    }

    private companion object {
        const val KEY_SERVICE = "favorites-transfer"
        const val PART = ".part"
        const val OCTET = "application/octet-stream"
    }
}
