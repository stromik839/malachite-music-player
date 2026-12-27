package app.malachite.player.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.malachite.core.i18n.tr
import app.malachite.player.MalachiteApp
import app.malachite.player.data.AppLog
import app.malachite.player.ui.nowplaying.LyricsGuide
import app.malachite.player.ui.theme.CoverColors
import app.malachite.player.ui.theme.shade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.nio.ByteBuffer

/**
 * A lyrics video made frame by frame instead of recorded from the screen: the lyrics are drawn off
 * the screen with a clock of their own, exactly so many frames for every second of the song, however
 * long a frame takes to draw. Nothing has to stay open: it goes on in the background and says when
 * the video is ready (a notification with a vibration).
 *
 * What the video shows is decided once, at its start ([LyricsGuide.Scene]): the lyrics, the look, the
 * frame. Whatever is opened, turned or set in the app meanwhile does not get into it (the middle of
 * the frame used to wander off when another song was opened while a video was being made).
 */
object VideoRender {
    /** The lyrics panel as the screen last had it: its size, its frame, the part a video keeps. */
    @Volatile var panelSize: Size? = null
    @Volatile var frameInPanel: Pair<Float, Float>? = null
    @Volatile var cropInPanel: Rect? = null

    /** 0…1 while a video is being made, null otherwise. */
    private val _progress = MutableStateFlow<Float?>(null)
    val progress: StateFlow<Float?> = _progress.asStateFlow()
    internal fun setProgress(p: Float?) { _progress.value = p }

    /** For the test stand: no notification at the end; what came out of the last video. */
    @Volatile internal var quiet = false
    @Volatile internal var lastResult: String? = null

    fun start(context: Context, path: String, fromMs: Long, lengthMs: Long): String? {
        if (_progress.value != null) return tr("Видео уже делается")
        val size = panelSize ?: return tr("Сначала откройте текст песни на экране плеера")
        val crop = cropInPanel ?: return tr("Сначала откройте текст песни на экране плеера")
        val frame = frameInPanel ?: return tr("Сначала откройте текст песни на экране плеера")
        // never past the end of the song (the picture ran on after the sound had stopped)
        val dur = MalachiteApp.graph.library.track(path)?.durationMs ?: 0L
        val length = if (dur > 0) minOf(lengthMs, dur - fromMs) else lengthMs
        if (length < 500) return tr("До конца песни слишком мало")
        val i = Intent(context, RenderService::class.java)
            .putExtra("path", path).putExtra("from", fromMs).putExtra("length", length)
            .putExtra("w", size.width).putExtra("h", size.height).putExtra("crop", crop)
            .putExtra("top", frame.first).putExtra("bottom", frame.second)
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        _progress.value = 0f
        return null
    }

    fun cancel(context: Context) {
        context.startService(Intent(context, RenderService::class.java).setAction(RenderService.CANCEL))
    }
}

class RenderService : LifecycleService(), SavedStateRegistryOwner, ViewModelStoreOwner {
    companion object {
        const val CANCEL = "app.malachite.player.record.CANCEL_RENDER"
        private const val CHANNEL = "render"
        private const val CHANNEL_DONE = "render_done"
        private const val NOTE = 8
        private const val NOTE_DONE = 9
        private const val FADE_MS = 1200L
        /** The colours and the background of the cover are waited for at most this long. */
        private const val READY_MS = 4000L
    }

    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    @Volatile private var cancelled = false

