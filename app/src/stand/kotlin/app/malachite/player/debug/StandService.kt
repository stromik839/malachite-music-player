package app.malachite.player.debug

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.HardwareBuffer
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.SystemClock
import android.util.Size
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.malachite.player.MalachiteApp
import app.malachite.player.data.AppSettings
import app.malachite.player.data.Tab
import app.malachite.player.playback.PlayerUiState
import app.malachite.player.playback.Spectrum
import app.malachite.player.record.VideoRender
import app.malachite.player.ui.DialogRequest
import app.malachite.player.ui.LocalNavigator
import app.malachite.player.ui.MainScaffold
import app.malachite.player.ui.Navigator
import app.malachite.player.ui.Screen
import app.malachite.player.ui.theme.MalachiteTheme
import app.malachite.player.ui.theme.shade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.nio.ByteBuffer

/**
 * The test stand (debug build only): the whole app is drawn off the screen with a clock of its own,
 * tapped by made-up touches and photographed from inside – so its look and movement can be checked
 * without touching the phone's own screen, sound or the installed player. A song "plays" there
 * without any sound: its place moves by the clock and its samples go to the visualizer.
 *
 * adb shell am start-foreground-service -n app.malachite.player.stand/app.malachite.player.debug.StandService --es do shot --es name a --es id 1
 * The answer to every order is a line "id ok …" / "id FAIL …" in files/stand.log.
 */
