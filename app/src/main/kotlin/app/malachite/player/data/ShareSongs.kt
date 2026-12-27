package app.malachite.player.data

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import app.malachite.core.i18n.tr
import app.malachite.core.library.TrackInfo
import app.malachite.player.MalachiteApp
import java.io.File

/**
 * Songs handed to another app – a messenger, Bluetooth, a cloud: the files themselves, as links only
 * the chosen app may read. The files are not copied; they go under the names "Artist – Title".
 */
object ShareSongs {
    /** So many links fit into one message between apps. */
    private const val MOST = 200

    /** Opens the phone's window for sharing [tracks]; returns what to tell the user, or null when there is nothing to tell. */
    fun share(tracks: List<TrackInfo>): String? = share(tracks) { MalachiteApp.instance.startActivity(it) }

    /** The same with [open] doing what is done with the finished message (the test stand only looks at it). */
    internal fun share(tracks: List<TrackInfo>, open: (Intent) -> Unit): String? {
        val g = MalachiteApp.graph
        val context = MalachiteApp.instance
        val root = g.library.root ?: return tr("Нет главной папки")
        val files = tracks.asSequence().filter { !g.library.isOnline(it.path) }.map { it to File(root, it.path) }.filter { it.second.isFile }.toList()
        if (files.isEmpty()) return if (tracks.any { g.library.isOnline(it.path) }) tr("Песня из интернета: сначала скачайте её") else tr("Файл песни не найден")
        val some = files.take(MOST)
        val r = runCatching {
            val uris = ArrayList<Uri>(some.size)
            some.forEach { (t, f) -> uris += FileProvider.getUriForFile(context, context.packageName + ".shared", f, nameOf(t, f)) }
            val types = some.map { mime(it.second) }.distinct()
            val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
                type = types.singleOrNull() ?: "audio/*"
                if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                // the right to read goes with the clip: the extras alone do not carry it for several files
                clipData = ClipData.newRawUri("", uris[0]).also { c -> uris.drop(1).forEach { u -> c.addItem(ClipData.Item(u)) } }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val title = if (some.size == 1) some[0].first.displayTitle else tr("Песен: ${some.size}")
            open(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
        r.exceptionOrNull()?.let { e ->
            AppLog.e("share", "Не удалось поделиться", e)
            return tr("Не удалось поделиться: ${e.message ?: e.javaClass.simpleName}")
        }
        return when {
            files.size > MOST -> tr("За раз — не больше $MOST песен: взяты первые $MOST")
            files.size < tracks.size -> tr("Без файлов пропущено: ${tracks.size - files.size}")
            else -> null
        }
    }

    /** "Artist – Title.mp3", without the signs file systems do not take. */
    private fun nameOf(t: TrackInfo, f: File): String {
        val name = listOf(t.displayArtist, t.displayTitle).filter { it.isNotBlank() }.joinToString(" - ")
        val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(120).ifEmpty { f.nameWithoutExtension }
        return clean + "." + f.extension.ifEmpty { "mp3" }
    }

    private fun mime(f: File): String = when (f.extension.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a", "mp4", "m4b", "aac" -> "audio/mp4"
        "flac" -> "audio/flac"
        "ogg", "oga", "opus" -> "audio/ogg"
        "wav" -> "audio/x-wav"
        "wma" -> "audio/x-ms-wma"
        else -> "audio/*"
    }
}