    override fun onCreate() {
        saved.performAttach()
        saved.performRestore(null)
        super.onCreate()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == CANCEL) { cancelled = true; return START_NOT_STICKY }
        if (job != null) return START_NOT_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Видео с текстом: делается"), NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, tr("Видео с текстом: готово"), NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true); vibrationPattern = longArrayOf(0, 180, 120, 260)
            })
        }
        val n = progressNote(0)
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(NOTE, n)
        val path = intent?.getStringExtra("path")
        @Suppress("DEPRECATION") val crop = intent?.getParcelableExtra<Rect>("crop")
        if (path == null || crop == null) { finish(null, tr("Нечего делать")); return START_NOT_STICKY }
        val from = intent.getLongExtra("from", 0)
        val length = intent.getLongExtra("length", 30_000)
        val w = intent.getIntExtra("w", 1080)
        val h = intent.getIntExtra("h", 1400)
        val frame = intent.getFloatExtra("top", 0f) to intent.getFloatExtra("bottom", h.toFloat())
        job = scope.launch {
            val r = runCatching { render(path, from, length, w, h, crop, frame) }
            r.onFailure { AppLog.e("render", "Видео не сделано", it) }
            finish(r.getOrNull(), r.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName })
        }
        return START_NOT_STICKY
    }

    private fun progressNote(percent: Int): Notification {
        val stop = PendingIntent.getService(this, 1, Intent(this, RenderService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(tr("Делается видео с текстом"))
            .setContentText(tr("$percent % — можно пользоваться другими приложениями"))
            .setProgress(100, percent, false)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, tr("Отменить"), stop).build())
            .build()
    }

    /** Draws every frame off the screen and encodes it; returns where the video was saved. */
    private suspend fun render(path: String, fromMs: Long, lengthMs: Long, w: Int, h: Int, cropIn: Rect, frame: Pair<Float, Float>): String {
        val g = MalachiteApp.graph
        val track = g.library.track(path) ?: throw IllegalStateException(tr("Песня не найдена"))
        // everything the video is made of, as it is now
        val settings = g.settings.value.let {
            it.copy(lyricsFontSize = it.recordFontSize ?: it.lyricsFontSize, lyricsAnchorShift = it.recordAnchorShift ?: it.lyricsAnchorShift)
        }
        val lyrics = withContext(Dispatchers.IO) { g.library.loadLyrics(track) }
        val scene = LyricsGuide.Scene(settings, lyrics, frame)
        val fps = settings.recordFps.coerceIn(24, 120)
        val fadeIn = settings.recordFadeIn
        val fadeOut = settings.recordFadeOut
        // even sides inside the panel (encoders want even sides)
        val cl = cropIn.left.coerceIn(0, w - 2)
        val ct = cropIn.top.coerceIn(0, h - 2)
        val cw = ((cropIn.right.coerceAtMost(w) - cl) / 2 * 2).coerceAtLeast(2)
        val ch = ((cropIn.bottom.coerceAtMost(h) - ct) / 2 * 2).coerceAtLeast(2)
        val frames = (lengthMs * fps / 1000).toInt().coerceAtLeast(1)
        val lengthUs = frames * 1_000_000L / fps

        // the sound first (a few seconds): it is laid between the pictures while they come
        val sound = scope.async(Dispatchers.IO) {
            val at = (fromMs - settings.videoSoundShiftMs) * 1000L
            runCatching { SongSound(File(g.library.root, path), at.coerceAtLeast(0), lengthUs, if (fadeIn) FADE_MS * 1000 else 0, if (fadeOut) FADE_MS * 1000 else 0) }
                .onFailure { AppLog.e("render", "Звук песни не взят", it) }.getOrNull()
        }

        // an invisible screen of the panel's size for the lyrics to live on
        val dm = getSystemService(DisplayManager::class.java)
        val dummy = SurfaceTexture(0).apply { setDefaultBufferSize(w, h) }
        val dummySurface = Surface(dummy)
        val display: VirtualDisplay = dm.createVirtualDisplay("malachite-render", w, h, resources.displayMetrics.densityDpi, dummySurface, 0)
        val presentation = android.app.Presentation(this, display.display, android.R.style.Theme_Material_NoActionBar)

        // the clock of the lyrics: a frame is shown only when this one ticks
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(Dispatchers.Main + clock)
        val recomposing = scope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val songAt = mutableLongStateOf(fromMs)
        // the colours and the frosted cover are made on other threads: the video begins once they are there
        val byCover = settings.coverColorsInPlayer || settings.coverColorsEverywhere
        val shade = settings.shade(true)
        val key = app.malachite.player.data.coverKey(track.path, track.lastModified)
        fun coverReady(): Boolean {
            if (!track.hasArtwork) return true
            val colours = !byCover || CoverColors.cached(key, shade) != null || CoverColors.isKnownNone(key, shade)
            return colours && (!settings.coverColorsInPlayer || app.malachite.player.data.Frost.cached(key) != null)
        }
        val view = ComposeView(presentation.context).apply {
            setViewTreeLifecycleOwner(this@RenderService)
            setViewTreeSavedStateRegistryOwner(this@RenderService)
            setViewTreeViewModelStoreOwner(this@RenderService)
            setParentCompositionContext(recomposer)
            setContent {
                val scheme = app.malachite.player.ui.theme.rememberCoverScheme(track, shade, byCover)
                val frost = if (settings.coverColorsInPlayer) app.malachite.player.ui.components.rememberFrost(track) else null
                app.malachite.player.ui.theme.MalachiteTheme(settings, scheme) {
                    CompositionLocalProvider(
                        app.malachite.player.ui.LocalNavigator provides remember { app.malachite.player.ui.Navigator(app.malachite.player.data.Tab.SONGS) },
                        LyricsGuide.LocalScene provides scene,
                    ) {
                        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                            Box(Modifier.fillMaxSize()) {
                                if (settings.coverColorsInPlayer) app.malachite.player.ui.components.FrostLayer(frost, 0.25f, false)
                                app.malachite.player.ui.nowplaying.LyricsPanel(track) { songAt.longValue }
                            }
                        }
                    }
                }
            }
        }
        presentation.setContentView(view)
        presentation.show()

        /** One tick: the song at [tMs], the animations at [ns]; everything that follows from it is done before it returns. */
        suspend fun tick(tMs: Long, ns: Long) {
            songAt.longValue = tMs
            Snapshot.sendApplyNotifications()
            // the composition learns of the new place and gets in line for the frame first
            yield()
            clock.sendFrame(ns)
            // it is composed, the animations take their next step, what they started begins
            repeat(4) { yield() }
            view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, w, h)
        }

        val name = "Malachite-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date()) + ".mp4"
        val file = File(cacheDir, name).also { it.delete() }
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        var writer: FrameWriter? = null
        val black = android.graphics.Paint()
        try {
            // getting ready, on the wall clock: the song stands at its start until all the pictures are there
            var ns = 0L
            val stepNs = 1_000_000_000L / fps
            val since = android.os.SystemClock.uptimeMillis()
            while (true) {
                tick(fromMs, ns)
                ns += stepNs
                delay(6)
                val waited = android.os.SystemClock.uptimeMillis() - since
                if (waited > READY_MS || (waited > 400 && coverReady())) break
            }
            // a second of the song before the first frame: the line sung at the start is in its place, the ones around it are soft
            for (k in fps downTo 1) { tick((fromMs - k * 1000L / fps).coerceAtLeast(0), ns); ns += stepNs }

            val audio = sound.await()
            var videoTrack = -1
            var audioTrack = -1
            var audioAt = 0
            val ai = MediaCodec.BufferInfo()
            // the sound up to [us], in its place between the pictures
            fun soundUntil(us: Long) {
                val s = audio?.samples ?: return
                while (audioAt < s.size && s[audioAt].us <= us && s[audioAt].us < lengthUs) {
                    val x = s[audioAt++]
                    ai.set(0, x.data.size, x.us, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(audioTrack, ByteBuffer.wrap(x.data), ai)
                }
            }
            val wr = FrameWriter(
                cw, ch, fps, (cw * ch / 10 * fps / 9).coerceIn(5_000_000, 24_000_000),
                onFormat = { f ->
                    videoTrack = muxer.addTrack(f)
                    if (audio != null) audioTrack = muxer.addTrack(audio.format)
                    muxer.start()
                    started = true
                },
                onSample = { data, info ->
                    soundUntil(info.presentationTimeUs)
                    muxer.writeSampleData(videoTrack, data, info)
                },
            )
            writer = wr
            var lastPercent = -1
            for (k in 0 until frames) {
                if (cancelled) throw IllegalStateException(tr("Отменено"))
                tick(fromMs + k * 1000L / fps, ns)
                ns += stepNs
                val ms = k * 1000f / fps
                var a = 1f
                if (fadeIn) a = minOf(a, ms / FADE_MS)
                if (fadeOut) a = minOf(a, (lengthMs - ms) / FADE_MS)
                wr.put(k * 1_000_000L / fps) { cv ->
                    cv.drawColor(android.graphics.Color.BLACK)
                    cv.save()
                    cv.translate(-cl.toFloat(), -ct.toFloat())
                    view.draw(cv)
                    cv.restore()
                    if (a < 1f) { black.color = android.graphics.Color.argb(((1f - a.coerceIn(0f, 1f)) * 255).toInt(), 0, 0, 0); cv.drawRect(0f, 0f, cw.toFloat(), ch.toFloat(), black) }
                }
                val percent = (k + 1) * 100 / frames
                if (percent != lastPercent) {
                    lastPercent = percent
                    VideoRender.setProgress(percent / 100f)
                    getSystemService(NotificationManager::class.java).notify(NOTE, progressNote(percent))
                }
            }
            wr.finish()
            if (started) soundUntil(Long.MAX_VALUE)
            AppLog.i("render", "Видео: ${cw}×$ch, $fps к/с, кадров $frames, вышло ${wr.encoded}, звук ${audio?.samples?.size ?: "нет"}") // i18n:off
            VideoRender.lastResult = "${cw}x$ch $fps fps, drawn $frames, encoded ${wr.encoded}, sound ${audio?.samples?.size}"
            if (!started || wr.encoded == 0) throw IllegalStateException(tr("Кадров не было"))
        } finally {
            writer?.close()
            presentation.dismiss()
            view.disposeComposition()
            recomposer.cancel(); recomposing.cancel()
            display.release(); dummySurface.release(); dummy.release()
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            if (cancelled || !started) file.delete()
        }
        return withContext(Dispatchers.IO) { publish(file, name) }
    }

    /** The finished file into Movies/Malachite. */
    private fun publish(out: File, name: String): String {
        val where: String
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Malachite")
            }
            // the test stand keeps its videos to itself
            if (VideoRender.quiet) { val f = File(filesDir, "stand.mp4"); out.copyTo(f, overwrite = true); out.delete(); return f.path }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("MediaStore")
            contentResolver.openOutputStream(uri)!!.use { o -> out.inputStream().use { it.copyTo(o) } }
            lastUri = uri
            where = Environment.DIRECTORY_MOVIES + "/Malachite/" + name
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Malachite").also { it.mkdirs() }
            out.copyTo(File(dir, name), overwrite = true)
            where = dir.path + "/" + name
        }
        out.delete()
        return where
    }

    private var lastUri: android.net.Uri? = null

    private fun finish(where: String?, why: String?) {
        VideoRender.lastResult = (VideoRender.lastResult ?: "") + " -> " + (where ?: why)
        VideoRender.setProgress(null)
        if (VideoRender.quiet) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return }
        val nm = getSystemService(NotificationManager::class.java)
        val open = lastUri?.let { u ->
            PendingIntent.getActivity(this, 2, Intent(Intent.ACTION_VIEW).setDataAndType(u, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        }
        val done = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_DONE) else @Suppress("DEPRECATION") Notification.Builder(this).setVibrate(longArrayOf(0, 180, 120, 260)))
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(if (where != null) tr("Видео с текстом готово") else tr("Видео не сделано"))
            .setContentText(where ?: why ?: "")
            .setAutoCancel(true)
            .apply { if (open != null) setContentIntent(open) }
            .build()
        nm.notify(NOTE_DONE, done)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        cancelled = true
        scope.coroutineContext[Job]?.cancel()
        viewModelStore.clear()
        super.onDestroy()
    }
}
