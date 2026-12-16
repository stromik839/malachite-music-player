package app.malachite.player.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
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
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.provider.MediaStore
import android.view.Surface
import app.malachite.core.i18n.tr
import app.malachite.player.MalachiteApp
import app.malachite.player.data.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * A video of the lyrics as they go: the frame of the lyrics (the same frame as the grid for
 * placing the line) is cut out of the screen and encoded at the screen's own pace (up to 60
 * frames a second), and the sound is taken from the song's file, from the place where the
 * recording began – no microphone, nothing else that sounds on the phone.
 */
object LyricsRecorder {
    sealed interface Status {
        data object Idle : Status
        data class Recording(val sinceMs: Long) : Status
        data object Saving : Status
        data class Saved(val where: String) : Status
        data class Failed(val why: String) : Status
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status.asStateFlow()
    fun set(s: Status) { _status.value = s }

    /** The frame of the lyrics on the screen (screen pixels), kept up to date by the lyrics panel. */
    @Volatile var frameOnScreen: Rect? = null

    /** The app's window the lyrics are in (set by the lyrics panel); its picture is what is recorded. */
    @Volatile var window: java.lang.ref.WeakReference<android.view.Window>? = null

    /**
     * Records the frame from the app's own window, not from the screen: the screen recording came out
     * darker than the screen (Android dims what is mirrored to a recording), and no permission is asked.
     */
    fun start(context: Context) {
        val crop = frameOnScreen ?: run { set(Status.Failed(tr("Не найдена рамка текста"))); return }
        val i = Intent(context, RecordService::class.java)
            .putExtra("crop", crop)
            // the song and the place in it (read here: the player is asked on the main thread)
            .putExtra("song", MalachiteApp.graph.player.state.value.currentPath)
            .putExtra("pos", MalachiteApp.graph.player.positionMs())
            // when that place was read (the clock of the frames' times): the first frame comes later
            .putExtra("posAtNs", System.nanoTime())
        context.startService(i)
    }