class StandService : LifecycleService(), SavedStateRegistryOwner, ViewModelStoreOwner, OnBackPressedDispatcherOwner, ActivityResultRegistryOwner {
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore = ViewModelStore()
    override val onBackPressedDispatcher = OnBackPressedDispatcher { }
    override val activityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: androidx.core.app.ActivityOptionsCompat?) = Unit
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val turn = Mutex()
    private var ui: OffUi? = null
    private var own: android.hardware.display.VirtualDisplay? = null
    private var sound: SilentSong? = null
    private val answers by lazy { File(filesDir, "stand.log") }

    /** Puts the song asked for on, without a sound. */
    private fun putOn(i: Intent): String {
        val g = MalachiteApp.graph
        sound?.stop()
        val q = i.getStringExtra("song") ?: ""
        val all = g.library.tracks.value
        val t = all.firstOrNull { it.path.contains(q, true) || it.displayTitle.contains(q, true) } ?: throw IllegalStateException("no song: $q")
        val song = SilentSong(File(g.library.root, t.path), i.getIntExtra("at", 0).toLong(), i.getBooleanExtra("play", true))
        sound = song
        val hear = { g.player.stand = { song.positionMs() }; g.player.standPath = { t.path }; song.start() }
        val tell = { g.player.standState(PlayerUiState(connected = true, currentPath = t.path, isPlaying = song.playing, durationMs = t.durationMs, queue = all.map { it.path }, index = all.indexOf(t))) }
        // [lag]: so many frames pass between the screen hearing of the song and the player being in it (less than 0: the player is there first)
        val lag = i.getIntExtra("lag", 0)
        when {
            lag > 0 -> { tell(); ui!!.later(lag) { song.restart(); hear() } }
            lag < 0 -> { hear(); ui!!.later(-lag) { tell() } }
            else -> { hear(); tell() }
        }
        return t.path
    }

    override fun onCreate() {
        saved.performAttach()
        saved.performRestore(null)
        super.onCreate()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("stand", "Проверка плеера", NotificationManager.IMPORTANCE_MIN))
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "stand") else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(android.R.drawable.ic_menu_manage).setContentTitle("Malachite: проверка в фоне").build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(77, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(77, n)
        val i = intent ?: return START_NOT_STICKY
        val id = i.getStringExtra("id") ?: "?"
        scope.launch {
            turn.withLock {
                val r = runCatching { order(i) }
                answers.appendText(id + r.fold({ " ok $it" }, { " FAIL " + it.stackTraceToString().lineSequence().take(12).joinToString(" | ") }) + "\n")
            }
        }
        return START_NOT_STICKY
    }

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private suspend fun order(i: Intent): Any? {
        val g = MalachiteApp.graph
        val u = ui
        return when (val what = i.getStringExtra("do")) {
            // settings: a piece of JSON laid over the present ones
            "set" -> {
                val patch = json.parseToJsonElement(i.getStringExtra("json")!!).jsonObject
                g.settings.update { s ->
                    json.decodeFromJsonElement(AppSettings.serializer(), JsonObject(json.encodeToJsonElement(AppSettings.serializer(), s).jsonObject + patch))
                }
                "settings"
            }
            "get" -> json.encodeToString(AppSettings.serializer(), g.settings.value)
            "library" -> {
                val f = File(i.getStringExtra("path") ?: File(filesDir, "lib").path)
                g.settings.update { it.copy(termsAccepted = 999, onboardingDone = true, tourShown = true, whatsNewSeen = 999_999, autoImport = false, recapRemind = false, mainFolder = f.path) }
                val ok = withContext(Dispatchers.IO) { g.openLibrary(f) }
                withContext(Dispatchers.IO) { g.library.rescan() }
                "$ok ${g.library.tracks.value.size}: " + g.library.tracks.value.joinToString(";") { it.path }
            }
            // a display for the window of an activity (StandActivity), where dialogs and sheets open too: its number
            "display" -> {
                u?.close(); ui = null
                StandActivity.now?.finish(); StandActivity.now = null
                own?.release()
                own = virtualDisplay(this, i.getIntExtra("w", 1080), i.getIntExtra("h", 2400), i.getIntExtra("dpi", 440))
                "display ${own!!.display.displayId}"
            }
            "ui" -> {
                u?.close(); ui = null
                val activity = i.getBooleanExtra("activity", false)
                if (activity) { var k = 0; while (StandActivity.now == null && k++ < 200) delay(50) }
                ui = OffUi(this, if (activity) StandActivity.now ?: throw IllegalStateException("the activity did not start") else null, i.getIntExtra("w", 1080), i.getIntExtra("h", 2400), i.getIntExtra("dpi", 440), i.getIntExtra("top", 96), i.getIntExtra("bottom", 48))
                ui!!.run(i.getIntExtra("ms", 1500).toLong())
                "ui"
            }
            // the time goes by whole frames of a 60 Hz screen from now on, however long each of them takes (a slow emulator)
            "frames" -> { StandTime.whole = true; "whole frames" }
            "close" -> { u?.close(); ui = null; "closed" }
            "go" -> {
                val nav = u!!.nav
                val s = i.getStringExtra("screen")!!
                val arg = i.getStringExtra("arg")
                when {
                    s == "back" -> nav.back()
                    s == "player" -> nav.playerOpen = true
                    s == "list" -> nav.playerOpen = false
                    Tab.entries.any { it.name == s } -> nav.openTab(Tab.valueOf(s))
                    else -> nav.push(screen(s, arg))
                }
                u.run(i.getIntExtra("ms", 900).toLong())
                s
            }
            "song" -> { val path = putOn(i); u?.run(i.getIntExtra("ms", 1200).toLong()); path }
            "nosong" -> { sound?.stop(); g.player.standState(PlayerUiState(connected = true)); u?.run(600); "none" }
            "tap" -> { u!!.touch(listOf(i.getIntExtra("x", 0) to i.getIntExtra("y", 0)), i.getIntExtra("hold", 40).toLong()); u.run(i.getIntExtra("ms", 700).toLong()); "tap" }
            "swipe" -> {
                val (x0, y0) = i.getIntExtra("x", 0) to i.getIntExtra("y", 0)
                val (x1, y1) = i.getIntExtra("x2", 0) to i.getIntExtra("y2", 0)
                val steps = 24
                u!!.touch((0..steps).map { k -> (x0 + (x1 - x0) * k / steps) to (y0 + (y1 - y0) * k / steps) }, i.getIntExtra("dur", 300).toLong(), i.getBooleanExtra("up", true))
                u.run(i.getIntExtra("ms", 900).toLong())
                "swipe"
            }
            // the screen shown and the words of the message at the bottom, without a picture
            "where" -> "${u!!.nav.current} | ${u.nav.snackbar} | ${g.scanScheduler.searching.value}"
            // how long the visualizer's measuring takes for a second of sound
            "bench" -> withContext(Dispatchers.Default) {
                val rate = i.getIntExtra("rate", 44_100)
                val rnd = java.util.Random(1)
                val b = ByteBuffer.allocateDirect(4096 * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                repeat(4096 * 2) { b.putShort((rnd.nextGaussian() * 6000).toInt().coerceIn(-32000, 32000).toShort()) }
                Spectrum.startWatching()
                Spectrum.flush(rate, 2, androidx.media3.common.C.ENCODING_PCM_16BIT)
                var worst = 0L
                val times = (0 until 12).map {
                    val t0 = System.nanoTime()
                    repeat(rate / 4096 + 1) { b.rewind(); val t = System.nanoTime(); Spectrum.handleBuffer(b); worst = maxOf(worst, System.nanoTime() - t) }
                    (System.nanoTime() - t0) / 1000
                }
                Spectrum.stopWatching()
                "мкс на секунду звука: " + times.joinToString(" ") + ", самый долгий кусок ${worst / 1000} мкс"
            }
            // the message for sharing songs is made and looked at, never sent: no window opens
            "share" -> {
                val q = (i.getStringExtra("song") ?: "").split("|")
                val songs = g.library.tracks.value.filter { t -> q.any { t.path.contains(it, true) } }
                var seen = "nothing"
                val told = app.malachite.player.data.ShareSongs.share(songs) { chooser ->
                    val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
                    val clip = send.clipData!!
                    seen = "${send.action} ${send.type} «${chooser.getStringExtra(Intent.EXTRA_TITLE)}» " + (0 until clip.itemCount).joinToString("; ") { n ->
                        val uri = clip.getItemAt(n).uri
                        val name = contentResolver.query(uri, null, null, null, null)!!.use { c -> c.moveToFirst(); c.getString(c.getColumnIndexOrThrow("_display_name")) + " " + c.getLong(c.getColumnIndexOrThrow("_size")) }
                        name + " read " + contentResolver.openInputStream(uri)!!.use { it.readBytes().size } + " " + contentResolver.getType(uri)
                    }
                }
                "$told | $seen"
            }
            // what lies over something else or is cut off by the edge of the window: words, pictures with a name, buttons
            "crowd" -> u!!.crowd()
            // a dialog of the lists for the song [song]; "back" closes whatever is open
            "dialog" -> {
                val t = g.library.tracks.value.first { it.path.contains(i.getStringExtra("song") ?: "", true) }
                u!!.nav.show(when (val n = i.getStringExtra("name")!!) {
                    "AddToPlaylist" -> DialogRequest.AddToPlaylist(listOf(t.path)); "EditTags" -> DialogRequest.EditTags(t); "FindCover" -> DialogRequest.FindCover(listOf(t))
                    "FindLyrics" -> DialogRequest.FindLyrics(t); "Delete" -> DialogRequest.Delete(t); "Info" -> DialogRequest.Info(t)
                    "DeleteMany" -> DialogRequest.DeleteMany(g.library.tracks.value); "InfoMany" -> DialogRequest.InfoMany(g.library.tracks.value)
                    "EditTagsMany" -> DialogRequest.EditTagsMany(g.library.tracks.value); "HealSelected" -> DialogRequest.HealSelected(g.library.tracks.value.map { it.path })
                    else -> throw IllegalStateException("no dialog $n") })
                u.run(i.getIntExtra("ms", 700).toLong()); "open"
            }
            "back" -> { u!!.back(); u.run(i.getIntExtra("ms", 600).toLong()); "back" }
            // the button of that name is pressed, wherever it stands
            "press" -> { val r = u!!.press(i.getStringExtra("name")!!); u.run(i.getIntExtra("ms", 700).toLong()); r }
            // what a picture costs the main thread: composing and laying out, then drawing
            "cost" -> u!!.cost(i.getIntExtra("n", 300))
            // something is done, and every frame after it is compared with the one before: where the picture leaps instead of moving.
            // The clock goes by whole frames here. Into files/shots/NAME.txt: the change of each cell of the screen, frame by frame
            "leaps" -> {
                val dir = File(filesDir, "shots").also { it.mkdirs() }
                val u1 = u!!
                val name = i.getStringExtra("name")!!
                val keep = i.getIntExtra("keep", 0)
                val out = u1.leaps(i.getIntExtra("n", 70), i.getIntExtra("cols", 12), i.getIntExtra("rows", 40), { k, b -> if (keep > 0 && k % keep == 0) dir.resolve("%s_%03d.png".format(name, k)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }) {
                    if (i.hasExtra("song")) putOn(i)
                    // and more songs after it, one every [gap] frames: somebody taps "next" quickly
                    i.getStringExtra("then")?.split("|")?.forEachIndexed { k, q -> u1.later((k + 1) * i.getIntExtra("gap", 8)) { putOn(Intent(i).putExtra("song", q)) } }
                    if (i.hasExtra("toggle")) g.player.standState(g.player.state.value.let { it.copy(isPlaying = !it.isPlaying) })
                    if (i.hasExtra("shuffle")) g.player.standState(g.player.state.value.let { it.copy(shuffle = !it.shuffle) })
                    if (i.hasExtra("repeat")) g.player.standState(g.player.state.value.let { it.copy(repeatMode = (it.repeatMode + 1) % 3) })
                    if (i.hasExtra("fav")) g.library.toggleFavorite(g.player.state.value.currentPath!!)
                    i.getStringExtra("json")?.let { j -> g.settings.update { s -> json.decodeFromJsonElement(AppSettings.serializer(), JsonObject(json.encodeToJsonElement(AppSettings.serializer(), s).jsonObject + json.parseToJsonElement(j).jsonObject)) } }
                    if (i.hasExtra("x")) u1.poke(i.getIntExtra("x", 0), i.getIntExtra("y", 0))
                    when (val to = i.getStringExtra("screen")) { null -> {}; "back" -> u1.nav.back(); "player" -> u1.nav.playerOpen = true; "list" -> u1.nav.playerOpen = false
                        else -> if (Tab.entries.any { it.name == to }) u1.nav.openTab(Tab.valueOf(to)) else u1.nav.push(screen(to, i.getStringExtra("arg"))) }
                }
                dir.resolve("$name.txt").writeText(out)
                "leaps $name"
            }
            // another song: how long every frame of the change keeps the main thread
            // (--ez real true: with what the player really does then – the song is counted as played, its length comes once more)
            "change" -> { val u1 = u!!; u1.change(i.getIntExtra("n", 70)) {
                putOn(i)
                if (i.getBooleanExtra("real", false)) {
                    g.library.markPlayed(g.player.state.value.currentPath!!)
                    u1.later(6) { g.player.standState(g.player.state.value.let { it.copy(durationMs = it.durationMs + 26) }) }
                }
            } }
            // the cover, the colours and the words of a song are made ready, as they are for the one "next" leads to
            "ahead" -> {
                val t = g.library.tracks.value.first { it.path.contains(i.getStringExtra("song")!!, true) }
                app.malachite.player.data.CoverPrefetch.around(listOf(t.path), g.settings.value.shade(true), true)
                u?.run(i.getIntExtra("ms", 900).toLong()); "ahead"
            }
            // and what the main thread was doing in the meantime, by our own functions (a share of the looks at it)
            "why" -> { val u1 = u!!; val w = Watcher(Thread.currentThread(), i.getBooleanExtra("all", false)).also { it.start() }; val c = u1.change(i.getIntExtra("n", 70)) { putOn(i) }; w.on = false; w.join(); c.substringBefore(", долгие") + " || " + w.say(i.getIntExtra("top", 40)) }
            // how long the fonts take the first time (order it before "ui": later they are in memory)
            "fonts" -> app.malachite.player.data.FontChoice.entries.filter { it.res != 0 }.joinToString(" ") { f ->
                val t = System.nanoTime()
                app.malachite.player.ui.theme.ownTypeface(this, f, false)
                val a = System.nanoTime()
                app.malachite.player.ui.theme.ownTypeface(this, f, true)
                "${f.title} ${(a - t) / 1000}+${(System.nanoTime() - a) / 1000}"
            } + " мкс"
            "run" -> { u!!.run(i.getIntExtra("ms", 1000).toLong()); "ran" }
            "shot" -> { val f = File(filesDir, "shots").also { it.mkdirs() }.resolve(i.getStringExtra("name") + ".png"); u!!.shot(f, i.getFloatExtra("scale", 1f)); f.path }
            // a series of pictures, one every [every] ms
            "film" -> {
                val dir = File(filesDir, "shots").also { it.mkdirs() }
                val n = i.getIntExtra("n", 16)
                val every = i.getIntExtra("every", 100).toLong()
                // a touch first (a tap, or a finger going to x2, y2): what it sets going is filmed from its first moment
                val x = i.getIntExtra("x", -1)
                if (x >= 0) {
                    val y = i.getIntExtra("y", 0)
                    val x2 = i.getIntExtra("x2", x)
                    val y2 = i.getIntExtra("y2", y)
                    val path = if (x2 == x && y2 == y) listOf(x to y) else (0..24).map { k -> (x + (x2 - x) * k / 24) to (y + (y2 - y) * k / 24) }
                    // [along]: pictures of the way of the finger too, every so many steps of it
                    val along = i.getIntExtra("along", 0)
                    u!!.touch(path, i.getIntExtra("dur", if (path.size > 1) 400 else 40).toLong(), i.getBooleanExtra("up", true)) { k ->
                        if (along > 0 && k % along == 0) u.still { u.shot(dir.resolve("%s_a%02d.png".format(i.getStringExtra("name"), k)), i.getFloatExtra("scale", 0.4f)) }
                    }
                }
                // or another song, or play and pause
                if (i.hasExtra("song")) putOn(i)
                if (i.hasExtra("toggle")) g.player.standState(g.player.state.value.let { it.copy(isPlaying = !it.isPlaying) })
                repeat(n) { k -> u!!.run(every); u.still { u.shot(dir.resolve("%s_%03d.png".format(i.getStringExtra("name"), k)), i.getFloatExtra("scale", 0.4f)) } }
                "film $n"
            }
            // the background video of a song, as the app makes it; quiet: no notification with a vibration at the end
            "render" -> {
                val q = i.getStringExtra("song") ?: ""
                val t = g.library.tracks.value.first { it.path.contains(q, true) }
                val w = i.getIntExtra("w", 1080)
                val h = i.getIntExtra("h", 1500)
                VideoRender.panelSize = Size(w, h)
                VideoRender.frameInPanel = 0f to h * 0.92f
                VideoRender.cropInPanel = android.graphics.Rect(0, (h * 0.04f).toInt(), w, (h * 0.88f).toInt())
                VideoRender.quiet = true
                val t0 = SystemClock.elapsedRealtime()
                val why = VideoRender.start(this, t.path, i.getIntExtra("at", 0).toLong(), i.getIntExtra("ms", 15_000).toLong())
                if (why != null) throw IllegalStateException(why)
                delay(500)
                while (VideoRender.progress.value != null) delay(100)
                "${VideoRender.lastResult} за ${SystemClock.elapsedRealtime() - t0} мс"
            }
            "stop" -> { sound?.stop(); u?.close(); ui = null; g.player.stand = null; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); "stopped" }
            else -> throw IllegalStateException("unknown order $what")
        }
    }

    private fun screen(name: String, arg: String?): Screen = when (name) {
        "ArtistDetail" -> Screen.ArtistDetail(arg!!)
        "AlbumDetail" -> Screen.AlbumDetail(arg!!)
        "PlaylistDetail" -> Screen.PlaylistDetail(arg!!)
        "Folder" -> Screen.Folder(arg ?: "")
        "LyricsSync" -> Screen.LyricsSync(arg!!)
        "LyricsEdit" -> Screen.LyricsEdit(arg!!)
        "StatsMore" -> Screen.StatsMore()
        "Recap" -> Screen.Recap(arg == "year")
        "Online" -> Screen.Online()
        else -> Screen::class.java.declaredClasses.first { it.simpleName == name }.getField("INSTANCE").get(null) as Screen
    }

    override fun onDestroy() {
        sound?.stop()
        ui?.close()
        viewModelStore.clear()
        super.onDestroy()
    }
}

