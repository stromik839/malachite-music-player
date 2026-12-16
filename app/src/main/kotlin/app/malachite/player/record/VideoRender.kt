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
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import android.view.View
import androidx.compose.foundation.background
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
import app.malachite.player.ui.theme.shade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
 * the screen with a clock of their own, exactly 90 frames for every second of the song, however long
 * a frame takes to draw. Nothing has to stay open: it goes on in the background and says when the
 * video is ready (a notification with a vibration).
 */
object VideoRender {
    const val FPS = 90

    /** The lyrics panel as the screen last had it: its size, its frame, the part a video keeps. */
    @Volatile var panelSize: Size? = null
    @Volatile var frameInPanel: Pair<Float, Float>? = null
    @Volatile var cropInPanel: Rect? = null

    /** 0…1 while a video is being made, null otherwise. */
    private val _progress = MutableStateFlow<Float?>(null)
    val progress: StateFlow<Float?> = _progress.asStateFlow()
    internal fun setProgress(p: Float?) { _progress.value = p }

    fun start(context: Context, path: String, fromMs: Long, lengthMs: Long): String? {
        if (_progress.value != null) return tr("Видео уже делается")
        val size = panelSize ?: return tr("Сначала откройте текст песни на экране плеера")
        val crop = cropInPanel ?: return tr("Сначала откройте текст песни на экране плеера")
        // never past the end of the song (the picture ran on after the sound had stopped)
        val dur = MalachiteApp.graph.library.track(path)?.durationMs ?: 0L
        val length = if (dur > 0) minOf(lengthMs, dur - fromMs) else lengthMs
        if (length < 500) return tr("До конца песни слишком мало")
        val i = Intent(context, RenderService::class.java)
            .putExtra("path", path).putExtra("from", fromMs).putExtra("length", length)
            .putExtra("w", size.width).putExtra("h", size.height).putExtra("crop", crop)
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
        job = scope.launch {
            val r = runCatching { render(path, from, length, w, h, crop) }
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
    private suspend fun render(path: String, fromMs: Long, lengthMs: Long, w: Int, h: Int, cropIn: Rect): String {
        val g = MalachiteApp.graph
        val track = g.library.track(path) ?: throw IllegalStateException(tr("Песня не найдена"))
        val settings = g.settings.value
        // even sides inside the panel (encoders want even sides)
        val cl = cropIn.left.coerceIn(0, w - 2)
        val ct = cropIn.top.coerceIn(0, h - 2)
        val cw = ((cropIn.right.coerceAtMost(w) - cl) / 2 * 2).coerceAtLeast(2)
        val ch = ((cropIn.bottom.coerceAtMost(h) - ct) / 2 * 2).coerceAtLeast(2)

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
        val view = ComposeView(presentation.context).apply {
            setViewTreeLifecycleOwner(this@RenderService)
            setViewTreeSavedStateRegistryOwner(this@RenderService)
            setViewTreeViewModelStoreOwner(this@RenderService)
            setParentCompositionContext(recomposer)
            setContent {
                val scheme = app.malachite.player.ui.theme.rememberCoverScheme(track, settings.shade(true), settings.coverColorsInPlayer || settings.coverColorsEverywhere)
                app.malachite.player.ui.theme.MalachiteTheme(settings, scheme) {
                    CompositionLocalProvider(
                        app.malachite.player.ui.LocalNavigator provides remember { app.malachite.player.ui.Navigator(app.malachite.player.data.Tab.SONGS) },
                        app.malachite.player.ui.nowplaying.LyricsGuide.LocalRender provides true,
                    ) {
                        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                            Box(Modifier.fillMaxSize()) {
                                if (settings.coverColorsInPlayer) app.malachite.player.ui.components.FrostLayer(app.malachite.player.ui.components.rememberFrost(track), 0.25f, false)
                                app.malachite.player.ui.nowplaying.LyricsPanel(track) { songAt.longValue }
                            }
                        }
                    }
                }
            }
        }
        presentation.setContentView(view)
        presentation.show()

        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, cw, ch).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, (cw * ch * 10).coerceIn(5_000_000, 20_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, VideoRender.FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel42)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val input = enc.createInputSurface()
        enc.start()
        val videoFile = File(cacheDir, "render-video.mp4").also { it.delete() }
        val muxer = MediaMuxer(videoFile.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track0 = -1
        var written = 0
        val info = MediaCodec.BufferInfo()
        val frameUs = 1_000_000L / VideoRender.FPS
        fun drain(end: Boolean) {
            while (true) {
                val i = enc.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                when {
                    i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end) return
                    i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track0 = muxer.addTrack(enc.outputFormat); muxer.start() }
                    i >= 0 -> {
                        val out = enc.getOutputBuffer(i)
                        if (out != null && info.size > 0 && track0 >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            // the frames' own times: 90 a second exactly, whenever they were drawn
                            info.presentationTimeUs = written * frameUs
                            written++
                            muxer.writeSampleData(track0, out, info)
                        }
                        enc.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        val frames = (lengthMs * VideoRender.FPS / 1000).toInt().coerceAtLeast(1)
        val warm = VideoRender.FPS // a second before the start: covers, colours, blurred lines get ready
        val startNs = System.nanoTime()
        val fadeIn = settings.recordFadeIn
        val fadeOut = settings.recordFadeOut
        val black = android.graphics.Paint()
        var lastPercent = -1
        try {
            for (k in -warm until frames) {
                if (cancelled) throw IllegalStateException(tr("Отменено"))
                val tMs = fromMs + k * 1000L / VideoRender.FPS
                songAt.longValue = tMs
                Snapshot.sendApplyNotifications()
                clock.sendFrame(startNs + (k + warm) * 1_000_000_000L / VideoRender.FPS)
                // the composition, the animations and the pictures being made get their turn
                yield(); yield()
                if (k < 0) { if (k % 10 == 0) kotlinx.coroutines.delay(5); continue }
                view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, w, h)
                val cv = input.lockHardwareCanvas()
                cv.drawColor(android.graphics.Color.BLACK)
                cv.save()
                cv.translate(-cl.toFloat(), -ct.toFloat())
                view.draw(cv)
                cv.restore()
                val ms = k * 1000f / VideoRender.FPS
                var a = 1f
                if (fadeIn) a = minOf(a, ms / FADE_MS)
                if (fadeOut) a = minOf(a, (lengthMs - ms) / FADE_MS)
                if (a < 1f) { black.color = android.graphics.Color.argb(((1f - a.coerceIn(0f, 1f)) * 255).toInt(), 0, 0, 0); cv.drawRect(0f, 0f, cw.toFloat(), ch.toFloat(), black) }
                input.unlockCanvasAndPost(cv)
                drain(false)
                val percent = (k + 1) * 100 / frames
                if (percent != lastPercent) {
                    lastPercent = percent
                    VideoRender.setProgress(percent / 100f)
                    getSystemService(NotificationManager::class.java).notify(NOTE, progressNote(percent))
                }
            }
            enc.signalEndOfInputStream()
            drain(true)
        } finally {
            runCatching { enc.stop() }; enc.release()
            runCatching { if (track0 >= 0) muxer.stop() }; muxer.release()
            input.release()
            presentation.dismiss()
            recomposer.cancel(); recomposing.cancel()
            display.release(); dummySurface.release(); dummy.release()
        }
        if (track0 < 0 || written == 0) throw IllegalStateException(tr("Кадров не было"))
        return withContext(Dispatchers.IO) { save(videoFile, File(g.library.root, path), fromMs, written * frameUs, fadeIn, fadeOut) }
    }

    /** The picture and the song's sound into one file in Movies/Malachite. */
    private fun save(video: File, song: File, fromMs: Long, durUs: Long, fadeIn: Boolean, fadeOut: Boolean): String {
        val name = "Malachite-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date()) + ".mp4"
        val out = File(cacheDir, name)
        val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val vx = MediaExtractor().apply { setDataSource(video.path) }
        vx.selectTrack(0)
        val vt = m.addTrack(vx.getTrackFormat(0))
        val at = if (song.isFile) runCatching { AudioCut(song, fromMs * 1000, durUs, if (fadeIn) FADE_MS * 1000 else 0, if (fadeOut) FADE_MS * 1000 else 0) }.getOrNull() else null
        val aTrack = at?.let { m.addTrack(it.format) } ?: -1
        m.start()
        val buf = ByteBuffer.allocate(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            val n = vx.readSampleData(buf, 0)
            if (n < 0) break
            info.set(0, n, vx.sampleTime, vx.sampleFlags)
            m.writeSampleData(vt, buf, info)
            vx.advance()
        }
        vx.release()
        if (at != null && aTrack >= 0) at.writeTo(m, aTrack)
        m.stop(); m.release()
        video.delete()
        val where: String
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Malachite")
            }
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
        VideoRender.setProgress(null)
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