    fun stop(context: Context) {
        context.startService(Intent(context, RecordService::class.java).setAction(RecordService.STOP))
    }
}

class RecordService : Service() {
    companion object {
        const val STOP = "app.malachite.player.record.STOP"
        private const val CHANNEL = "record"
        // the screen's own pace (90 Hz here): frames come as often as the lyrics change, up to it
        // each frame is copied from the app's window; 60 a second took so much that the lyrics
        // themselves skipped frames (the colouring of a line jumped by a letter or two)
        private const val FPS = 40
        private const val FADE_MS = 1200L
    }

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var encoder: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var firstNs = -1L
    private var lastUs = 0L
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var texture: SurfaceTexture? = null
    private var tex = 0
    private var program = 0
    private val matrix = FloatArray(16)
    private lateinit var crop: Rect
    private var screenW = 0
    private var screenH = 0
    private lateinit var videoFile: File
    private var songPath: String? = null
    private var songStartMs = 0L
    private var posAtNs = 0L
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            if (fadeOut && firstNs >= 0 && endAtNs == 0L) endAtNs = System.nanoTime() + FADE_MS * 1_000_000L else finish()
            return START_NOT_STICKY
        }
        if (thread != null) return START_NOT_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Запись видео"), NotificationManager.IMPORTANCE_LOW))
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(tr("Идёт запись текста песни"))
            .setOngoing(true).build()
        nm.notify(7, n)
        @Suppress("DEPRECATION") val c = intent?.getParcelableExtra<Rect>("crop")
        if (c == null) { fail(tr("Не найдена рамка текста")); return START_NOT_STICKY }
        songPath = intent!!.getStringExtra("song")
        // the person's own shift of the sound in the video (− earlier, + later)
        songStartMs = intent.getLongExtra("pos", 0L) - MalachiteApp.graph.settings.value.recordAudioShiftMs
        posAtNs = intent.getLongExtra("posAtNs", System.nanoTime())
        val t = HandlerThread("malachite-record").also { it.start() }
        thread = t
        handler = Handler(t.looper)
        handler?.post {
            runCatching { begin(c) }.onFailure { e -> AppLog.e("record", "Запись не началась", e); fail(e.message ?: "error") }
        }
        return START_NOT_STICKY
    }

    private fun begin(c: Rect) {
        val dm = resources.displayMetrics
        val real = android.util.DisplayMetrics().also {
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(it)
        }
        screenW = real.widthPixels
        screenH = real.heightPixels
        // even sizes, inside the screen (encoders want even sides)
        val l = c.left.coerceIn(0, screenW - 2)
        val t = c.top.coerceIn(0, screenH - 2)
        val w = ((c.right.coerceAtMost(screenW) - l) / 2 * 2).coerceAtLeast(2)
        val h = ((c.bottom.coerceAtMost(screenH) - t) / 2 * 2).coerceAtLeast(2)
        crop = Rect(l, t, l + w, t + h)

        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, (w * h * 8).coerceIn(4_000_000, 16_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_OPERATING_RATE, FPS)
            // ordinary screen colours, said outright: without it some players took the video for another
            // colour space and showed it darker
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // frames in their own order: an encoder that reorders them (B-frames) plus the times made
            // to only go up showed the lyrics jumping back and forth
            if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel41)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val input = enc.createInputSurface()
        enc.start()
        encoder = enc
        videoFile = File(cacheDir, "lyrics-video.mp4").also { it.delete() }
        muxer = MediaMuxer(videoFile.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        inputSurface = input
        picture = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        grab()
        LyricsRecorder.set(LyricsRecorder.Status.Recording(System.currentTimeMillis()))
        AppLog.i("record", "Запись: ${w}×$h из ${screenW}×$screenH, песня с ${songStartMs} мс")
    }

    private var inputSurface: Surface? = null
    private var picture: android.graphics.Bitmap? = null
    private var baseUs = -1L
    private val fadeIn = MalachiteApp.graph.settings.value.recordFadeIn
    private val fadeOut = MalachiteApp.graph.settings.value.recordFadeOut
    /** With the fade at the end: «stop» goes on for the fade, then the recording ends here. */
    @Volatile private var endAtNs = 0L

    /** One frame: the frame's part of the app's window copied, drawn into the encoder; then the next. */
    private fun grab() {
        val h = handler ?: return
        if (stopping) return
        val win = LyricsRecorder.window?.get()
        val bmp = picture
        if (win == null || bmp == null || Build.VERSION.SDK_INT < 26) { h.postDelayed({ grab() }, 30); return }
        val t0 = System.nanoTime()
        runCatching {
            android.view.PixelCopy.request(win, crop, bmp, { r ->
                if (!stopping && r == android.view.PixelCopy.SUCCESS) runCatching {
                    if (firstNs < 0) {
                        firstNs = t0
                        // the song went on while the recording was being set up
                        val late = (firstNs - posAtNs) / 1_000_000L
                        if (late in 0..10_000) songStartMs += late
                    }
                    val s = inputSurface ?: return@runCatching
                    val cv = s.lockHardwareCanvas()
                    cv.drawBitmap(bmp, 0f, 0f, null)
                    // out of black at the start, into it at the end
                    val sinceMs = (t0 - firstNs) / 1_000_000f
                    var k = if (fadeIn) (sinceMs / FADE_MS).coerceIn(0f, 1f) else 1f
                    if (endAtNs > 0) k = minOf(k, ((endAtNs - t0) / 1_000_000f / FADE_MS).coerceIn(0f, 1f))
                    if (k < 1f) cv.drawColor(android.graphics.Color.argb(((1f - k) * 255).toInt(), 0, 0, 0))
                    s.unlockCanvasAndPost(cv)
                    drain(false)
                }.onFailure { AppLog.w("record", "Кадр не записан: ${it.message}") }
                if (endAtNs > 0 && System.nanoTime() >= endAtNs) { finish(); return@request }
                val spent = (System.nanoTime() - t0) / 1_000_000L
                h.postDelayed({ grab() }, (1000L / FPS - spent).coerceAtLeast(0))
            }, h)
        }.onFailure { h.postDelayed({ grab() }, 30) }
    }

    // ------------------------------------------------------------------ GL: the screen → the cut frame

    private fun setupGl(input: Surface) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        EGL14.eglInitialize(eglDisplay, v, 0, v, 1)
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, attrs, 0, configs, 0, 1, n, 0)
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], input, intArrayOf(EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        tex = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        program = program(
            "uniform mat4 uTex; attribute vec4 aPos; attribute vec4 aUv; varying vec2 vUv;" +
                "void main(){ gl_Position = aPos; vUv = (uTex * aUv).xy; }",
            "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 vUv;" +
                "uniform samplerExternalOES sTex; void main(){ gl_FragColor = texture2D(sTex, vUv); }",
        )
        texture = SurfaceTexture(tex).apply {
            setDefaultBufferSize(screenW, screenH)
            setOnFrameAvailableListener({ frame() }, handler)
        }
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
        return GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, shader(GLES20.GL_VERTEX_SHADER, vs))
            GLES20.glAttachShader(it, shader(GLES20.GL_FRAGMENT_SHADER, fs))
            GLES20.glLinkProgram(it)
        }
    }

    private fun buf(vararg f: Float): FloatBuffer =
        ByteBuffer.allocateDirect(f.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(f); position(0) }

    private fun frame() {
        if (stopping) return
        val st = texture ?: return
        runCatching {
            st.updateTexImage()
            st.getTransformMatrix(matrix)
            if (firstNs < 0) {
                firstNs = st.timestamp
                // the song went on while the recording was being set up: the sound starts where the
                // song was at the first frame, not where it was when «record» was pressed
                val late = (firstNs - posAtNs) / 1_000_000L
                if (late in 0..10_000) songStartMs += late
            }
            GLES20.glViewport(0, 0, crop.width(), crop.height())
            GLES20.glUseProgram(program)
            // the part of the screen to keep, in the picture's own coordinates (0 at the bottom)
            val u0 = crop.left.toFloat() / screenW
            val u1 = crop.right.toFloat() / screenW
            val v0 = 1f - crop.bottom.toFloat() / screenH
            val v1 = 1f - crop.top.toFloat() / screenH
            val pos = buf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            val uv = buf(u0, v0, 0f, 1f, u1, v0, 0f, 1f, u0, v1, 0f, 1f, u1, v1, 0f, 1f)
            val aPos = GLES20.glGetAttribLocation(program, "aPos")
            val aUv = GLES20.glGetAttribLocation(program, "aUv")
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, pos)
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 4, GLES20.GL_FLOAT, false, 0, uv)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTex"), 1, false, matrix, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, st.timestamp - firstNs)
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
            drain(false)
        }.onFailure { AppLog.w("record", "Кадр не записан: ${it.message}") }
    }

    private fun drain(end: Boolean) {
        val enc = encoder ?: return
        val info = MediaCodec.BufferInfo()
        while (true) {
            val i = enc.dequeueOutputBuffer(info, if (end) 10_000 else 0)
            when {
                i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end) return
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer!!.addTrack(enc.outputFormat); muxer!!.start() }
                i >= 0 -> {
                    val out = enc.getOutputBuffer(i)
                    if (out != null && info.size > 0 && track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        // times from the first frame (no B-frames, so the order is the order of the frames)
                        if (baseUs < 0) baseUs = info.presentationTimeUs
                        info.presentationTimeUs -= baseUs
                        lastUs = maxOf(lastUs, info.presentationTimeUs)
                        muxer!!.writeSampleData(track, out, info)
                    }
                    enc.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    // ------------------------------------------------------------------ the end: the song's sound, one file

    private fun finish() {
        val h = handler ?: run { stopSelf(); return }
        if (stopping) return
        stopping = true
        LyricsRecorder.set(LyricsRecorder.Status.Saving)
        h.post {
            val durUs = lastUs
            runCatching {
                display?.release(); display = null
                runCatching { projection?.stop() }
                encoder?.signalEndOfInputStream()
                drain(true)
                encoder?.stop(); encoder?.release(); encoder = null
                if (track >= 0) muxer?.stop()
                muxer?.release(); muxer = null
                inputSurface?.release(); inputSurface = null
                if (track < 0 || durUs <= 0) throw IllegalStateException(tr("Нечего сохранять: кадров не было"))
                val where = save(durUs)
                LyricsRecorder.set(LyricsRecorder.Status.Saved(where))
                AppLog.i("record", "Видео сохранено: $where, ${durUs / 1000} мс")
            }.onFailure { e ->
                AppLog.e("record", "Видео не сохранено", e)
                LyricsRecorder.set(LyricsRecorder.Status.Failed(e.message ?: "error"))
            }
            runCatching { videoFile.delete() }
            getSystemService(NotificationManager::class.java).cancel(7)
            stopSelf()
            thread?.quitSafely()
        }
    }

    private fun fail(why: String) {
        LyricsRecorder.set(LyricsRecorder.Status.Failed(why))
        getSystemService(NotificationManager::class.java).cancel(7)
        stopSelf()
    }

    /** The picture and the song's sound into one file in Movies/Malachite; returns where it is. */
    private fun save(durUs: Long): String {
        val name = "Malachite-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date()) + ".mp4"
        val out = File(cacheDir, name)
        val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val vx = MediaExtractor().apply { setDataSource(videoFile.path) }
        vx.selectTrack(0)
        val vt = m.addTrack(vx.getTrackFormat(0))
        val audio = songPath?.let { p -> MalachiteApp.graph.library.root?.let { File(it, p) } }?.takeIf { it.isFile }
        val at = audio?.let { runCatching { AudioCut(it, songStartMs * 1000, durUs, if (fadeIn) FADE_MS * 1000 else 0, if (fadeOut) FADE_MS * 1000 else 0) }.getOrNull() }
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
        return publish(out, name).also { out.delete() }
    }

    private fun publish(file: File, name: String): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Malachite")
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("MediaStore")
            contentResolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            return Environment.DIRECTORY_MOVIES + "/Malachite/" + name
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Malachite").also { it.mkdirs() }
        file.copyTo(File(dir, name), overwrite = true)
        return dir.path + "/" + name
    }

    override fun onDestroy() {
        if (!stopping && thread != null) finish()
        super.onDestroy()
    }
}