/** The time of the stand: the phone's own without what was spent on taking pictures, or whole frames one after another. */
private object StandTime {
    @Volatile var skew = 0L
    @Volatile var whole = false
    fun ms() = (System.nanoTime() - skew) / 1_000_000
}

/** A song that "plays" without any sound: its place goes by the clock, its samples go to the visualizer. */
private class SilentSong(private val file: File, private val fromMs: Long, val playing: Boolean) {
    @Volatile private var t0 = StandTime.ms()
    @Volatile private var stopped = false
    fun positionMs(): Long = if (playing) fromMs + (StandTime.ms() - t0) else fromMs
    fun restart() { t0 = StandTime.ms() }
    fun stop() { stopped = true }

    fun start() {
        if (!playing || !file.isFile) return
        Thread({ runCatching { feed() } }, "stand-song").start()
    }

    private fun feed() {
        val ex = MediaExtractor().apply { setDataSource(file.path) }
        val n = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        val f = ex.getTrackFormat(n)
        ex.selectTrack(n)
        ex.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).apply { configure(f, null, null, 0); start() }
        val info = MediaCodec.BufferInfo()
        Spectrum.flush(f.getInteger(MediaFormat.KEY_SAMPLE_RATE), f.getInteger(MediaFormat.KEY_CHANNEL_COUNT), androidx.media3.common.C.ENCODING_PCM_16BIT)
        var ended = false
        while (!stopped) {
            Spectrum.heard(positionMs() * 1000)
            if (!ended) {
                val i = dec.dequeueInputBuffer(2_000)
                if (i >= 0) {
                    val size = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                    if (size < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); ended = true } else { dec.queueInputBuffer(i, 0, size, ex.sampleTime, 0); ex.advance() }
                }
            }
            val o = dec.dequeueOutputBuffer(info, 2_000)
            if (o < 0) { if (o == MediaCodec.INFO_TRY_AGAIN_LATER) Thread.sleep(2); continue }
            // the player decodes a little ahead of what is heard
            while (!stopped && info.presentationTimeUs / 1000 > positionMs() + 250) { Spectrum.heard(positionMs() * 1000); Thread.sleep(8) }
            Spectrum.inputAt(info.presentationTimeUs)
            Spectrum.handleBuffer(dec.getOutputBuffer(o)!!)
            dec.releaseOutputBuffer(o, false)
        }
        dec.release(); ex.release()
    }
}

/** Looks at [thread] every two milliseconds and remembers which of our functions it was in. */
private class Watcher(private val thread: Thread, private val all: Boolean) : Thread("stand-watch") {
    @Volatile var on = true
    private val inside = HashMap<String, Int>()
    private val last = HashMap<String, Int>()
    private var busy = 0
    override fun run() {
        priority = MAX_PRIORITY
        while (on) {
            val st = thread.stackTrace
            if (st.isNotEmpty() && st.none { it.methodName == "nativePollOnce" }) {
                busy++
                val own = st.filter { (all || it.className.startsWith("app.malachite")) && !it.className.contains("debug.") && !it.methodName.contains("\$r8\$") }.map { it.className.substringAfterLast('.').substringBefore('$') + "." + (if (it.methodName.startsWith("invoke")) it.className.substringAfter('$', "").take(60) else it.methodName) }
                own.distinct().forEach { inside.merge(it, 1, Int::plus) }
                last.merge((own.firstOrNull() ?: "-") + " <- " + st.first().let { it.className.substringAfterLast('.') + "." + it.methodName }.take(50), 1, Int::plus)
            }
            sleep(2)
        }
    }
    fun say(top: Int): String = "занят в $busy взглядах; внутри: " + inside.entries.sortedByDescending { it.value }.take(top).joinToString("; ") { "${it.value * 100 / busy.coerceAtLeast(1)}% ${it.key}" }
}