/**
 * The song's sound from [fromUs] for [lengthUs], made into AAC for the video: decoded from the
 * file (whatever its format) and encoded again, its times starting at 0.
 */
internal class AudioCut(file: File, private val fromUs: Long, private val lengthUs: Long, private val fadeInUs: Long = 0, private val fadeOutUs: Long = 0) {
    private val ex = MediaExtractor().apply { setDataSource(file.path) }
    private val trackIndex = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
    private val inFormat = ex.getTrackFormat(trackIndex)
    private val rate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    private val channels = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
    private val chunks = ArrayList<Pair<Long, ByteArray>>()
    val format: MediaFormat

    init {
        ex.selectTrack(trackIndex)
        ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        enc.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val dec = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
        dec.configure(inFormat, null, null, 0)
        dec.start()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var decodeDone = false
        var encodedFormat: MediaFormat? = null
        var outPcmUs = 0L
        val pending = java.util.ArrayDeque<Pair<Long, ByteArray>>()
        var encodeDone = false
        val bytesPerUs = rate * channels * 2 / 1_000_000.0
        while (!encodeDone) {
            if (!inputDone) {
                val i = dec.dequeueInputBuffer(5_000)
                if (i >= 0) {
                    val b = dec.getInputBuffer(i)!!
                    val n = ex.readSampleData(b, 0)
                    if (n < 0 || ex.sampleTime > fromUs + lengthUs + 500_000) {
                        dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                    } else { dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                }
            }
            if (!decodeDone) {
                val o = dec.dequeueOutputBuffer(info, 5_000)
                if (o >= 0) {
                    val b = dec.getOutputBuffer(o)!!
                    val start = info.presentationTimeUs
                    val bytes = ByteArray(info.size).also { b.position(info.offset); b.get(it) }
                    dec.releaseOutputBuffer(o, false)
                    // keep only the part inside [from, from + length]
                    val end = start + (bytes.size / bytesPerUs).toLong()
                    if (end > fromUs && start < fromUs + lengthUs && bytes.isNotEmpty()) {
                        val skip = if (start < fromUs) (((fromUs - start) * bytesPerUs).toInt() / (channels * 2)) * channels * 2 else 0
                        val keepEnd = if (end > fromUs + lengthUs) (((fromUs + lengthUs - start) * bytesPerUs).toInt() / (channels * 2)) * channels * 2 else bytes.size
                        if (keepEnd > skip) {
                            val part = bytes.copyOfRange(skip, keepEnd.coerceAtMost(bytes.size))
                            if (fadeInUs > 0 || fadeOutUs > 0) {
                                // the sound comes up from silence / goes down into it with the picture
                                val frame = channels * 2
                                for (f in 0 until part.size / frame) {
                                    val at = outPcmUs + (f * frame / bytesPerUs).toLong()
                                    var k = 1f
                                    if (fadeInUs > 0) k = minOf(k, at.toFloat() / fadeInUs)
                                    if (fadeOutUs > 0) k = minOf(k, (lengthUs - at).toFloat() / fadeOutUs)
                                    if (k >= 1f) continue
                                    val kk = k.coerceIn(0f, 1f)
                                    for (c in 0 until channels) {
                                        val o = f * frame + c * 2
                                        val v = ((part[o].toInt() and 0xFF) or (part[o + 1].toInt() shl 8)).toShort()
                                        val w = (v * kk).toInt()
                                        part[o] = (w and 0xFF).toByte(); part[o + 1] = ((w shr 8) and 0xFF).toByte()
                                    }
                                }
                            }
                            pending.add(outPcmUs to part)
                            outPcmUs += (part.size / bytesPerUs).toLong()
                        }
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decodeDone = true
                }
            }
            // feed the encoder
            while (pending.isNotEmpty()) {
                val i = enc.dequeueInputBuffer(0)
                if (i < 0) break
                val (t, data) = pending.peek()!!
                val b = enc.getInputBuffer(i)!!
                val n = minOf(b.remaining(), data.size)
                b.put(data, 0, n)
                enc.queueInputBuffer(i, 0, n, t, 0)
                pending.poll()
                if (n < data.size) pending.addFirst(t + (n / bytesPerUs).toLong() to data.copyOfRange(n, data.size))
            }
            if (decodeDone && pending.isEmpty()) {
                val i = enc.dequeueInputBuffer(5_000)
                if (i >= 0) enc.queueInputBuffer(i, 0, 0, outPcmUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            while (true) {
                val o = enc.dequeueOutputBuffer(info, 0)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { encodedFormat = enc.outputFormat; continue }
                if (o < 0) break
                val b = enc.getOutputBuffer(o)!!
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    chunks.add(info.presentationTimeUs to ByteArray(info.size).also { b.position(info.offset); b.get(it) })
                }
                enc.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { encodeDone = true; break }
            }
        }
        dec.stop(); dec.release(); enc.stop(); enc.release(); ex.release()
        format = encodedFormat ?: throw IllegalStateException("no audio format")
    }

    fun writeTo(m: MediaMuxer, track: Int) {
        val info = MediaCodec.BufferInfo()
        for ((t, data) in chunks) {
            info.set(0, data.size, t, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            m.writeSampleData(track, ByteBuffer.wrap(data), info)
        }
    }
}