/** How many frames before something is done are compared too. */
private const val BEFORE = 2

/** A display nobody sees. */
private fun virtualDisplay(svc: StandService, w: Int, h: Int, dpi: Int): android.hardware.display.VirtualDisplay =
    svc.getSystemService(DisplayManager::class.java).createVirtualDisplay("malachite-stand", w, h, dpi, Surface(SurfaceTexture(0).apply { setDefaultBufferSize(w, h) }), 0)

/** The whole app composed on an invisible display of its own (or in the window of [host] there) and drawn when asked. */
private class OffUi(svc: StandService, private val host: StandActivity?, private val w: Int, private val h: Int, dpi: Int, private val top: Int, private val bottom: Int) {
    val nav = Navigator(MalachiteApp.graph.settings.value.tabs.firstOrNull() ?: Tab.SONGS)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val display = if (host == null) virtualDisplay(svc, w, h, dpi) else null
    private val presentation = if (host == null) android.app.Presentation(svc, display!!.display, android.R.style.Theme_Material_NoActionBar) else null
    private val clock = BroadcastFrameClock()
    /** The main thread's own time (not its waiting for the graphics) spent on effects, ns. */
    private var effects = 0L
    private val counted = object : kotlinx.coroutines.CoroutineDispatcher() {
        private val h = androidx.core.os.HandlerCompat.createAsync(android.os.Looper.getMainLooper())
        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
            h.post { val t = android.os.Debug.threadCpuTimeNanos(); block.run(); effects += android.os.Debug.threadCpuTimeNanos() - t }
        }
    }
    private val recomposer = Recomposer(counted + clock)
    private val job = scope.launch(app.malachite.player.ui.SteadyClock(clock) + counted) { recomposer.runRecomposeAndApplyChanges() }
    private val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2, HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_CPU_READ_OFTEN)
    val view: ComposeView = ComposeView(host ?: presentation!!.context).apply {
        setViewTreeLifecycleOwner(svc)
        setViewTreeSavedStateRegistryOwner(svc)
        setViewTreeViewModelStoreOwner(svc)
        setParentCompositionContext(recomposer)
        setContent {
            val g = MalachiteApp.graph
            val settings by g.settings.state.collectAsState()
            val player by g.player.state.collectAsState()
            val playing = player.currentPath?.let { g.library.track(it) }
            app.malachite.player.ui.theme.coverPick = settings.coverPick
            val scheme = app.malachite.player.ui.theme.rememberSettledScheme(
                app.malachite.player.ui.theme.rememberCoverScheme(playing, settings.shade(true), settings.coverColorsEverywhere), covered = nav.covered,
            )
            CompositionLocalProvider(app.malachite.player.ui.components.LocalSeen provides remember { { !nav.unseen } }) { MalachiteTheme(settings, scheme) {
                CompositionLocalProvider(
                    LocalNavigator provides nav, LocalOnBackPressedDispatcherOwner provides svc, LocalActivityResultRegistryOwner provides svc,
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                        Box(Modifier.fillMaxSize()) { MainScaffold() }
                    }
                }
            } }
        }
    }

    init {
        if (host != null) host.setContentView(view) else presentation!!.apply { setContentView(view); show() }
    }

    private fun lay() {
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
    }

    private fun insets() {
        val i = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), androidx.core.graphics.Insets.of(0, top, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), androidx.core.graphics.Insets.of(0, 0, 0, bottom)).build()
        ViewCompat.dispatchApplyWindowInsets(view, i)
    }

    /** Where the time of the last frame went (ns): telling the changes, the frame itself, what waited on the thread, laying out. */
    private val parts = LongArray(4)
    /** The main thread's own time the last frame took: composing, effects, laying out (ns). */
    private var cpu = 0L

    /** Time that passed while pictures were taken: the app's movements do not notice it. */
    private var skew by StandTime::skew
    private var sent = 0L
    private var count = 0
    private val todo = ArrayList<Pair<Int, () -> Unit>>()

    /** [act] is done at the start of the [frames]-th frame from now. */
    fun later(frames: Int, act: () -> Unit) { todo += count + frames to act }

    suspend fun still(work: suspend () -> Unit) { val t = System.nanoTime(); work(); skew += System.nanoTime() - t }

    private suspend fun frame() {
        effects = 0L
        val own = android.os.Debug.threadCpuTimeNanos()
        val a = System.nanoTime()
        Snapshot.sendApplyNotifications()
        val b = System.nanoTime()
        count++
        todo.filter { it.first <= count }.let { due -> if (due.isNotEmpty()) { todo.removeAll(due); due.forEach { it.second() }; Snapshot.sendApplyNotifications() } }
        sent = System.nanoTime() - skew
        clock.sendFrame(sent)
        val composed = android.os.Debug.threadCpuTimeNanos() - own
        val c = System.nanoTime()
        yield(); yield()
        val d = System.nanoTime()
        val lay0 = android.os.Debug.threadCpuTimeNanos()
        lay()
        cpu = composed + effects + android.os.Debug.threadCpuTimeNanos() - lay0
        parts[0] = b - a; parts[1] = c - b; parts[2] = d - c; parts[3] = System.nanoTime() - d
    }

    /** The app lives for [ms] of real time. */
    suspend fun run(ms: Long) {
        val end = SystemClock.uptimeMillis() + ms
        insets()
        if (StandTime.whole) { repeat((ms * 60 / 1000).toInt() + 1) { step(); delay(1) }; return }
        while (SystemClock.uptimeMillis() < end) { val t = SystemClock.uptimeMillis(); frame(); delay((14 - (SystemClock.uptimeMillis() - t)).coerceAtLeast(1)) }
    }

    /** A finger that goes through [points] in [ms]. */
    suspend fun touch(points: List<Pair<Int, Int>>, ms: Long, up: Boolean = true, each: suspend (Int) -> Unit = {}) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, x: Int, y: Int) {
            // a menu that is open lies over the app and takes the touch
            val target = windows().lastOrNull { (v, at) -> x in at[0]..at[0] + v.width && y in at[1]..at[1] + v.height } ?: (view as View to intArrayOf(0, 0))
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, (x - target.second[0]).toFloat(), (y - target.second[1]).toFloat(), 0)
            e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            target.first.dispatchTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, points[0].first, points[0].second)
        val per = (ms / points.size.coerceAtLeast(1)).coerceAtLeast(1)
        points.forEachIndexed { k, p -> run(per); if (points.size > 1) send(MotionEvent.ACTION_MOVE, p.first, p.second); each(k) }
        if (up) send(MotionEvent.ACTION_UP, points.last().first, points.last().second)
        frame()
    }

    /** The windows over the app (open menus), with their places. */
    private fun windows(): List<Pair<View, IntArray>> = if (Build.VERSION.SDK_INT < 29) emptyList() else
        android.view.inspector.WindowInspector.getGlobalWindowViews()
            .filter { it !== view.rootView && it.display?.displayId == view.display?.displayId && it.isShown }
            .map { it to IntArray(2).also { at -> it.getLocationOnScreen(at) } }

    suspend fun cost(n: Int): String {
        val first = LongArray(n)
        val sum = LongArray(4)
        val second = LongArray(n)
        insets()
        for (k in 0 until n) {
            val t0 = System.nanoTime()
            frame()
            val t1 = System.nanoTime()
            val c = reader.surface.lockHardwareCanvas()
            view.draw(c)
            reader.surface.unlockCanvasAndPost(c)
            val t2 = System.nanoTime()
            first[k] = t1 - t0
            for (q in 0 until 4) sum[q] += parts[q]
            second[k] = t2 - t1
            reader.acquireLatestImage()?.close()
            delay((11 - (t2 - t0) / 1_000_000).coerceAtLeast(1))
        }
        fun say(a: LongArray): String { a.sort(); return "%.2f (5 %% дольше %.2f)".format(a.average() / 1e6, a[(a.size * 0.95).toInt()] / 1e6) }
        val split = "изменения %.2f, кадр %.2f, чужое на потоке %.2f, раскладка %.2f".format(sum[0] / 1e6 / n, sum[1] / 1e6 / n, sum[2] / 1e6 / n, sum[3] / 1e6 / n)
        return "мс на кадр: сборка ${say(first)} ($split), рисование ${say(second)}"
    }

    /** After [act]: when each of the next [n] frames came (ms) and how long it was put together and drawn; the short ones are only counted. */
    suspend fun change(n: Int, act: () -> Unit): String {
        insets()
        repeat(5) { frame(); delay(11) }
        val from = System.nanoTime()
        act()
        val said = StringBuilder()
        var all = 0L
        var short = 0
        val own = StringBuilder()
        repeat(n) {
            val t0 = System.nanoTime()
            frame()
            val t1 = System.nanoTime()
            val put = cpu
            val c = reader.surface.lockHardwareCanvas()
            val draw0 = android.os.Debug.threadCpuTimeNanos()
            view.draw(c)
            own.append(' ').append(put / 100_000).append('+').append((android.os.Debug.threadCpuTimeNanos() - draw0) / 100_000)
            reader.surface.unlockCanvasAndPost(c)
            val t2 = System.nanoTime()
            reader.acquireLatestImage()?.close()
            all += t2 - t0
            if (t2 - t0 > 9_000_000) said.append(" ${(t0 - from) / 1_000_000}:${(t1 - t0) / 1_000_000}(${parts.joinToString("+") { "${it / 1_000_000}" }})+${(t2 - t1) / 1_000_000}") else short++
            delay((11 - (t2 - t0) / 1_000_000).coerceAtLeast(1))
        }
        return "всего ${all / 1_000_000} мс, свои (десятые мс, сборка+рисование):$own; коротких $short, долгие (когда:сборка+рисование):$said"
    }

    /** The next frame of a 60 Hz screen, whatever the clock says. */
    private suspend fun step() { skew = System.nanoTime() - (sent + 16_666_667L); frame() }

    private fun root(v: View): androidx.compose.ui.node.RootForTest? =
        v as? androidx.compose.ui.node.RootForTest ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { root(g.getChildAt(it)) } }

    /** What is on the screen and where: the open window (a dialog, a sheet), or the app itself where none is open. */
    private fun shown(): Pair<androidx.compose.ui.node.RootForTest, IntArray> =
        windows().asReversed().firstNotNullOfOrNull { (v, at) -> root(v)?.let { it to IntArray(2).also { a -> (it as View).getLocationOnScreen(a) } } } ?: (root(view)!! to IntArray(2))

    /** Closes what is open, as the button «back» does. */
    fun back() {
        val v = windows().lastOrNull()?.first
        if (v == null) { nav.back(); return }
        val t = SystemClock.uptimeMillis()
        for (a in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) v.dispatchKeyEvent(android.view.KeyEvent(t, t, a, android.view.KeyEvent.KEYCODE_BACK, 0))
    }

    /** Presses the first thing called [name] (its words or what a screen reader says of it). */
    fun press(name: String): String {
        val props = androidx.compose.ui.semantics.SemanticsProperties
        val n = shown().first.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull { n ->
            n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) &&
                (n.config.getOrElse(props.Text) { emptyList() }.any { it.text == name } || n.config.getOrElse(props.ContentDescription) { emptyList() }.any { it == name })
        } ?: throw IllegalStateException("nothing is called «$name»")
        n.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action?.invoke()
        return "pressed"
    }

    /** Names the things on the screen that lie over one another or reach over its edges (things in a list that scrolls may). */
    suspend fun crowd(): String {
        frame()
        class Thing(val node: androidx.compose.ui.semantics.SemanticsNode, val name: String, val seen: androidx.compose.ui.geometry.Rect, val cut: Boolean)
        val (root, place) = shown()
        val over = windows().isNotEmpty()
        val (up0, down0) = if (over) 0 to h else top to h - bottom
        val from = androidx.compose.ui.geometry.Offset(place[0].toFloat(), place[1].toFloat())
        fun up(n: androidx.compose.ui.semantics.SemanticsNode) = generateSequence(n.parent) { it.parent }
        val props = androidx.compose.ui.semantics.SemanticsProperties
        val things = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).mapNotNull { n ->
            val words = n.config.getOrElse(props.Text) { emptyList() }.joinToString(" ") { it.text }.ifBlank { n.config.getOrElse(props.ContentDescription) { emptyList() }.joinToString(" ") }
            // (a page under the song screen is not there for anybody; words drawn one over another while one of them leaves are)
            if (words.isBlank() || words == "Close sheet" || up(n).any { it.config.isClearingSemantics }) return@mapNotNull null
            val at = n.positionInRoot + from
            val scrolls = up(n).any { it.config.contains(props.VerticalScrollAxisRange) || it.config.contains(props.HorizontalScrollAxisRange) }
            val whole = androidx.compose.ui.geometry.Rect(at, androidx.compose.ui.geometry.Size(n.size.width.toFloat(), n.size.height.toFloat()))
            val seen = n.boundsInRoot.translate(from)
            if (whole.isEmpty) null else Thing(n, words.take(28), if (scrolls) seen else whole, !scrolls && (whole.left < -1 || whole.right > w + 1 || whole.top < up0 - 1 || whole.bottom > down0 + 1))
        }.filter { it.seen.width > 1 && it.seen.height > 1 }
        val said = ArrayList<String>()
        things.filter { it.cut }.forEach { said += "за краем «${it.name}» ${it.seen.left.toInt()},${it.seen.top.toInt()}-${it.seen.right.toInt()},${it.seen.bottom.toInt()}" }
        for (i in things.indices) for (j in i + 1 until things.size) {
            val a = things[i]; val b = things[j]
            val x = a.seen.intersect(b.seen)
            if (x.width < 3 || x.height < 3) continue
            val least = minOf(a.seen.width * a.seen.height, b.seen.width * b.seen.height)
            if (x.width * x.height < 0.12f * least || up(a.node).any { it.id == b.node.id } || up(b.node).any { it.id == a.node.id }) continue
            said += "«${a.name}» на «${b.name}» (${(100 * x.width * x.height / least).toInt()} %)"
        }
        return if (said.isEmpty()) "чисто, вещей ${things.size}" else said.take(14).joinToString("; ")
    }

    /** A tap without waiting for anything after it. */
    fun poke(x: Int, y: Int) {
        val t = SystemClock.uptimeMillis()
        for ((a, at) in listOf(MotionEvent.ACTION_DOWN to t, MotionEvent.ACTION_UP to t + 40)) {
            val e = MotionEvent.obtain(t, at, a, x.toFloat(), y.toFloat(), 0); e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; view.dispatchTouchEvent(e); e.recycle()
        }
    }

    /**
     * [act], then [n] frames of a 60 Hz screen, each compared with the one before: the mean change (of 255) of
     * each of [cols] × [rows] cells, one line a cell, one number a frame. [each] gets the pictures. The first two
     * numbers are from before [act]: what was moving already is none of its doing.
     */
    suspend fun leaps(n: Int, cols: Int, rows: Int, each: (Int, Bitmap) -> Unit, act: () -> Unit): String {
        insets()
        repeat(6) { step(); delay(4) }
        var last = picture()
        val a = IntArray(w * h)
        val b = IntArray(w * h)
        last.getPixels(a, 0, w, 0, 0, w, h)
        val sums = Array(cols * rows) { FloatArray(n + BEFORE) }
        for (k in 0 until n + BEFORE) {
            if (k == BEFORE) act()
            step()
            val now = picture()
            if (k >= BEFORE) each(k - BEFORE, now)
            now.getPixels(b, 0, w, 0, 0, w, h)
            withContext(Dispatchers.Default) {
                val add = LongArray(cols * rows)
                for (y in 0 until h) {
                    val r = y * rows / h * cols
                    val from = y * w
                    for (x in 0 until w) {
                        val p = a[from + x]; val q = b[from + x]
                        if (p != q) add[r + x * cols / w] += maxOf(kotlin.math.abs((p shr 16 and 255) - (q shr 16 and 255)), kotlin.math.abs((p shr 8 and 255) - (q shr 8 and 255)), kotlin.math.abs((p and 255) - (q and 255))).toLong()
                    }
                }
                val area = (w.toFloat() / cols) * (h.toFloat() / rows)
                for (c in add.indices) sums[c][k] = add[c] / area
            }
            b.copyInto(a)
            last = now
        }
        return "$cols $rows $n $w $h $BEFORE\n" + sums.joinToString("\n") { it.joinToString(" ") { v -> if (v == 0f) "0" else "%.2f".format(java.util.Locale.US, v) } }
    }

    suspend fun shot(file: File, scale: Float) {
        frame()
        val cut = picture()
        withContext(Dispatchers.IO) {
            val out = if (scale == 1f) cut else Bitmap.createScaledBitmap(cut, (w * scale).toInt(), (h * scale).toInt(), true)
            file.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** The app as it is drawn now. */
    private suspend fun picture(): Bitmap {
        // a picture left from before is not taken for this one
        while (true) (reader.acquireLatestImage() ?: break).close()
        val s = reader.surface
        val c = s.lockHardwareCanvas()
        c.drawColor(android.graphics.Color.BLACK)
        view.draw(c)
        for ((v, at) in windows()) { c.save(); c.translate(at[0].toFloat(), at[1].toFloat()); v.draw(c); c.restore() }
        s.unlockCanvasAndPost(c)
        return withContext(Dispatchers.IO) {
            var img = reader.acquireLatestImage()
            var tries = 0
            // (a busy emulator may take seconds)
            while (img == null && tries++ < 2000) { Thread.sleep(5); img = reader.acquireLatestImage() }
            val im = img ?: throw IllegalStateException("no picture")
            val p = im.planes[0]
            val full = Bitmap.createBitmap(p.rowStride / p.pixelStride, h, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(p.buffer as ByteBuffer)
            im.close()
            Bitmap.createBitmap(full, 0, 0, w, h)
        }
    }

    fun close() {
        runCatching { view.disposeComposition(); presentation?.dismiss() }
        recomposer.cancel(); job.cancel()
        display?.release(); reader.close()
    }
}
